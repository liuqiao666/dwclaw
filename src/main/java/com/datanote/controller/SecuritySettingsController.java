package com.datanote.controller;

import com.datanote.model.R;
import com.datanote.service.SystemSettingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 系统安全策略设置控制器。
 */
@RestController
@RequestMapping("/api/system/security-settings")
@RequiredArgsConstructor
@Tag(name = "安全设置", description = "登录策略、风险确认与关键配置安全状态")
public class SecuritySettingsController {

    private final SystemSettingService systemSettingService;

    @GetMapping
    @Operation(summary = "获取安全设置")
    public R<Map<String, Object>> getSettings() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("highRiskConfirm", systemSettingService.getBoolean("security.high-risk-confirm", true));
        data.put("showAuditHint", systemSettingService.getBoolean("security.show-audit-hint", true));
        data.put("maskSensitiveConfig", systemSettingService.getBoolean("security.mask-sensitive-config", true));
        data.put("websocketEnabled", systemSettingService.getBoolean("security.websocket-enabled", true));
        data.put("aiConfigReady", !systemSettingService.getDecrypted("ai.api-key", "").isEmpty());
        data.put("hivePasswordConfigured", !systemSettingService.getDecrypted("hive.password", "").isEmpty());
        data.put("authPasswordConfigured", !systemSettingService.getDecrypted("datanote.auth.password", "").isEmpty());
        data.put("riskHint", "V1 仅提供单管理员模式下的安全策略与配置状态，不包含完整审计中心。");
        return R.ok(data);
    }

    @PostMapping
    @Operation(summary = "保存安全设置")
    public R<Map<String, Object>> saveSettings(@RequestBody Map<String, Object> body) {
        saveBoolean(body, "highRiskConfirm", "security.high-risk-confirm", "高风险操作二次确认");
        saveBoolean(body, "showAuditHint", "security.show-audit-hint", "显示审计提示");
        saveBoolean(body, "maskSensitiveConfig", "security.mask-sensitive-config", "敏感配置脱敏展示");
        saveBoolean(body, "websocketEnabled", "security.websocket-enabled", "启用实时推送");
        return R.ok(getSettings().getData());
    }

    private void saveBoolean(Map<String, Object> body, String field, String key, String description) {
        if (body.containsKey(field)) {
            boolean value = Boolean.parseBoolean(String.valueOf(body.get(field)));
            systemSettingService.saveBoolean(key, value, description);
        }
    }
}
