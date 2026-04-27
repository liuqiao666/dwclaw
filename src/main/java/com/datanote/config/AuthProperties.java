package com.datanote.config;

import com.datanote.mapper.DnSystemConfigMapper;
import com.datanote.model.DnSystemConfig;
import com.datanote.util.CryptoUtil;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;

/**
 * 认证配置属性
 */
@Data
@Component
@ConfigurationProperties(prefix = "datanote.auth")
public class AuthProperties {

    /** 登录用户名 */
    private String username = "admin";

    /** 登录密码，为空则不启用认证 */
    private String password = "";

    /** 显式认证开关；为空时回退到密码非空判定 */
    private Boolean enabledOverride;

    @Autowired(required = false)
    private DnSystemConfigMapper systemConfigMapper;

    @Value("${datanote.crypto.key:}")
    private String cryptoKey;

    @PostConstruct
    public void loadFromDb() {
        try {
            String dbUsername = getConfig("datanote.auth.username");
            String dbPassword = getConfig("datanote.auth.password");
            String dbEnabled = getConfig("datanote.auth.enabled");

            if (dbUsername != null && !dbUsername.trim().isEmpty()) {
                this.username = dbUsername.trim();
            }
            if (dbPassword != null) {
                String decrypted = CryptoUtil.decrypt(dbPassword, cryptoKey);
                this.password = decrypted != null ? decrypted : dbPassword;
            }
            if (dbEnabled != null && !dbEnabled.trim().isEmpty()) {
                this.enabledOverride = Boolean.parseBoolean(dbEnabled.trim());
            }
        } catch (Exception ignored) {
            // 本地轻量模式下允许静默降级到 application.yml 默认值
        }
    }

    /**
     * 判断是否启用认证（密码非空时启用）
     */
    public boolean isEnabled() {
        if (enabledOverride != null) {
            return enabledOverride;
        }
        return password != null && !password.trim().isEmpty();
    }

    public void applyProfile(String newUsername, Boolean enabled) {
        if (newUsername != null && !newUsername.trim().isEmpty()) {
            this.username = newUsername.trim();
        }
        if (enabled != null) {
            this.enabledOverride = enabled;
        }
    }

    public void applyPassword(String newPassword) {
        this.password = newPassword == null ? "" : newPassword;
    }

    private String getConfig(String key) {
        if (systemConfigMapper == null) {
            return null;
        }
        DnSystemConfig cfg = systemConfigMapper.selectById(key);
        return cfg != null ? cfg.getConfigValue() : null;
    }
}
