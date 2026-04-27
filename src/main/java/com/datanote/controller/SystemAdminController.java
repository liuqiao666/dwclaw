package com.datanote.controller;

import com.datanote.config.AuthProperties;
import com.datanote.model.R;
import com.datanote.service.SystemSettingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 管理员账号设置控制器。
 */
@RestController
@RequestMapping("/api/system/admin-profile")
@RequiredArgsConstructor
@Tag(name = "管理员配置", description = "单管理员模式下的管理员账号与认证配置")
public class SystemAdminController {

    private final AuthProperties authProperties;
    private final SystemSettingService systemSettingService;

    @GetMapping
    @Operation(summary = "获取管理员配置")
    public R<Map<String, Object>> getProfile() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("username", authProperties.getUsername());
        data.put("authEnabled", authProperties.isEnabled());
        data.put("passwordConfigured", authProperties.getPassword() != null && !authProperties.getPassword().trim().isEmpty());
        data.put("mode", authProperties.isEnabled() ? "认证访问" : "本地直通");
        data.put("sessionHint", authProperties.isEnabled()
                ? "当前为受保护模式，访问 API 需先登录。"
                : "当前为本地单管理员模式，系统会自动以管理员身份访问 API。");
        data.put("updatedAt", systemSettingService.get("datanote.auth.updated-at", ""));
        return R.ok(data);
    }

    @PostMapping
    @Operation(summary = "保存管理员配置")
    public R<Map<String, Object>> saveProfile(@RequestBody Map<String, Object> body) {
        String username = body.get("username") == null ? null : String.valueOf(body.get("username"));
        Boolean authEnabled = body.get("authEnabled") == null ? null : Boolean.valueOf(String.valueOf(body.get("authEnabled")));
        if (username != null && !username.trim().isEmpty()) {
            systemSettingService.save("datanote.auth.username", username.trim(), "管理员用户名");
        }
        if (authEnabled != null) {
            systemSettingService.saveBoolean("datanote.auth.enabled", authEnabled, "是否启用登录认证");
        }
        systemSettingService.save("datanote.auth.updated-at", LocalDateTime.now().toString(), "管理员配置更新时间");
        authProperties.applyProfile(username, authEnabled);
        return R.ok(getProfile().getData());
    }

    @PostMapping("/password")
    @Operation(summary = "重置管理员密码")
    public R<Map<String, Object>> resetPassword(@RequestBody Map<String, String> body) {
        String password = body.get("password");
        if (password == null || password.trim().isEmpty()) {
            return R.fail("密码不能为空");
        }
        systemSettingService.saveEncrypted("datanote.auth.password", password, "管理员密码");
        systemSettingService.save("datanote.auth.updated-at", LocalDateTime.now().toString(), "管理员配置更新时间");
        authProperties.applyPassword(password);
        return R.ok(getProfile().getData());
    }
}
