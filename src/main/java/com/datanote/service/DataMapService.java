package com.datanote.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.datanote.config.HiveConfig;
import com.datanote.mapper.DnColumnMetaMapper;
import com.datanote.mapper.DnDatasourceMapper;
import com.datanote.mapper.DnSearchHistoryMapper;
import com.datanote.mapper.DnTableCommentMapper;
import com.datanote.mapper.DnTableFavoriteMapper;
import com.datanote.mapper.DnTableMetaMapper;
import com.datanote.model.*;
import com.datanote.util.CryptoUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.datanote.util.ProcessUtil;

import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 数据地图 Service — 基于 Hive 的元数据搜索、预览、探查、DDL、收藏、评论等
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataMapService {

    private static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AiAssistService aiAssistService;
    private final HiveConfig hiveConfig;
    private final MetadataService metadataService;
    private final DnTableCommentMapper tableCommentMapper;
    private final DnTableFavoriteMapper tableFavoriteMapper;
    private final DnSearchHistoryMapper searchHistoryMapper;
    private final DnTableMetaMapper tableMetaMapper;
    private final DnColumnMetaMapper columnMetaMapper;
    private final DnDatasourceMapper datasourceMapper;

    @Value("${hive.warehouse}")
    private String hiveWarehouse;

    @Value("${datanote.crypto.key:}")
    private String cryptoKey;

    /** 排除的 Hive 系统库 */
    private static final Set<String> SYS_DBS = new HashSet<String>(Arrays.asList(
            "default", "information_schema", "sys"
    ));

    // ========== Hive 元数据查询 ==========

    /**
     * 获取 Hive 数据库列表（排除系统库）
     */
    public List<String> getHiveDatabases() throws SQLException {
        if (!hiveConfig.isHiveAvailable()) {
            DnDatasource liveDatasource = getLiveQueryDatasource();
            if (liveDatasource != null) {
                return metadataService.getDatabasesByConnection(
                        liveDatasource.getType(),
                        liveDatasource.getHost(),
                        resolveDatasourcePort(liveDatasource),
                        liveDatasource.getDatabaseName(),
                        liveDatasource.getUsername(),
                        resolveDatasourcePassword(liveDatasource));
            }
        }
        if (!hiveConfig.isHiveAvailable()) {
            return getLocalDatabases();
        }
        List<String> dbs = new ArrayList<String>();
        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SHOW DATABASES")) {
            while (rs.next()) {
                String db = rs.getString(1);
                if (!SYS_DBS.contains(db)) {
                    dbs.add(db);
                }
            }
        }
        return dbs;
    }

    /**
     * 获取 Hive 指定库的表列表
     */
    public List<String> getHiveTables(String db) throws SQLException {
        if (!hiveConfig.isHiveAvailable()) {
            DnDatasource liveDatasource = getLiveQueryDatasource();
            if (liveDatasource != null) {
                return metadataService.getTablesByConnection(
                        liveDatasource.getType(),
                        liveDatasource.getHost(),
                        resolveDatasourcePort(liveDatasource),
                        liveDatasource.getDatabaseName(),
                        liveDatasource.getUsername(),
                        resolveDatasourcePassword(liveDatasource),
                        db);
            }
        }
        if (!hiveConfig.isHiveAvailable()) {
            return getLocalTables(db);
        }
        List<String> tables = new ArrayList<String>();
        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SHOW TABLES IN " + db)) {
            while (rs.next()) {
                tables.add(rs.getString(1));
            }
        }
        return tables;
    }

    /**
     * 获取 Hive 指定表的字段信息
     */
    public List<ColumnInfo> getHiveColumns(String db, String table) throws SQLException {
        if (!hiveConfig.isHiveAvailable()) {
            DnDatasource liveDatasource = getLiveQueryDatasource();
            if (liveDatasource != null) {
                return metadataService.getColumnsByConnection(
                        liveDatasource.getType(),
                        liveDatasource.getHost(),
                        resolveDatasourcePort(liveDatasource),
                        liveDatasource.getDatabaseName(),
                        liveDatasource.getUsername(),
                        resolveDatasourcePassword(liveDatasource),
                        db,
                        table);
            }
        }
        if (!hiveConfig.isHiveAvailable()) {
            return getLocalColumns(db, table);
        }
        List<ColumnInfo> columns = new ArrayList<ColumnInfo>();
        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("DESCRIBE " + db + "." + table)) {
            while (rs.next()) {
                String colName = rs.getString(1);
                if (colName == null || colName.trim().isEmpty()) break;
                // DESCRIBE 输出中分区信息以 # 开头，跳过
                if (colName.trim().startsWith("#")) break;
                ColumnInfo col = new ColumnInfo();
                col.setName(colName.trim());
                col.setType(rs.getString(2) != null ? rs.getString(2).trim() : "string");
                col.setComment(rs.getString(3) != null ? rs.getString(3).trim() : "");
                col.setHiveType(col.getType());
                col.setKey("");
                col.setNullable("YES");
                col.setExtra("");
                columns.add(col);
            }
        }
        return columns;
    }

    // ========== 搜索 ==========

    public List<Map<String, Object>> searchTables(String keyword) throws SQLException {
        if (!hiveConfig.isHiveAvailable()) {
            return searchLocalTables(keyword);
        }
        List<Map<String, Object>> allTables = getAllTablesSummary();
        List<Map<String, Object>> matched = new ArrayList<Map<String, Object>>();
        String kw = keyword.toLowerCase();
        for (Map<String, Object> t : allTables) {
            String tableName = String.valueOf(t.get("TABLE_NAME")).toLowerCase();
            String dbName = String.valueOf(t.get("TABLE_SCHEMA")).toLowerCase();
            String comment = t.get("TABLE_COMMENT") != null ? String.valueOf(t.get("TABLE_COMMENT")).toLowerCase() : "";
            if (tableName.contains(kw) || dbName.contains(kw) || comment.contains(kw)) {
                matched.add(t);
                if (matched.size() >= 50) break;
            }
        }
        return matched;
    }

    public Map<String, Object> aiSearch(String query) throws Exception {
        List<Map<String, Object>> allTables = getAllTablesSummary();
        StringBuilder tableList = new StringBuilder();
        for (Map<String, Object> t : allTables) {
            tableList.append(t.get("TABLE_SCHEMA")).append(".").append(t.get("TABLE_NAME"));
            Object comment = t.get("TABLE_COMMENT");
            if (comment != null && !comment.toString().isEmpty()) {
                tableList.append(" (").append(comment).append(")");
            }
            tableList.append("\n");
        }

        String prompt = "你是一个数据资产搜索引擎。用户想找数据表，请根据用户描述匹配最相关的表。\n\n"
                + "可用的数据表列表：\n" + tableList.toString() + "\n"
                + "用户描述：" + query + "\n\n"
                + "请返回最匹配的表（最多5个），格式如下（严格JSON数组，不要其他文字）：\n"
                + "[{\"db\":\"库名\",\"table\":\"表名\",\"reason\":\"匹配原因\"}]";

        String aiReply = aiAssistService.chat(prompt, null);

        Map<String, Object> result = new HashMap<String, Object>();
        result.put("interpretation", "AI 正在为您分析：" + query);
        result.put("raw", aiReply);
        String jsonStr = extractJsonArray(aiReply);
        if (jsonStr != null) {
            result.put("tables", jsonStr);
        }
        return result;
    }

    /**
     * 获取所有 Hive 表的摘要信息
     */
    public List<Map<String, Object>> getAllTablesSummary() throws SQLException {
        if (!hiveConfig.isHiveAvailable()) {
            return getLocalTablesSummary();
        }
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        List<String> dbs = getHiveDatabases();
        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement()) {
            for (String db : dbs) {
                try (ResultSet rs = stmt.executeQuery("SHOW TABLES IN " + db)) {
                    while (rs.next()) {
                        String tableName = rs.getString(1);
                        Map<String, Object> row = new LinkedHashMap<String, Object>();
                        row.put("TABLE_SCHEMA", db);
                        row.put("TABLE_NAME", tableName);
                        row.put("TABLE_COMMENT", "");
                        row.put("TABLE_ROWS", null);
                        row.put("col_count", null);
                        result.add(row);
                    }
                }
            }
        }
        return result;
    }

    private List<String> getLocalDatabases() {
        QueryWrapper<DnTableMeta> qw = new QueryWrapper<DnTableMeta>();
        qw.select("distinct database_name").orderByAsc("database_name");
        List<Map<String, Object>> rows = tableMetaMapper.selectMaps(qw);
        List<String> result = new ArrayList<String>();
        for (Map<String, Object> row : rows) {
            Object db = row.get("database_name");
            if (db != null) {
                result.add(String.valueOf(db));
            }
        }
        return result;
    }

    private List<String> getLocalTables(String db) {
        QueryWrapper<DnTableMeta> qw = new QueryWrapper<DnTableMeta>();
        qw.eq("database_name", db).orderByAsc("table_name");
        List<DnTableMeta> metas = tableMetaMapper.selectList(qw);
        List<String> result = new ArrayList<String>();
        for (DnTableMeta meta : metas) {
            result.add(meta.getTableName());
        }
        return result;
    }

    private List<ColumnInfo> getLocalColumns(String db, String table) {
        Long tableMetaId = findTableMetaId(db, table);
        if (tableMetaId == null) {
            return Collections.emptyList();
        }
        QueryWrapper<DnColumnMeta> qw = new QueryWrapper<DnColumnMeta>();
        qw.eq("table_meta_id", tableMetaId).orderByAsc("ordinal_position").orderByAsc("id");
        List<DnColumnMeta> metas = columnMetaMapper.selectList(qw);
        List<ColumnInfo> result = new ArrayList<ColumnInfo>();
        for (DnColumnMeta meta : metas) {
            ColumnInfo col = new ColumnInfo();
            col.setName(meta.getColumnName());
            col.setType(meta.getDataType() != null ? meta.getDataType() : "string");
            col.setComment(meta.getColumnComment() != null ? meta.getColumnComment() : "");
            col.setKey("");
            col.setNullable(meta.getIsNullable() != null ? meta.getIsNullable() : "YES");
            col.setExtra("");
            col.setHiveType(col.getType());
            result.add(col);
        }
        return result;
    }

    private List<Map<String, Object>> getLocalTablesSummary() {
        List<DnTableMeta> metas = tableMetaMapper.selectList(
                new QueryWrapper<DnTableMeta>().orderByAsc("database_name").orderByAsc("table_name"));
        Map<Long, Long> columnCountMap = getLocalColumnCountMap();
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (DnTableMeta meta : metas) {
            result.add(buildLocalTableSummaryRow(meta, columnCountMap.get(meta.getId())));
        }
        return result;
    }

    private List<Map<String, Object>> searchLocalTables(String keyword) {
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        if (kw.isEmpty()) {
            return Collections.emptyList();
        }

        List<DnTableMeta> metas = tableMetaMapper.selectList(
                new QueryWrapper<DnTableMeta>().orderByAsc("database_name").orderByAsc("table_name"));
        Map<Long, Long> columnCountMap = getLocalColumnCountMap();

        List<DnColumnMeta> columns = columnMetaMapper.selectList(
                new QueryWrapper<DnColumnMeta>()
                        .select("id", "table_meta_id", "column_name", "column_comment", "business_name", "business_desc")
                        .orderByAsc("table_meta_id")
                        .orderByAsc("ordinal_position")
                        .orderByAsc("id"));

        Map<Long, LinkedHashSet<String>> matchedColumns = new HashMap<Long, LinkedHashSet<String>>();
        for (DnColumnMeta column : columns) {
            if (containsKeyword(kw, column.getColumnName(), column.getColumnComment(), column.getBusinessName(), column.getBusinessDesc())) {
                LinkedHashSet<String> names = matchedColumns.get(column.getTableMetaId());
                if (names == null) {
                    names = new LinkedHashSet<String>();
                    matchedColumns.put(column.getTableMetaId(), names);
                }
                if (names.size() < 5) {
                    names.add(column.getColumnName());
                }
            }
        }

        List<Map<String, Object>> matched = new ArrayList<Map<String, Object>>();
        for (DnTableMeta meta : metas) {
            boolean tableMatched = containsKeyword(kw, meta.getDatabaseName(), meta.getTableName(), meta.getTableComment(), meta.getTags());
            LinkedHashSet<String> matchedFieldNames = matchedColumns.get(meta.getId());
            if (!tableMatched && (matchedFieldNames == null || matchedFieldNames.isEmpty())) {
                continue;
            }

            Map<String, Object> row = buildLocalTableSummaryRow(meta, columnCountMap.get(meta.getId()));
            if (matchedFieldNames != null && !matchedFieldNames.isEmpty()) {
                row.put("MATCH_HINT", "字段匹配：" + joinLimited(matchedFieldNames, 5));
            }
            matched.add(row);
            if (matched.size() >= 50) {
                break;
            }
        }
        return matched;
    }

    private Map<Long, Long> getLocalColumnCountMap() {
        QueryWrapper<DnColumnMeta> countQw = new QueryWrapper<DnColumnMeta>();
        countQw.select("table_meta_id", "count(*) as cnt").groupBy("table_meta_id");
        List<Map<String, Object>> countRows = columnMetaMapper.selectMaps(countQw);
        Map<Long, Long> columnCountMap = new HashMap<Long, Long>();
        for (Map<String, Object> row : countRows) {
            Object key = row.get("table_meta_id");
            Object cnt = row.get("cnt");
            if (key != null && cnt != null) {
                columnCountMap.put(Long.valueOf(String.valueOf(key)), Long.valueOf(String.valueOf(cnt)));
            }
        }
        return columnCountMap;
    }

    private Map<String, Object> buildLocalTableSummaryRow(DnTableMeta meta, Long columnCount) {
        Map<String, Object> row = new LinkedHashMap<String, Object>();
        boolean supplemented = "snapshot_only_columns".equalsIgnoreCase(defaultIfBlank(meta.getTags(), ""));
        row.put("TABLE_SCHEMA", meta.getDatabaseName());
        row.put("TABLE_NAME", meta.getTableName());
        row.put("TABLE_COMMENT", meta.getTableComment() != null ? meta.getTableComment() : "");
        row.put("TABLE_ROWS", meta.getRowCount());
        row.put("col_count", columnCount);
        row.put("TAGS", meta.getTags());
        row.put("IS_SUPPLEMENTED", supplemented);
        row.put("SOURCE_BADGE", supplemented ? "自动补齐" : "正式快照");
        return row;
    }

    private boolean containsKeyword(String keyword, String... values) {
        for (String value : values) {
            if (value != null && value.toLowerCase(Locale.ROOT).contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private String joinLimited(Collection<String> values, int limit) {
        StringBuilder sb = new StringBuilder();
        int index = 0;
        for (String value : values) {
            if (value == null || value.trim().isEmpty()) {
                continue;
            }
            if (index > 0) {
                sb.append("，");
            }
            sb.append(value);
            index++;
            if (index >= limit) {
                break;
            }
        }
        return sb.toString();
    }

    private DnDatasource getLiveQueryDatasource() {
        QueryWrapper<DnDatasource> qw = new QueryWrapper<DnDatasource>();
        qw.eq("status", 1).orderByDesc("id");
        List<DnDatasource> datasources = datasourceMapper.selectList(qw);
        for (DnDatasource ds : datasources) {
            if (ds == null || ds.getType() == null) {
                continue;
            }
            String type = metadataService.normalizeDatasourceType(ds.getType());
            if ("postgresql".equals(type) && ds.getHost() != null && !ds.getHost().trim().isEmpty()) {
                return ds;
            }
        }
        return null;
    }

    private int resolveDatasourcePort(DnDatasource datasource) {
        if (datasource.getPort() != null && datasource.getPort() > 0) {
            return datasource.getPort();
        }
        return "postgresql".equals(metadataService.normalizeDatasourceType(datasource.getType())) ? 5432 : 3306;
    }

    private String resolveDatasourcePassword(DnDatasource datasource) {
        return CryptoUtil.decryptSafe(datasource.getPassword(), cryptoKey);
    }

    private Connection openDatasourceConnection(DnDatasource datasource) throws SQLException {
        return metadataService.openConnectionByConnection(
                datasource.getType(),
                datasource.getHost(),
                resolveDatasourcePort(datasource),
                datasource.getDatabaseName(),
                datasource.getUsername(),
                resolveDatasourcePassword(datasource));
    }

    private Map<String, Object> previewByDatasource(DnDatasource datasource, String db, String table) throws SQLException {
        String sql = "SELECT * FROM " + quoteQualified(db, table) + " LIMIT 20";
        try (Connection conn = openDatasourceConnection(datasource);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            int colCount = meta.getColumnCount();
            List<String> headers = new ArrayList<String>();
            for (int i = 1; i <= colCount; i++) {
                headers.add(meta.getColumnName(i));
            }
            List<List<String>> rows = new ArrayList<List<String>>();
            while (rs.next()) {
                List<String> row = new ArrayList<String>();
                for (int i = 1; i <= colCount; i++) {
                    Object value = rs.getObject(i);
                    row.add(value != null ? String.valueOf(value) : "NULL");
                }
                rows.add(row);
            }
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            result.put("headers", headers);
            result.put("rows", rows);
            result.put("rowCount", rows.size());
            return result;
        }
    }

    private Map<String, Object> profileByDatasource(DnDatasource datasource, String db, String table) throws SQLException {
        List<ColumnInfo> columns = metadataService.getColumnsByConnection(
                datasource.getType(),
                datasource.getHost(),
                resolveDatasourcePort(datasource),
                datasource.getDatabaseName(),
                datasource.getUsername(),
                resolveDatasourcePassword(datasource),
                db,
                table);

        long totalRows = 0L;
        try (Connection conn = openDatasourceConnection(datasource);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + quoteQualified(db, table))) {
            if (rs.next()) {
                totalRows = rs.getLong(1);
            }
        }

        List<Map<String, Object>> fieldStats = new ArrayList<Map<String, Object>>();
        int maxProfileFields = Math.min(columns.size(), 30);
        try (Connection conn = openDatasourceConnection(datasource);
             Statement stmt = conn.createStatement()) {
            for (int i = 0; i < maxProfileFields; i++) {
                ColumnInfo col = columns.get(i);
                Map<String, Object> stat = new LinkedHashMap<String, Object>();
                stat.put("name", col.getName());
                stat.put("type", col.getType());
                stat.put("comment", col.getComment());
                stat.put("key", col.getKey());
                stat.put("nullable", col.getNullable());
                try {
                    String colExpr = quoteIdent(col.getName());
                    String sql = "SELECT "
                            + "COUNT(*) FILTER (WHERE " + colExpr + " IS NULL) AS null_count, "
                            + "COUNT(DISTINCT " + colExpr + ") AS distinct_count, "
                            + "MIN(CAST(" + colExpr + " AS TEXT)) AS min_val, "
                            + "MAX(CAST(" + colExpr + " AS TEXT)) AS max_val "
                            + "FROM " + quoteQualified(db, table);
                    try (ResultSet rs = stmt.executeQuery(sql)) {
                        if (rs.next()) {
                            long nullCount = rs.getLong("null_count");
                            stat.put("nullCount", nullCount);
                            stat.put("nullRate", totalRows > 0 ? String.format("%.1f%%", nullCount * 100.0 / totalRows) : "0%");
                            stat.put("distinctCount", rs.getLong("distinct_count"));
                            stat.put("minVal", rs.getString("min_val"));
                            stat.put("maxVal", rs.getString("max_val"));
                        }
                    }
                } catch (SQLException e) {
                    stat.put("error", e.getMessage());
                }
                fieldStats.add(stat);
            }
        }

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("totalRows", totalRows);
        result.put("columnCount", columns.size());
        result.put("fields", fieldStats);
        return result;
    }

    private Map<String, String> generateDdlAndSelectByDatasource(DnDatasource datasource, String db, String table) throws SQLException {
        List<ColumnInfo> columns = metadataService.getColumnsByConnection(
                datasource.getType(),
                datasource.getHost(),
                resolveDatasourcePort(datasource),
                datasource.getDatabaseName(),
                datasource.getUsername(),
                resolveDatasourcePassword(datasource),
                db,
                table);
        Map<String, String> result = new LinkedHashMap<String, String>();

        String tableComment = "";
        DnTableMeta localMeta = findTableMeta(db, table);
        if (localMeta != null && localMeta.getTableComment() != null) {
            tableComment = localMeta.getTableComment();
        }

        StringBuilder ddl = new StringBuilder();
        ddl.append("CREATE TABLE ").append(db).append(".").append(table).append(" (\n");
        for (int i = 0; i < columns.size(); i++) {
            ColumnInfo column = columns.get(i);
            ddl.append("  ").append(column.getName()).append(" ").append(defaultIfBlank(column.getType(), "text"));
            if ("NO".equalsIgnoreCase(column.getNullable())) {
                ddl.append(" NOT NULL");
            }
            if (i < columns.size() - 1) {
                ddl.append(",");
            }
            if (column.getComment() != null && !column.getComment().trim().isEmpty()) {
                ddl.append(" -- ").append(column.getComment().replace("\n", " ").replace("\r", " "));
            }
            ddl.append("\n");
        }
        ddl.append(");");
        if (!tableComment.trim().isEmpty()) {
            ddl.append("\n\nCOMMENT ON TABLE ").append(db).append(".").append(table)
                    .append(" IS '").append(escapeLiteral(tableComment)).append("';");
        }
        result.put("ddl", ddl.toString());

        StringBuilder selectSql = new StringBuilder("SELECT\n");
        for (int i = 0; i < columns.size(); i++) {
            selectSql.append("  ").append(columns.get(i).getName());
            if (i < columns.size() - 1) {
                selectSql.append(",");
            }
            String comment = columns.get(i).getComment();
            if (comment != null && !comment.isEmpty()) {
                selectSql.append(" -- ").append(comment);
            }
            selectSql.append("\n");
        }
        selectSql.append("FROM ").append(db).append(".").append(table).append("\nLIMIT 100;");
        result.put("selectSql", selectSql.toString());
        return result;
    }

    private Map<String, Object> getTableDetailByDatasource(DnDatasource datasource, String db, String table) throws Exception {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        DnTableMeta localMeta = findTableMeta(db, table);
        List<ColumnInfo> columns = metadataService.getColumnsByConnection(
                datasource.getType(),
                datasource.getHost(),
                resolveDatasourcePort(datasource),
                datasource.getDatabaseName(),
                datasource.getUsername(),
                resolveDatasourcePassword(datasource),
                db,
                table);

        Map<String, Object> info = new LinkedHashMap<String, Object>();
        info.put("db", db);
        info.put("table", table);
        info.put("comment", localMeta != null ? defaultIfBlank(localMeta.getTableComment(), "") : "");
        info.put("engine", "Hologres");
        info.put("columnCount", columns.size());
        info.put("updateTime", localMeta != null ? formatDateTime(localMeta.getUpdatedAt()) : "");
        info.put("createTime", localMeta != null ? formatDateTime(localMeta.getCreatedAt()) : "");
        info.put("owner", localMeta != null ? defaultIfBlank(localMeta.getOwner(), "") : "");
        info.put("importance", localMeta != null ? defaultIfBlank(localMeta.getImportance(), "normal") : "normal");
        info.put("sourceBadge", localMeta != null && "snapshot_only_columns".equalsIgnoreCase(defaultIfBlank(localMeta.getTags(), ""))
                ? "自动补齐对象" : "真实数据已接通");
        info.put("isSupplemented", localMeta != null && "snapshot_only_columns".equalsIgnoreCase(defaultIfBlank(localMeta.getTags(), "")));
        info.put("sourceMessage", "当前页面字段、样例数据与探查结果均来自 Hologres 实时只读查询。");

        try (Connection conn = openDatasourceConnection(datasource);
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + quoteQualified(db, table))) {
            if (rs.next()) {
                info.put("rowCount", rs.getLong(1));
            }
        } catch (SQLException e) {
            log.warn("查询 {}.{} 行数失败: {}", db, table, e.getMessage());
        }

        result.put("tableInfo", info);
        result.put("columns", columns);
        result.put("favorited", isFavorited(db, table));
        Long tableMetaId = localMeta != null ? localMeta.getId() : null;
        if (tableMetaId != null) {
            QueryWrapper<DnTableComment> cmtQw = new QueryWrapper<DnTableComment>();
            cmtQw.eq("table_meta_id", tableMetaId);
            result.put("commentCount", tableCommentMapper.selectCount(cmtQw));
        } else {
            result.put("commentCount", 0);
        }
        return result;
    }

    private List<Map<String, Object>> getPartitionsByDatasource(DnDatasource datasource, String db, String table) {
        return Collections.emptyList();
    }

    // ========== 搜索历史 ==========

    public List<DnSearchHistory> getSearchHistory() {
        QueryWrapper<DnSearchHistory> qw = new QueryWrapper<DnSearchHistory>();
        qw.orderByDesc("searched_at").last("LIMIT 10");
        return searchHistoryMapper.selectList(qw);
    }

    public void addSearchHistory(DnSearchHistory history) {
        QueryWrapper<DnSearchHistory> qw = new QueryWrapper<DnSearchHistory>();
        qw.eq("database_name", history.getDatabaseName()).eq("table_name", history.getTableName());
        DnSearchHistory existing = searchHistoryMapper.selectOne(qw);
        if (existing != null) {
            existing.setSearchedAt(LocalDateTime.now());
            searchHistoryMapper.updateById(existing);
        } else {
            history.setSearchedAt(LocalDateTime.now());
            searchHistoryMapper.insert(history);
        }
    }

    public void clearSearchHistory(String createdBy) {
        QueryWrapper<DnSearchHistory> qw = new QueryWrapper<DnSearchHistory>();
        qw.eq("created_by", createdBy);
        searchHistoryMapper.delete(qw);
    }

    // ========== 收藏 ==========

    public List<DnTableFavorite> getFavorites() {
        QueryWrapper<DnTableFavorite> qw = new QueryWrapper<DnTableFavorite>();
        qw.orderByDesc("created_at").last("LIMIT 30");
        return tableFavoriteMapper.selectList(qw);
    }

    public boolean toggleFavorite(String db, String table) {
        QueryWrapper<DnTableFavorite> qw = new QueryWrapper<DnTableFavorite>();
        qw.eq("database_name", db).eq("table_name", table);
        DnTableFavorite existing = tableFavoriteMapper.selectOne(qw);
        if (existing != null) {
            tableFavoriteMapper.deleteById(existing.getId());
            return false;
        } else {
            DnTableFavorite fav = new DnTableFavorite();
            fav.setDatabaseName(db);
            fav.setTableName(table);
            fav.setCreatedBy("default");
            fav.setCreatedAt(LocalDateTime.now());
            tableFavoriteMapper.insert(fav);
            return true;
        }
    }

    public boolean isFavorited(String db, String table) {
        QueryWrapper<DnTableFavorite> qw = new QueryWrapper<DnTableFavorite>();
        qw.eq("database_name", db).eq("table_name", table);
        return tableFavoriteMapper.selectCount(qw) > 0;
    }

    // ========== 热门表 ==========

    public List<Map<String, Object>> getPopularTables() throws SQLException {
        // 先从搜索历史中获取热门表
        QueryWrapper<DnSearchHistory> qw = new QueryWrapper<DnSearchHistory>();
        qw.groupBy("database_name", "table_name")
          .orderByDesc("count(*)").last("LIMIT 10")
          .select("database_name", "table_name", "count(*) as cnt");
        List<Map<String, Object>> historyList = searchHistoryMapper.selectMaps(qw);

        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> h : historyList) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("TABLE_SCHEMA", h.get("database_name"));
            row.put("TABLE_NAME", h.get("table_name"));
            row.put("search_count", h.get("cnt"));
            row.put("TABLE_COMMENT", "");
            row.put("TABLE_ROWS", null);
            row.put("col_count", null);
            result.add(row);
        }

        // 不足 10 个则用全部表填充
        if (result.size() < 10) {
            List<Map<String, Object>> allTables = getAllTablesSummary();
            Set<String> existing = new HashSet<String>();
            for (Map<String, Object> t : result) {
                existing.add(t.get("TABLE_SCHEMA") + "." + t.get("TABLE_NAME"));
            }
            for (Map<String, Object> t : allTables) {
                if (result.size() >= 10) break;
                String key = t.get("TABLE_SCHEMA") + "." + t.get("TABLE_NAME");
                if (!existing.contains(key)) {
                    result.add(t);
                }
            }
        }
        return result;
    }

    // ========== 评论 ==========

    public List<DnTableComment> getComments(String db, String table) {
        Long tableMetaId = getOrCreateTableMetaId(db, table);
        QueryWrapper<DnTableComment> qw = new QueryWrapper<DnTableComment>();
        qw.eq("table_meta_id", tableMetaId).orderByDesc("created_at");
        return tableCommentMapper.selectList(qw);
    }

    public DnTableComment addComment(String db, String table, String content) {
        Long tableMetaId = getOrCreateTableMetaId(db, table);
        DnTableComment comment = new DnTableComment();
        comment.setTableMetaId(tableMetaId);
        comment.setContent(content.trim());
        comment.setCreatedBy("default");
        comment.setCreatedAt(LocalDateTime.now());
        tableCommentMapper.insert(comment);
        return comment;
    }

    public void deleteComment(Long id) {
        tableCommentMapper.deleteById(id);
    }

    // ========== 数据预览 ==========

    public Map<String, Object> preview(String db, String table) throws SQLException {
        if (!hiveConfig.isHiveAvailable()) {
            DnDatasource liveDatasource = getLiveQueryDatasource();
            if (liveDatasource != null) {
                return previewByDatasource(liveDatasource, db, table);
            }
        }
        if (!hiveConfig.isHiveAvailable()) {
            return previewLocalMetadata(db, table);
        }
        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT * FROM " + db + "." + table + " LIMIT 20")) {
            ResultSetMetaData meta = rs.getMetaData();
            int colCount = meta.getColumnCount();
            List<String> headers = new ArrayList<String>();
            for (int i = 1; i <= colCount; i++) {
                String colName = meta.getColumnName(i);
                // Hive 返回的列名可能带 db.table 前缀，去掉
                if (colName.contains(".")) {
                    colName = colName.substring(colName.lastIndexOf('.') + 1);
                }
                headers.add(colName);
            }
            List<List<String>> rows = new ArrayList<List<String>>();
            while (rs.next()) {
                List<String> row = new ArrayList<String>();
                for (int i = 1; i <= colCount; i++) {
                    String val = rs.getString(i);
                    row.add(val != null ? val : "NULL");
                }
                rows.add(row);
            }
            Map<String, Object> result = new HashMap<String, Object>();
            result.put("headers", headers);
            result.put("rows", rows);
            result.put("rowCount", rows.size());
            return result;
        }
    }

    private Map<String, Object> previewLocalMetadata(String db, String table) throws SQLException {
        List<ColumnInfo> columns = getLocalColumns(db, table);
        List<String> headers = new ArrayList<String>();
        for (ColumnInfo column : columns) {
            headers.add(column.getName());
        }
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("headers", headers);
        result.put("rows", Collections.emptyList());
        result.put("rowCount", 0);
        result.put("message", "当前为本地元数据浏览模式，暂未连接实时查询引擎，所以这里只展示字段结构，不展示样例数据。");
        return result;
    }

    // ========== 数据探查 ==========

    public Map<String, Object> profile(String db, String table) throws SQLException {
        if (!hiveConfig.isHiveAvailable()) {
            DnDatasource liveDatasource = getLiveQueryDatasource();
            if (liveDatasource != null) {
                return profileByDatasource(liveDatasource, db, table);
            }
        }
        if (!hiveConfig.isHiveAvailable()) {
            return profileLocalMetadata(db, table);
        }
        List<ColumnInfo> columns = getHiveColumns(db, table);
        List<Map<String, Object>> fieldStats = new ArrayList<Map<String, Object>>();

        // Hive 聚合查询较慢，先查总行数
        long totalRows = 0;
        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + db + "." + table)) {
            if (rs.next()) totalRows = rs.getLong(1);
        }

        // 逐字段统计（限制字段数，避免 Hive 查询过慢）
        int maxProfileFields = Math.min(columns.size(), 30);
        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement()) {
            for (int i = 0; i < maxProfileFields; i++) {
                ColumnInfo col = columns.get(i);
                Map<String, Object> stat = new HashMap<String, Object>();
                stat.put("name", col.getName());
                stat.put("type", col.getType());
                stat.put("comment", col.getComment());
                stat.put("key", "");
                stat.put("nullable", "YES");
                try {
                    String colName = "`" + col.getName() + "`";
                    String sql = "SELECT COUNT(*) AS total, "
                            + "SUM(CASE WHEN " + colName + " IS NULL THEN 1 ELSE 0 END) AS null_count, "
                            + "COUNT(DISTINCT " + colName + ") AS distinct_count "
                            + "FROM " + db + "." + table;
                    try (ResultSet rs = stmt.executeQuery(sql)) {
                        if (rs.next()) {
                            long nullCount = rs.getLong("null_count");
                            stat.put("nullCount", nullCount);
                            stat.put("nullRate", totalRows > 0 ? String.format("%.1f%%", nullCount * 100.0 / totalRows) : "0%");
                            stat.put("distinctCount", rs.getLong("distinct_count"));
                        }
                    }
                } catch (SQLException e) {
                    stat.put("error", e.getMessage());
                }
                fieldStats.add(stat);
            }
        }

        Map<String, Object> result = new HashMap<String, Object>();
        result.put("totalRows", totalRows);
        result.put("columnCount", columns.size());
        result.put("fields", fieldStats);
        return result;
    }

    private Map<String, Object> profileLocalMetadata(String db, String table) throws SQLException {
        DnTableMeta meta = findTableMeta(db, table);
        List<ColumnInfo> columns = getLocalColumns(db, table);
        List<Map<String, Object>> fieldStats = new ArrayList<Map<String, Object>>();
        for (ColumnInfo column : columns) {
            Map<String, Object> stat = new LinkedHashMap<String, Object>();
            stat.put("name", column.getName());
            stat.put("type", column.getType());
            stat.put("comment", column.getComment());
            stat.put("key", column.getKey());
            stat.put("nullable", column.getNullable());
            stat.put("nullCount", null);
            stat.put("nullRate", "-");
            stat.put("distinctCount", null);
            stat.put("minVal", null);
            stat.put("maxVal", null);
            fieldStats.add(stat);
        }

        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("totalRows", meta != null && meta.getRowCount() != null ? meta.getRowCount() : 0L);
        result.put("columnCount", columns.size());
        result.put("fields", fieldStats);
        result.put("message", "当前为本地元数据浏览模式，暂未连接实时查询引擎，因此只展示字段结构信息。");
        return result;
    }

    // ========== DDL / SQL 生成 ==========

    public Map<String, String> generateDdlAndSelect(String db, String table) throws SQLException {
        if (!hiveConfig.isHiveAvailable()) {
            DnDatasource liveDatasource = getLiveQueryDatasource();
            if (liveDatasource != null) {
                return generateDdlAndSelectByDatasource(liveDatasource, db, table);
            }
        }
        if (!hiveConfig.isHiveAvailable()) {
            return generateLocalDdlAndSelect(db, table);
        }
        Map<String, String> result = new HashMap<String, String>();
        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SHOW CREATE TABLE " + db + "." + table)) {
            StringBuilder ddl = new StringBuilder();
            while (rs.next()) {
                ddl.append(rs.getString(1)).append("\n");
            }
            result.put("ddl", ddl.toString().trim());
        }

        List<ColumnInfo> columns = getHiveColumns(db, table);
        StringBuilder selectSql = new StringBuilder("SELECT\n");
        for (int i = 0; i < columns.size(); i++) {
            selectSql.append("  ").append(columns.get(i).getName());
            if (i < columns.size() - 1) selectSql.append(",");
            String comment = columns.get(i).getComment();
            if (comment != null && !comment.isEmpty()) {
                selectSql.append("  -- ").append(comment);
            }
            selectSql.append("\n");
        }
        selectSql.append("FROM ").append(db).append(".").append(table).append("\nLIMIT 100;");
        result.put("selectSql", selectSql.toString());
        return result;
    }

    private Map<String, String> generateLocalDdlAndSelect(String db, String table) throws SQLException {
        List<ColumnInfo> columns = getLocalColumns(db, table);
        Map<String, String> result = new LinkedHashMap<String, String>();

        StringBuilder ddl = new StringBuilder();
        ddl.append("-- 当前为本地元数据模式，根据已导入字段结构生成 DDL 草稿\n");
        ddl.append("CREATE TABLE ").append(db).append(".").append(table).append(" (\n");
        for (int i = 0; i < columns.size(); i++) {
            ColumnInfo column = columns.get(i);
            ddl.append("  ").append(column.getName()).append(" ").append(defaultIfBlank(column.getType(), "string"));
            if ("NO".equalsIgnoreCase(column.getNullable())) {
                ddl.append(" NOT NULL");
            }
            if (i < columns.size() - 1) {
                ddl.append(",");
            }
            if (column.getComment() != null && !column.getComment().trim().isEmpty()) {
                ddl.append(" -- ").append(column.getComment().replace("\n", " ").replace("\r", " "));
            }
            ddl.append("\n");
        }
        ddl.append(");");
        result.put("ddl", ddl.toString());

        StringBuilder selectSql = new StringBuilder();
        selectSql.append("-- 当前为本地元数据模式，以下 SQL 为查询模板\n");
        selectSql.append("SELECT\n");
        for (int i = 0; i < columns.size(); i++) {
            ColumnInfo column = columns.get(i);
            selectSql.append("  ").append(column.getName());
            if (i < columns.size() - 1) {
                selectSql.append(",");
            }
            if (column.getComment() != null && !column.getComment().trim().isEmpty()) {
                selectSql.append(" -- ").append(column.getComment().replace("\n", " ").replace("\r", " "));
            }
            selectSql.append("\n");
        }
        selectSql.append("FROM ").append(db).append(".").append(table).append("\nLIMIT 100;");
        result.put("selectSql", selectSql.toString());
        return result;
    }

    // ========== 表详情 ==========

    public Map<String, Object> getTableDetail(String db, String table) throws Exception {
        if (!hiveConfig.isHiveAvailable()) {
            DnDatasource liveDatasource = getLiveQueryDatasource();
            if (liveDatasource != null) {
                return getTableDetailByDatasource(liveDatasource, db, table);
            }
        }
        if (!hiveConfig.isHiveAvailable()) {
            return getLocalTableDetail(db, table);
        }
        Map<String, Object> result = new HashMap<String, Object>();

        // 用 DESCRIBE FORMATTED 获取表详情
        Map<String, Object> info = new HashMap<String, Object>();
        info.put("db", db);
        info.put("table", table);
        info.put("comment", "");
        info.put("engine", "Hive");

        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("DESCRIBE FORMATTED " + db + "." + table)) {
            while (rs.next()) {
                String col1 = rs.getString(1);
                String col2 = rs.getString(2);
                String col3 = rs.getMetaData().getColumnCount() >= 3 ? rs.getString(3) : null;
                String key1 = col1 != null ? col1.trim() : "";
                String val2 = col2 != null ? col2.trim() : "";
                String val3 = col3 != null ? col3.trim() : "";

                // 格式1: col1=key, col2=value
                if (key1.startsWith("Table:") || key1.equals("Table")) {
                    info.put("table", val2);
                } else if (key1.startsWith("CreateTime")) {
                    info.put("createTime", val2);
                } else if (key1.startsWith("LastAccessTime")) {
                    info.put("updateTime", val2);
                } else if (key1.startsWith("Comment:") || key1.equals("comment")) {
                    info.put("comment", val2);
                } else if (key1.startsWith("Location:") || key1.equals("Location")) {
                    info.put("location", val2);
                } else if (key1.startsWith("InputFormat:") || key1.equals("InputFormat")) {
                    info.put("inputFormat", val2);
                }
                // 格式2: col1="", col2=key, col3=value (统计信息)
                if (key1.isEmpty() && !val2.isEmpty()) {
                    if ("numRows".equals(val2)) {
                        try { info.put("rowCount", Long.parseLong(val3)); } catch (NumberFormatException e) { /* ignore */ }
                    } else if ("totalSize".equals(val2) || "rawDataSize".equals(val2)) {
                        try { info.put("dataLength", Long.parseLong(val3)); } catch (NumberFormatException e) { /* ignore */ }
                    }
                }
            }
        }

        result.put("tableInfo", info);
        result.put("columns", getHiveColumns(db, table));
        result.put("favorited", isFavorited(db, table));
        Long tableMetaId = findTableMetaId(db, table);
        if (tableMetaId != null) {
            QueryWrapper<DnTableComment> cmtQw = new QueryWrapper<DnTableComment>();
            cmtQw.eq("table_meta_id", tableMetaId);
            result.put("commentCount", tableCommentMapper.selectCount(cmtQw));
        } else {
            result.put("commentCount", 0);
        }
        return result;
    }

    private Map<String, Object> getLocalTableDetail(String db, String table) throws SQLException {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        DnTableMeta meta = findTableMeta(db, table);
        List<ColumnInfo> columns = getLocalColumns(db, table);

        Map<String, Object> info = new LinkedHashMap<String, Object>();
        info.put("db", db);
        info.put("table", table);
        info.put("comment", meta != null ? defaultIfBlank(meta.getTableComment(), "") : "");
        info.put("engine", "Hologres（本地元数据模式）");
        info.put("rowCount", meta != null ? meta.getRowCount() : null);
        info.put("columnCount", columns.size());
        info.put("createTime", meta != null ? formatDateTime(meta.getCreatedAt()) : "");
        info.put("updateTime", meta != null ? formatDateTime(meta.getUpdatedAt()) : "");
        info.put("owner", meta != null ? defaultIfBlank(meta.getOwner(), "") : "");
        info.put("importance", meta != null ? defaultIfBlank(meta.getImportance(), "normal") : "normal");
        boolean supplemented = meta != null && "snapshot_only_columns".equalsIgnoreCase(defaultIfBlank(meta.getTags(), ""));
        info.put("isSupplemented", supplemented);
        info.put("sourceBadge", supplemented ? "自动补齐对象" : "正式快照对象");
        info.put("sourceMessage", supplemented
                ? "该对象未出现在原始表清单中，是根据字段快照自动补齐生成，用于保证字段浏览与搜索结果完整。"
                : "该对象来自正式导出的 Hologres 表快照。");
        result.put("tableInfo", info);
        result.put("columns", columns);
        result.put("favorited", isFavorited(db, table));

        Long tableMetaId = meta != null ? meta.getId() : null;
        if (tableMetaId != null) {
            QueryWrapper<DnTableComment> cmtQw = new QueryWrapper<DnTableComment>();
            cmtQw.eq("table_meta_id", tableMetaId);
            result.put("commentCount", tableCommentMapper.selectCount(cmtQw));
        } else {
            result.put("commentCount", 0);
        }
        result.put("mode", "metadata");
        result.put("message", "当前为本地元数据浏览模式。");
        return result;
    }

    // ========== 内部方法 ==========

    private DnTableMeta findTableMeta(String db, String table) {
        QueryWrapper<DnTableMeta> qw = new QueryWrapper<DnTableMeta>();
        qw.eq("database_name", db).eq("table_name", table).last("LIMIT 1");
        return tableMetaMapper.selectOne(qw);
    }

    private Long findTableMetaId(String db, String table) {
        DnTableMeta meta = findTableMeta(db, table);
        return meta != null ? meta.getId() : null;
    }

    private Long getOrCreateTableMetaId(String db, String table) {
        Long id = findTableMetaId(db, table);
        if (id != null) return id;
        try {
            DnTableMeta meta = new DnTableMeta();
            meta.setDatasourceId(0L);
            meta.setDatabaseName(db);
            meta.setTableName(table);
            meta.setCreatedAt(LocalDateTime.now());
            meta.setUpdatedAt(LocalDateTime.now());
            tableMetaMapper.insert(meta);
            return meta.getId();
        } catch (Exception e) {
            Long retryId = findTableMetaId(db, table);
            if (retryId != null) return retryId;
            throw e;
        }
    }

    // ========== 分区信息 ==========

    /**
     * 获取 Hive 表的分区列表，包含分区值、数据量、创建时间、修改时间
     */
    public List<Map<String, Object>> getPartitions(String db, String table) throws SQLException {
        if (!hiveConfig.isHiveAvailable()) {
            DnDatasource liveDatasource = getLiveQueryDatasource();
            if (liveDatasource != null) {
                return getPartitionsByDatasource(liveDatasource, db, table);
            }
        }
        if (!hiveConfig.isHiveAvailable()) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> partitions = new ArrayList<Map<String, Object>>();

        // 1. 获取所有分区
        List<String> partitionSpecs = new ArrayList<String>();
        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SHOW PARTITIONS " + db + "." + table)) {
            while (rs.next()) {
                partitionSpecs.add(rs.getString(1));
            }
        } catch (SQLException e) {
            // 非分区表会抛异常，返回空列表
            if (e.getMessage() != null && e.getMessage().contains("not a partitioned table")) {
                return partitions;
            }
            throw e;
        }

        // 2. 逐个分区获取元数据
        try (Connection conn = hiveConfig.getConnection();
             Statement stmt = conn.createStatement()) {
            for (String spec : partitionSpecs) {
                Map<String, Object> pInfo = new LinkedHashMap<String, Object>();
                // spec 格式: dt=2026-03-28 或 dt=2026-03-28/hour=01
                pInfo.put("partition", spec);

                // 解析分区条件用于 DESCRIBE FORMATTED
                String partitionCond = spec.replace("/", ", ");
                // dt=2026-03-28 -> dt='2026-03-28'
                StringBuilder formattedCond = new StringBuilder();
                String[] parts = partitionCond.split(", ");
                for (int i = 0; i < parts.length; i++) {
                    String[] kv = parts[i].split("=", 2);
                    if (i > 0) formattedCond.append(", ");
                    formattedCond.append(kv[0]).append("='").append(kv.length > 1 ? kv[1] : "").append("'");
                }

                long totalSize = 0;
                long numRows = 0;
                String createTime = "";
                String lastDdlTime = "";

                try {
                    String sql = "DESCRIBE FORMATTED " + db + "." + table
                            + " PARTITION (" + formattedCond.toString() + ")";
                    try (ResultSet rs = stmt.executeQuery(sql)) {
                        while (rs.next()) {
                            String col1 = rs.getString(1);
                            String col2 = rs.getString(2);
                            String col3 = rs.getMetaData().getColumnCount() >= 3 ? rs.getString(3) : null;

                            // DESCRIBE FORMATTED 有两种格式:
                            // 格式1: col1=key, col2=value (如 CreateTime:)
                            // 格式2: col1="", col2=key, col3=value (如 numRows, totalSize, transient_lastDdlTime)
                            String key1 = col1 != null ? col1.trim() : "";
                            String val2 = col2 != null ? col2.trim() : "";
                            String val3 = col3 != null ? col3.trim() : "";

                            if (key1.startsWith("CreateTime")) {
                                createTime = val2;
                            } else if (key1.isEmpty() && !val2.isEmpty()) {
                                // 统计信息行: col1为空, col2=key, col3=value
                                if ("transient_lastDdlTime".equals(val2)) {
                                    if (!val3.isEmpty()) {
                                        try {
                                            long ts = Long.parseLong(val3);
                                            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
                                            lastDdlTime = sdf.format(new java.util.Date(ts * 1000));
                                        } catch (NumberFormatException e) {
                                            lastDdlTime = val3;
                                        }
                                    }
                                } else if ("totalSize".equals(val2)) {
                                    try { totalSize = Long.parseLong(val3); } catch (Exception e) { /* ignore */ }
                                } else if ("numRows".equals(val2)) {
                                    try { numRows = Long.parseLong(val3); } catch (Exception e) { /* ignore */ }
                                }
                            }
                        }
                    }
                } catch (SQLException e) {
                    log.warn("获取分区 {} 元数据失败: {}", spec, e.getMessage());
                }

                // Hive 统计信息不可靠，直接查真实行数和文件大小
                // 分区数 <= 30 时逐分区查行数，避免分区过多时太慢
                if (partitionSpecs.size() <= 30 && numRows == 0) {
                    try (Connection countConn = hiveConfig.getConnection();
                         Statement countStmt = countConn.createStatement()) {
                        String whereCond = formattedCond.toString().replace(",", " AND ");
                        String countSql = "SELECT COUNT(*) FROM " + db + "." + table
                                + " WHERE " + whereCond;
                        try (ResultSet crs = countStmt.executeQuery(countSql)) {
                            if (crs.next()) numRows = crs.getLong(1);
                        }
                    } catch (SQLException e) {
                        log.warn("查询分区 {} 行数失败: {}", spec, e.getMessage());
                    }
                }
                // 如果 totalSize 为 0，通过 HDFS 命令获取
                if (totalSize == 0) {
                    totalSize = getHdfsPartitionSize(db, table, spec);
                }

                pInfo.put("numRows", numRows);
                pInfo.put("totalSize", totalSize);
                pInfo.put("totalSizeDisplay", formatBytes(totalSize));
                pInfo.put("createTime", createTime);
                pInfo.put("lastModified", lastDdlTime);
                partitions.add(pInfo);
            }
        }

        return partitions;
    }

    @Value("${hadoop.home:#{systemProperties['HADOOP_HOME'] ?: '/opt/hadoop'}}")
    private String hadoopHome;

    /**
     * 通过 hdfs dfs -du -s 获取分区目录的真实文件大小
     */
    private long getHdfsPartitionSize(String db, String table, String partitionSpec) {
        try {
            String path = hiveWarehouse + "/" + db + ".db/" + table + "/" + partitionSpec;
            String hadoopDir = System.getenv("HADOOP_HOME") != null
                    ? System.getenv("HADOOP_HOME")
                    : hadoopHome;
            String hdfsCmd = hadoopDir + "/bin/hdfs";

            ProcessBuilder pb = new ProcessBuilder(hdfsCmd, "dfs", "-du", "-s", path);
            pb.redirectErrorStream(true);
            Map<String, String> env = pb.environment();
            env.put("HADOOP_HOME", hadoopDir);
            if (System.getenv("JAVA_HOME") != null) {
                env.put("JAVA_HOME", System.getenv("JAVA_HOME"));
            } else {
                env.put("JAVA_HOME", "/Library/Java/JavaVirtualMachines/zulu-8.jdk/Contents/Home");
            }

            Process proc = pb.start();
            StringBuilder sb = new StringBuilder();
            try (java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(proc.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append("\n");
                }
            }
            proc.waitFor(10, java.util.concurrent.TimeUnit.SECONDS);

            if (proc.exitValue() == 0) {
                String output = sb.toString().trim();
                // 跳过 WARN 行，找到数据行
                for (String line : output.split("\n")) {
                    line = line.trim();
                    if (!line.isEmpty() && !line.contains("WARN") && Character.isDigit(line.charAt(0))) {
                        String[] parts = line.split("\\s+");
                        if (parts.length >= 1) {
                            return Long.parseLong(parts[0]);
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("获取 HDFS 分区大小失败: {}.{}/{}, 原因: {}", db, table, partitionSpec, e.getMessage());
        }
        return 0;
    }

    private String formatBytes(long bytes) {
        if (bytes <= 0) return "0 B";
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int idx = 0;
        double size = bytes;
        while (size >= 1024 && idx < units.length - 1) {
            size /= 1024;
            idx++;
        }
        return String.format("%.1f %s", size, units[idx]);
    }

    private String defaultIfBlank(String value, String defaultValue) {
        if (value == null || value.trim().isEmpty()) {
            return defaultValue;
        }
        return value;
    }

    private String formatDateTime(LocalDateTime value) {
        if (value == null) {
            return "";
        }
        return DATE_TIME_FORMATTER.format(value);
    }

    private String quoteQualified(String db, String table) {
        return quoteIdent(db) + "." + quoteIdent(table);
    }

    private String quoteIdent(String name) {
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private String escapeLiteral(String value) {
        return value == null ? "" : value.replace("'", "''");
    }

    private String extractJsonArray(String text) {
        int start = text.indexOf('[');
        if (start == -1) return null;
        int end = text.lastIndexOf(']');
        if (end == -1 || end <= start) return null;
        return text.substring(start, end + 1);
    }
}
