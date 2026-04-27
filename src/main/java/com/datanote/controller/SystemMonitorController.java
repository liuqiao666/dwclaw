package com.datanote.controller;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.datanote.mapper.DnTaskExecutionMapper;
import com.datanote.model.DnTaskExecution;
import com.datanote.model.R;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统监控聚合接口。
 */
@RestController
@RequestMapping("/api/system-monitor")
@RequiredArgsConstructor
@Tag(name = "系统监控", description = "平台健康度、最近失败与最近活动")
public class SystemMonitorController {

    private final DashboardController dashboardController;
    private final DnTaskExecutionMapper taskExecutionMapper;

    @GetMapping("/summary")
    @Operation(summary = "系统监控总览")
    public R<Map<String, Object>> summary() {
        Map<String, Object> data = new LinkedHashMap<>();
        Map<String, Object> stats = dashboardController.stats(false).getData();
        List<Map<String, Object>> services = dashboardController.services().getData();

        QueryWrapper<DnTaskExecution> runningQw = new QueryWrapper<>();
        runningQw.eq("status", "RUNNING");
        long runningCount = taskExecutionMapper.selectCount(runningQw);

        QueryWrapper<DnTaskExecution> failed24hQw = new QueryWrapper<>();
        failed24hQw.eq("status", "FAILED")
                .ge("created_at", LocalDateTime.now().minusHours(24));
        long failed24h = taskExecutionMapper.selectCount(failed24hQw);

        long aliveServices = services.stream().filter(s -> Boolean.TRUE.equals(s.get("alive"))).count();

        data.put("stats", stats);
        data.put("services", services);
        data.put("aliveServices", aliveServices);
        data.put("totalServices", services.size());
        data.put("runningCount", runningCount);
        data.put("failed24h", failed24h);
        data.put("healthStatus", failed24h > 0 ? "warning" : (aliveServices == services.size() ? "healthy" : "degraded"));
        return R.ok(data);
    }

    @GetMapping("/recent-failures")
    @Operation(summary = "最近失败记录")
    public R<List<DnTaskExecution>> recentFailures() {
        QueryWrapper<DnTaskExecution> qw = new QueryWrapper<>();
        qw.eq("status", "FAILED")
                .orderByDesc("start_time", "id")
                .last("LIMIT 20");
        return R.ok(taskExecutionMapper.selectList(qw));
    }

    @GetMapping("/recent-activities")
    @Operation(summary = "最近活动记录")
    public R<List<DnTaskExecution>> recentActivities() {
        QueryWrapper<DnTaskExecution> qw = new QueryWrapper<>();
        qw.orderByDesc("start_time", "id")
                .last("LIMIT 20");
        return R.ok(taskExecutionMapper.selectList(qw));
    }
}
