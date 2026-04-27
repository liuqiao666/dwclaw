package com.datanote.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.datanote.mapper.DnScriptMapper;
import com.datanote.mapper.DnScriptVersionMapper;
import com.datanote.mapper.DnSyncTaskMapper;
import com.datanote.mapper.DnTaskExecutionMapper;
import com.datanote.model.DnScript;
import com.datanote.model.DnScriptVersion;
import com.datanote.model.DnSyncTask;
import com.datanote.model.DnTaskExecution;
import com.datanote.model.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 发布管理聚合控制器。
 */
@RestController
@RequestMapping("/api/project-release")
@RequiredArgsConstructor
@Tag(name = "发布管理", description = "统一聚合脚本与同步任务的发布信息")
public class ProjectReleaseController {

    private final DnScriptMapper scriptMapper;
    private final DnSyncTaskMapper syncTaskMapper;
    private final DnScriptVersionMapper scriptVersionMapper;
    private final DnTaskExecutionMapper taskExecutionMapper;

    @GetMapping("/overview")
    @Operation(summary = "发布管理概览")
    public R<Map<String, Object>> overview() {
        List<Map<String, Object>> releases = buildReleaseRows(null, null, null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", releases.size());
        result.put("online", releases.stream().filter(r -> "online".equals(r.get("status"))).count());
        result.put("offline", releases.stream().filter(r -> !"online".equals(r.get("status"))).count());

        LocalDate today = LocalDate.now();
        long todayPublished = scriptVersionMapper.selectList(new QueryWrapper<DnScriptVersion>()
                        .eq("version_type", "online")
                        .ge("committed_at", today.atStartOfDay()))
                .size();
        result.put("todayPublished", todayPublished);

        QueryWrapper<DnTaskExecution> failedQw = new QueryWrapper<>();
        failedQw.eq("status", "FAILED").ge("start_time", LocalDateTime.now().minusDays(7));
        result.put("recentFailed", taskExecutionMapper.selectCount(failedQw));
        return R.ok(result);
    }

    @GetMapping("/list")
    @Operation(summary = "发布对象列表")
    public R<List<Map<String, Object>>> list(@RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) String type,
                                             @RequestParam(required = false) String status) {
        return R.ok(buildReleaseRows(keyword, type, status));
    }

    @GetMapping("/{type}/{id}/detail")
    @Operation(summary = "发布对象详情")
    public R<Map<String, Object>> detail(@PathVariable String type, @PathVariable Long id) {
        Map<String, Object> data = new LinkedHashMap<>();
        if ("script".equalsIgnoreCase(type)) {
            DnScript script = scriptMapper.selectById(id);
            if (script == null) {
                return R.fail("脚本不存在");
            }
            data.put("basic", buildScriptReleaseRow(script));
            data.put("versions", listScriptVersions(id));
            data.put("executions", listExecutions(id, "script"));
            data.put("risks", buildScriptRisks(script));
        } else if ("syncTask".equalsIgnoreCase(type)) {
            DnSyncTask task = syncTaskMapper.selectById(id);
            if (task == null) {
                return R.fail("同步任务不存在");
            }
            data.put("basic", buildSyncReleaseRow(task));
            data.put("versions", Collections.emptyList());
            data.put("executions", listExecutions(id, "syncTask"));
            data.put("risks", buildSyncRisks(task));
        } else {
            return R.fail("不支持的发布类型");
        }
        return R.ok(data);
    }

    private List<Map<String, Object>> buildReleaseRows(String keyword, String type, String status) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (type == null || type.isEmpty() || "script".equalsIgnoreCase(type)) {
            for (DnScript script : scriptMapper.selectList(null)) {
                Map<String, Object> row = buildScriptReleaseRow(script);
                if (matchesReleaseFilter(row, keyword, type, status)) {
                    result.add(row);
                }
            }
        }
        if (type == null || type.isEmpty() || "syncTask".equalsIgnoreCase(type) || "sync".equalsIgnoreCase(type)) {
            for (DnSyncTask task : syncTaskMapper.selectList(null)) {
                Map<String, Object> row = buildSyncReleaseRow(task);
                if (matchesReleaseFilter(row, keyword, "syncTask", status)) {
                    result.add(row);
                }
            }
        }
        result.sort((a, b) -> String.valueOf(Optional.ofNullable(b.get("updatedAt")).orElse(""))
                .compareTo(String.valueOf(Optional.ofNullable(a.get("updatedAt")).orElse(""))));
        return result;
    }

    private boolean matchesReleaseFilter(Map<String, Object> row, String keyword, String type, String status) {
        if (status != null && !status.isEmpty() && !status.equals(String.valueOf(row.get("status")))) {
            return false;
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            String text = (String.valueOf(row.get("name")) + " " + String.valueOf(row.get("projectName"))).toLowerCase(Locale.ROOT);
            return text.contains(keyword.trim().toLowerCase(Locale.ROOT));
        }
        return true;
    }

    private Map<String, Object> buildScriptReleaseRow(DnScript script) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", script.getId());
        row.put("type", "script");
        row.put("name", script.getScriptName());
        row.put("projectName", "未关联项目");
        row.put("status", script.getScheduleStatus() == null ? "offline" : script.getScheduleStatus());
        row.put("mode", script.getDsWorkflowCode() != null && script.getDsWorkflowCode() > 0 ? "DS" : "LOCAL");
        row.put("cron", script.getScheduleCron());
        row.put("updatedAt", script.getUpdatedAt() == null ? "" : script.getUpdatedAt().toString());
        row.put("lastPublishedAt", findLastPublishedAt(script.getId()));
        row.put("lastPublishedBy", findLastPublishedBy(script.getId()));
        row.put("databaseName", script.getDatabaseName());
        row.put("description", script.getDescription());
        return row;
    }

    private Map<String, Object> buildSyncReleaseRow(DnSyncTask task) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", task.getId());
        row.put("type", "syncTask");
        row.put("name", task.getTaskName());
        row.put("projectName", "未关联项目");
        row.put("status", task.getScheduleStatus() == null ? "offline" : task.getScheduleStatus());
        row.put("mode", task.getDsWorkflowCode() != null && task.getDsWorkflowCode() > 0 ? "DS" : "LOCAL");
        row.put("cron", task.getScheduleCron());
        row.put("updatedAt", task.getUpdatedAt() == null ? "" : task.getUpdatedAt().toString());
        row.put("lastPublishedAt", task.getScheduleStatus() != null ? String.valueOf(task.getUpdatedAt()) : "");
        row.put("lastPublishedBy", task.getCreatedBy() == null || task.getCreatedBy().isEmpty() ? "system" : task.getCreatedBy());
        row.put("databaseName", task.getTargetDb());
        row.put("description", task.getSourceDb() + "." + task.getSourceTable() + " -> " + task.getTargetDb() + "." + task.getTargetTable());
        return row;
    }

    private String findLastPublishedAt(Long scriptId) {
        QueryWrapper<DnScriptVersion> qw = new QueryWrapper<>();
        qw.eq("script_id", scriptId)
                .eq("version_type", "online")
                .orderByDesc("committed_at", "id")
                .last("LIMIT 1");
        DnScriptVersion version = scriptVersionMapper.selectOne(qw);
        return version == null || version.getCommittedAt() == null ? "" : version.getCommittedAt().toString();
    }

    private String findLastPublishedBy(Long scriptId) {
        QueryWrapper<DnScriptVersion> qw = new QueryWrapper<>();
        qw.eq("script_id", scriptId)
                .eq("version_type", "online")
                .orderByDesc("committed_at", "id")
                .last("LIMIT 1");
        DnScriptVersion version = scriptVersionMapper.selectOne(qw);
        return version == null || version.getCommittedBy() == null ? "system" : version.getCommittedBy();
    }

    private List<DnScriptVersion> listScriptVersions(Long scriptId) {
        QueryWrapper<DnScriptVersion> qw = new QueryWrapper<>();
        qw.eq("script_id", scriptId)
                .orderByDesc("committed_at", "id")
                .last("LIMIT 20");
        return scriptVersionMapper.selectList(qw);
    }

    private List<DnTaskExecution> listExecutions(Long id, String taskType) {
        QueryWrapper<DnTaskExecution> qw = new QueryWrapper<>();
        if ("script".equals(taskType)) {
            qw.eq("script_id", id);
        } else {
            qw.eq("sync_task_id", id);
        }
        qw.orderByDesc("start_time", "id")
                .last("LIMIT 20");
        return taskExecutionMapper.selectList(qw);
    }

    private List<String> buildScriptRisks(DnScript script) {
        List<String> risks = new ArrayList<>();
        if (script.getContent() == null || script.getContent().trim().isEmpty()) {
            risks.add("脚本内容为空，无法上线。");
        }
        if (script.getScheduleCron() == null || script.getScheduleCron().trim().isEmpty()) {
            risks.add("未配置调度 Cron。");
        }
        if (!"online".equals(script.getScheduleStatus())) {
            risks.add("当前未上线。");
        }
        if (risks.isEmpty()) {
            risks.add("当前未发现明显发布风险。");
        }
        return risks;
    }

    private List<String> buildSyncRisks(DnSyncTask task) {
        List<String> risks = new ArrayList<>();
        if (task.getSourceDb() == null || task.getSourceTable() == null || task.getTargetTable() == null) {
            risks.add("同步任务的源表或目标表信息不完整。");
        }
        if (task.getScheduleCron() == null || task.getScheduleCron().trim().isEmpty()) {
            risks.add("未配置调度 Cron。");
        }
        if (!"online".equals(task.getScheduleStatus())) {
            risks.add("当前未上线。");
        }
        if (risks.isEmpty()) {
            risks.add("当前未发现明显发布风险。");
        }
        return risks;
    }
}
