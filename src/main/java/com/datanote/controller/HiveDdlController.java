package com.datanote.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.datanote.common.Constants;
import com.datanote.exception.BusinessException;
import com.datanote.mapper.DnDatasourceMapper;
import com.datanote.mapper.DnTaskExecutionMapper;
import com.datanote.model.ColumnInfo;
import com.datanote.model.DnDatasource;
import com.datanote.model.DnTaskExecution;
import com.datanote.model.R;
import com.datanote.model.dto.HiveCreateTableRequest;
import com.datanote.model.dto.HiveExecuteRequest;
import com.datanote.service.HiveService;
import com.datanote.service.LogBroadcastService;
import com.datanote.service.MetadataService;
import com.datanote.util.CryptoUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Hive DDL 管理 Controller
 */
@RestController
@RequestMapping("/api/hive")
@Tag(name = "Hive DDL", description = "Hive 建表语句预览与执行")
public class HiveDdlController {

    private static final Logger log = LoggerFactory.getLogger(HiveDdlController.class);

    private final HiveService hiveService;
    private final MetadataService metadataService;
    private final SimpMessagingTemplate messagingTemplate;
    private final DnTaskExecutionMapper taskExecutionMapper;
    private final DnDatasourceMapper datasourceMapper;

    @Value("${datanote.crypto.key:}")
    private String cryptoKey;

    public HiveDdlController(HiveService hiveService,
                             MetadataService metadataService,
                             SimpMessagingTemplate messagingTemplate,
                             DnTaskExecutionMapper taskExecutionMapper,
                             DnDatasourceMapper datasourceMapper) {
        this.hiveService = hiveService;
        this.metadataService = metadataService;
        this.messagingTemplate = messagingTemplate;
        this.taskExecutionMapper = taskExecutionMapper;
        this.datasourceMapper = datasourceMapper;
    }

    /**
     * 修改 Hive 表字段（ALTER TABLE CHANGE COLUMN）
     */
    @Operation(summary = "修改 Hive 表字段")
    @PostMapping("/alter-column")
    public R<Void> alterColumn(@RequestBody Map<String, String> body) {
        String db = body.get("db");
        String table = body.get("table");
        String oldName = body.get("oldName");
        String newName = body.get("newName");
        String newType = body.get("newType");
        String newComment = body.get("newComment");

        if (db == null || table == null || oldName == null) {
            return R.fail("缺少必要参数");
        }
        if (newName == null || newName.isEmpty()) newName = oldName;
        if (newType == null || newType.isEmpty()) return R.fail("类型不能为空");

        try {
            // 构建 ALTER TABLE 语句
            // Hive 语法：ALTER TABLE db.table CHANGE COLUMN old_col new_col type COMMENT 'xxx'
            StringBuilder ddl = new StringBuilder();
            ddl.append("ALTER TABLE ").append(db).append(".").append(table);
            ddl.append(" CHANGE COLUMN ").append(oldName);
            ddl.append(" ").append(newName);
            ddl.append(" ").append(newType);
            if (newComment != null && !newComment.isEmpty()) {
                ddl.append(" COMMENT '").append(newComment.replace("'", "\\'")).append("'");
            }

            log.info("执行字段修改: {}", ddl);
            hiveService.executeDDL(ddl.toString());
            return R.ok();
        } catch (Exception e) {
            log.error("字段修改失败", e);
            return R.fail("字段修改失败: " + e.getMessage());
        }
    }

    /**
     * 预览 Hive DDL（不执行）
     */
    @Operation(summary = "预览建表 DDL")
    @GetMapping("/preview-ddl")
    public R<Map<String, String>> previewDDL(@RequestParam String db, @RequestParam String table,
                                              @RequestParam(required = false, defaultValue = "df") String syncMode) {
        try {
            List<ColumnInfo> columns = metadataService.getColumns(db, table);
            String ddl = hiveService.generateDDL(db, table, columns, syncMode);
            String odsTable = hiveService.getOdsTableName(db, table, syncMode);

            Map<String, String> result = new HashMap<>();
            result.put("ddl", ddl);
            result.put("odsTable", odsTable);
            return R.ok(result);
        } catch (Exception e) {
            log.error("预览 Hive DDL 失败, db={}, table={}", db, table, e);
            return R.fail("预览建表语句失败");
        }
    }

    /**
     * 在线执行 HiveSQL
     */
    @Operation(summary = "执行 HiveSQL")
    @PostMapping("/execute")
    public R<Map<String, Object>> executeSQL(@RequestBody HiveExecuteRequest body) {
        try {
            String sql = body.getSql();
            if (sql == null || sql.trim().isEmpty()) {
                throw new BusinessException("SQL 不能为空");
            }

            DnDatasource preferredDatasource = getPreferredQueryDatasource();
            if (preferredDatasource != null) {
                pushSqlLog("INFO", "检测到已启用 Hologres 数据源，当前 SQL 将直接走实时数据源执行");
                return R.ok(executeDatasourceSQL(sql, preferredDatasource, true));
            }

            // 按分号拆分多条语句，逐条执行，实时推送日志
            String[] statements = sql.split(";");
            // 预先统计有效语句数
            java.util.List<String> validStmts = new java.util.ArrayList<>();
            for (String s : statements) {
                String c = s.replaceAll("--[^\\n]*", "").trim();
                if (!c.isEmpty()) validStmts.add(s.trim());
            }
            int totalStmts = validStmts.size();
            if (totalStmts == 0) throw new BusinessException("没有可执行的 SQL 语句");

            Map<String, Object> lastResult = null;
            int executed = 0;
            List<String> allLogs = new java.util.ArrayList<>();

            for (int i = 0; i < totalStmts; i++) {
                String stmt = validStmts.get(i);
                // 实时推送：开始执行第 N 条
                String preview = stmt.length() > 80 ? stmt.substring(0, 80) + "..." : stmt;
                pushSqlLog("INFO", "执行第 " + (i + 1) + "/" + totalStmts + " 条语句: " + preview);

                long start = System.currentTimeMillis();
                Map<String, Object> result = hiveService.executeSQL(stmt);
                long dur = System.currentTimeMillis() - start;
                Boolean success = (Boolean) result.get("success");

                // 实时推送 Hive 日志
                @SuppressWarnings("unchecked")
                List<String> logs = (List<String>) result.get("hiveLogs");
                if (logs != null) {
                    for (String line : logs) pushSqlLog("HIVE", line);
                    allLogs.addAll(logs);
                }

                if (success == null || !success) {
                    pushSqlLog("ERROR", "第 " + (i + 1) + " 条语句失败: " + result.get("error"));
                    result.put("failedAt", "第 " + (i + 1) + "/" + totalStmts + " 条语句");
                    result.put("hiveLogs", allLogs);
                    R<Map<String, Object>> failResp = R.ok(result);
                    failResp.setCode(-1);
                    failResp.setMsg("SQL 执行失败：" + (result.get("error") != null ? result.get("error") : "未知错误"));
                    return failResp;
                }

                pushSqlLog("OK", "第 " + (i + 1) + " 条语句完成，耗时 " + dur + "ms");
                lastResult = result;
                executed++;
            }

            pushSqlLog("OK", "全部 " + executed + " 条语句执行完成");
            lastResult.put("hiveLogs", allLogs);
            lastResult.put("executedCount", executed);
            return R.ok(lastResult);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("执行 HiveSQL 失败", e);
            // 把异常信息塞进 data 返回给前端
            Map<String, Object> errData = new java.util.HashMap<>();
            errData.put("error", e.getMessage());
            // 提取根因
            Throwable cause = e;
            while (cause.getCause() != null) cause = cause.getCause();
            if (cause != e) errData.put("rootCause", cause.getMessage());
            R<Map<String, Object>> resp = R.ok(errData);
            resp.setCode(-1);
            resp.setMsg("执行 SQL 失败");
            return resp;
        }
    }

    // 存储待执行的 SQL（POST 提交 → GET SSE 订阅）
    private final java.util.concurrent.ConcurrentHashMap<Long, String> pendingSql = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 提交 SQL 执行请求（POST），返回 executionId，前端用 executionId 订阅 SSE
     */
    @PostMapping("/submit-execute")
    public R<Map<String, Object>> submitExecute(@RequestBody Map<String, Object> body) {
        String sql = (String) body.get("sql");
        Long scriptId = body.get("scriptId") != null ? Long.valueOf(body.get("scriptId").toString()) : null;
        Long syncTaskId = body.get("syncTaskId") != null ? Long.valueOf(body.get("syncTaskId").toString()) : null;

        DnTaskExecution exec = new DnTaskExecution();
        exec.setScriptId(scriptId);
        exec.setSyncTaskId(syncTaskId);
        exec.setTaskType(scriptId != null ? "script" : syncTaskId != null ? "syncTask" : "manual");
        exec.setTriggerType("manual");
        exec.setStatus("RUNNING");
        exec.setStartTime(java.time.LocalDateTime.now());
        taskExecutionMapper.insert(exec);

        pendingSql.put(exec.getId(), sql);

        Map<String, Object> result = new HashMap<>();
        result.put("executionId", exec.getId());
        return R.ok(result);
    }

    /**
     * SSE 订阅执行日志（GET，只传 executionId，不传 SQL）
     */
    @GetMapping("/stream-execute")
    public SseEmitter streamExecute(@RequestParam(required = false) String sql,
                                     @RequestParam(required = false) Long executionId,
                                     @RequestParam(required = false) Long scriptId,
                                     @RequestParam(required = false) Long syncTaskId) {
        SseEmitter emitter = new SseEmitter(600000L);

        // 兼容两种模式：旧的直接传 sql，新的传 executionId
        final String execSql;
        final Long execId;
        if (executionId != null && pendingSql.containsKey(executionId)) {
            execSql = pendingSql.remove(executionId);
            execId = executionId;
        } else if (sql != null && !sql.isEmpty()) {
            // 旧模式兼容：短 SQL 直接传
            DnTaskExecution exec = new DnTaskExecution();
            exec.setScriptId(scriptId);
            exec.setSyncTaskId(syncTaskId);
            exec.setTaskType(scriptId != null ? "script" : syncTaskId != null ? "syncTask" : "manual");
            exec.setTriggerType("manual");
            exec.setStatus("RUNNING");
            exec.setStartTime(java.time.LocalDateTime.now());
            taskExecutionMapper.insert(exec);
            execId = exec.getId();
            execSql = sql;
        } else {
            try { emitter.send(SseEmitter.event().name("error").data(
                    java.util.Collections.singletonMap("message", "没有可执行的 SQL"))); emitter.complete(); } catch (Exception ignored) {}
            return emitter;
        }

        final StringBuilder logBuffer = new StringBuilder();
        final long startMs = System.currentTimeMillis();

        new Thread(new Runnable() {
            public void run() {
                try {
                    DnDatasource preferredDatasource = getPreferredQueryDatasource();
                    if (preferredDatasource != null) {
                        executeDatasourceSQLWithStream(execSql, preferredDatasource, new HiveService.LogCallback() {
                            public void onLog(String level, String message) {
                                try {
                                    logBuffer.append("[").append(level).append("] ").append(message).append("\n");
                                    Map<String, Object> data = new HashMap<>();
                                    data.put("level", level);
                                    data.put("message", message);
                                    data.put("time", java.time.LocalDateTime.now().format(
                                            java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")));
                                    emitter.send(SseEmitter.event().data(data));
                                } catch (Exception ignored) {}
                            }
                            public void onResult(Map<String, Object> result) {
                                try {
                                    updateExecution(execId, "SUCCESS", logBuffer.toString(), startMs);
                                    emitter.send(SseEmitter.event().name("result").data(result));
                                    emitter.complete();
                                } catch (Exception ignored) {}
                            }
                            public void onError(String error) {
                                try {
                                    logBuffer.append("[ERROR] ").append(error).append("\n");
                                    updateExecution(execId, "FAILED", logBuffer.toString(), startMs);
                                    Map<String, Object> data = new HashMap<>();
                                    data.put("level", "ERROR");
                                    data.put("message", error);
                                    emitter.send(SseEmitter.event().name("error").data(data));
                                    emitter.complete();
                                } catch (Exception ignored) {}
                            }
                        });
                        return;
                    }
                    hiveService.executeSQLWithStream(execSql, new HiveService.LogCallback() {
                        public void onLog(String level, String message) {
                            try {
                                logBuffer.append("[").append(level).append("] ").append(message).append("\n");
                                Map<String, Object> data = new HashMap<>();
                                data.put("level", level);
                                data.put("message", message);
                                data.put("time", java.time.LocalDateTime.now().format(
                                    java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")));
                                emitter.send(SseEmitter.event().data(data));
                            } catch (Exception ignored) {}
                        }
                        public void onResult(Map<String, Object> result) {
                            try {
                                // 更新执行记录为成功
                                updateExecution(execId, "SUCCESS", logBuffer.toString(), startMs);
                                emitter.send(SseEmitter.event().name("result").data(result));
                                emitter.complete();
                            } catch (Exception ignored) {}
                        }
                        public void onError(String error) {
                            try {
                                logBuffer.append("[ERROR] ").append(error).append("\n");
                                updateExecution(execId, "FAILED", logBuffer.toString(), startMs);
                                Map<String, Object> data = new HashMap<>();
                                data.put("level", "ERROR");
                                data.put("message", error);
                                emitter.send(SseEmitter.event().name("error").data(data));
                                emitter.complete();
                            } catch (Exception ignored) {}
                        }
                    });
                } catch (Exception e) {
                    try {
                        logBuffer.append("[ERROR] ").append(e.getMessage()).append("\n");
                        updateExecution(execId, "FAILED", logBuffer.toString(), startMs);
                        emitter.send(SseEmitter.event().name("error").data(
                            java.util.Collections.singletonMap("message", e.getMessage())));
                        emitter.complete();
                    } catch (Exception ignored) {}
                }
            }
        }).start();

        return emitter;
    }

    private DnDatasource getPreferredQueryDatasource() {
        QueryWrapper<DnDatasource> qw = new QueryWrapper<>();
        qw.eq("status", 1).orderByDesc("id");
        List<DnDatasource> datasources = datasourceMapper.selectList(qw);
        for (DnDatasource ds : datasources) {
            if (ds == null || ds.getType() == null) {
                continue;
            }
            String normalized = metadataService.normalizeDatasourceType(ds.getType());
            if ("postgresql".equals(normalized) && ds.getHost() != null && !ds.getHost().trim().isEmpty()) {
                return ds;
            }
        }
        return null;
    }

    private Map<String, Object> executeDatasourceSQL(String sql, DnDatasource datasource, boolean pushRealtime) throws Exception {
        List<String> validStmts = splitStatements(sql);
        if (validStmts.isEmpty()) {
            throw new BusinessException("没有可执行的 SQL 语句");
        }

        Map<String, Object> lastResult = null;
        List<String> allLogs = new java.util.ArrayList<>();
        String datasourceLabel = buildDatasourceLabel(datasource);

        try (Connection conn = openDatasourceConnection(datasource)) {
            for (int i = 0; i < validStmts.size(); i++) {
                String stmtSql = trimTailSemicolon(validStmts.get(i));
                String preview = stmtSql.length() > 80 ? stmtSql.substring(0, 80) + "..." : stmtSql;
                String startLog = "[数据源执行 " + (i + 1) + "/" + validStmts.size() + "] " + preview;
                allLogs.add(startLog);
                if (pushRealtime) pushSqlLog("DATASOURCE", startLog);

                long start = System.currentTimeMillis();
                try (Statement stmt = conn.createStatement()) {
                    if (isQueryStatement(stmtSql)) {
                        try (ResultSet rs = stmt.executeQuery(stmtSql)) {
                            ResultSetMetaData meta = rs.getMetaData();
                            int colCount = meta.getColumnCount();
                            List<String> columns = new java.util.ArrayList<>();
                            for (int c = 1; c <= colCount; c++) columns.add(meta.getColumnLabel(c));

                            List<List<String>> rows = new java.util.ArrayList<>();
                            int count = 0;
                            while (rs.next() && count < Constants.MAX_QUERY_ROWS) {
                                List<String> row = new java.util.ArrayList<>();
                                for (int c = 1; c <= colCount; c++) {
                                    Object val = rs.getObject(c);
                                    row.add(val == null ? "NULL" : String.valueOf(val));
                                }
                                rows.add(row);
                                count++;
                            }

                            long dur = System.currentTimeMillis() - start;
                            String doneLog = "[数据源完成 " + (i + 1) + "/" + validStmts.size() + "] 返回 " + count + " 行，耗时 " + dur + "ms";
                            allLogs.add(doneLog);
                            if (pushRealtime) pushSqlLog("OK", doneLog);

                            Map<String, Object> result = new HashMap<>();
                            result.put("type", "query");
                            result.put("columns", columns);
                            result.put("rows", rows);
                            result.put("rowCount", count);
                            result.put("truncated", count >= Constants.MAX_QUERY_ROWS);
                            result.put("duration", dur);
                            result.put("success", true);
                            result.put("engine", "hologres");
                            result.put("datasource", datasourceLabel);
                            lastResult = result;
                        }
                    } else {
                        int affected = stmt.executeUpdate(stmtSql);
                        long dur = System.currentTimeMillis() - start;
                        String doneLog = "[数据源完成 " + (i + 1) + "/" + validStmts.size() + "] 影响 " + affected + " 行，耗时 " + dur + "ms";
                        allLogs.add(doneLog);
                        if (pushRealtime) pushSqlLog("OK", doneLog);

                        Map<String, Object> result = new HashMap<>();
                        result.put("type", "execute");
                        result.put("message", "执行成功");
                        result.put("affectedRows", affected);
                        result.put("duration", dur);
                        result.put("success", true);
                        result.put("engine", "hologres");
                        result.put("datasource", datasourceLabel);
                        lastResult = result;
                    }
                }
            }
        } catch (Exception e) {
            String err = e.getMessage() != null ? e.getMessage() : "未知错误";
            allLogs.add("[数据源错误] " + err);
            if (pushRealtime) pushSqlLog("ERROR", "[数据源错误] " + err);
            throw e;
        }

        if (lastResult == null) {
            lastResult = new HashMap<>();
            lastResult.put("type", "execute");
            lastResult.put("message", "执行成功");
            lastResult.put("success", true);
            lastResult.put("engine", "hologres");
            lastResult.put("datasource", datasourceLabel);
        }
        lastResult.put("hiveLogs", allLogs);
        lastResult.put("executedCount", validStmts.size());
        return lastResult;
    }

    private void executeDatasourceSQLWithStream(String sql, DnDatasource datasource, HiveService.LogCallback callback) {
        try {
            callback.onLog("INFO", "检测到已启用 Hologres 数据源，当前 SQL 将直接走实时数据源执行");
            Map<String, Object> result = executeDatasourceSQL(sql, datasource, false);
            @SuppressWarnings("unchecked")
            List<String> logs = (List<String>) result.get("hiveLogs");
            if (logs != null) {
                for (String line : logs) {
                    callback.onLog("DATASOURCE", line);
                }
            }
            callback.onResult(result);
        } catch (Exception e) {
            callback.onError(e.getMessage() != null ? e.getMessage() : "数据源执行失败");
        }
    }

    private Connection openDatasourceConnection(DnDatasource datasource) throws Exception {
        String password = CryptoUtil.decryptSafe(datasource.getPassword(), cryptoKey);
        int port = datasource.getPort() != null && datasource.getPort() > 0 ? datasource.getPort() : 5432;
        return metadataService.openConnectionByConnection(
                datasource.getType(),
                datasource.getHost(),
                port,
                datasource.getDatabaseName(),
                datasource.getUsername(),
                password
        );
    }

    private List<String> splitStatements(String sql) {
        String[] statements = sql.split(";");
        java.util.List<String> validStmts = new java.util.ArrayList<>();
        for (String s : statements) {
            String c = s.replaceAll("--[^\\n]*", "").trim();
            if (!c.isEmpty()) validStmts.add(s.trim());
        }
        return validStmts;
    }

    private boolean isQueryStatement(String sql) {
        String firstStatement = null;
        String[] lines = sql.split("\\n");
        for (String line : lines) {
            String l = line.trim();
            if (!l.isEmpty() && !l.startsWith("--")) {
                firstStatement = l;
                break;
            }
        }
        if (firstStatement == null) return false;
        String upper = firstStatement.toUpperCase();
        return upper.startsWith("SELECT")
                || upper.startsWith("SHOW")
                || upper.startsWith("DESCRIBE")
                || upper.startsWith("DESC")
                || upper.startsWith("EXPLAIN")
                || upper.startsWith("WITH");
    }

    private String trimTailSemicolon(String sql) {
        String trimmed = sql == null ? "" : sql.trim();
        if (trimmed.endsWith(";")) {
            return trimmed.substring(0, trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    private String buildDatasourceLabel(DnDatasource datasource) {
        String name = datasource.getName() != null && !datasource.getName().trim().isEmpty()
                ? datasource.getName().trim()
                : "未命名数据源";
        String db = datasource.getDatabaseName() != null && !datasource.getDatabaseName().trim().isEmpty()
                ? datasource.getDatabaseName().trim()
                : "postgres";
        return name + " / " + db;
    }

    private void updateExecution(Long execId, String status, String log, long startMs) {
        DnTaskExecution update = new DnTaskExecution();
        update.setId(execId);
        update.setStatus(status);
        update.setEndTime(java.time.LocalDateTime.now());
        update.setDuration((int)((System.currentTimeMillis() - startMs) / 1000));
        update.setLog(log.length() > 50000 ? log.substring(log.length() - 50000) : log);
        taskExecutionMapper.updateById(update);
    }

    /** 通过 WebSocket 实时推送 SQL 执行日志 */
    private void pushSqlLog(String level, String message) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("level", level);
        payload.put("message", message);
        payload.put("time", java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")));
        messagingTemplate.convertAndSend("/topic/sql-log", payload);
    }

    /**
     * 执行 Hive 建表
     */
    @Operation(summary = "创建 Hive 表")
    @PostMapping("/create-table")
    public R<Map<String, String>> createTable(@RequestBody HiveCreateTableRequest body) {
        try {
            String db = body.getDb();
            String table = body.getTable();
            String syncMode = body.getSyncMode() != null ? body.getSyncMode() : "df";

            List<ColumnInfo> columns = metadataService.getColumns(db, table);
            String ddl = hiveService.generateDDL(db, table, columns, syncMode);
            hiveService.executeDDL(ddl);

            String odsTable = hiveService.getOdsTableName(db, table, syncMode);
            Map<String, String> result = new HashMap<>();
            result.put("odsTable", odsTable);
            result.put("ddl", ddl);
            return R.ok(result);
        } catch (Exception e) {
            log.error("创建 Hive 表失败, db={}, table={}", body.getDb(), body.getTable(), e);
            return R.fail("创建 Hive 表失败");
        }
    }
}
