package com.datanote.service;

import com.datanote.mapper.DnSystemConfigMapper;
import com.datanote.model.DnSystemConfig;
import com.datanote.util.CryptoUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统配置读写服务，统一处理明文/加密字段与布尔值转换。
 */
@Service
@RequiredArgsConstructor
public class SystemSettingService {

    private final DnSystemConfigMapper systemConfigMapper;

    @Value("${datanote.crypto.key:}")
    private String cryptoKey;

    public String get(String key, String defaultValue) {
        DnSystemConfig cfg = systemConfigMapper.selectById(key);
        return cfg == null || cfg.getConfigValue() == null ? defaultValue : cfg.getConfigValue();
    }

    public String getDecrypted(String key, String defaultValue) {
        String value = get(key, defaultValue);
        if (value == null || value.isEmpty() || cryptoKey == null || cryptoKey.isEmpty()) {
            return value;
        }
        String decrypted = CryptoUtil.decrypt(value, cryptoKey);
        return decrypted != null ? decrypted : value;
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        String value = get(key, null);
        return value == null || value.trim().isEmpty() ? defaultValue : Boolean.parseBoolean(value.trim());
    }

    public void save(String key, String value, String description) {
        DnSystemConfig cfg = systemConfigMapper.selectById(key);
        if (cfg == null) {
            cfg = new DnSystemConfig();
            cfg.setConfigKey(key);
        }
        cfg.setConfigValue(value);
        cfg.setDescription(description);
        cfg.setUpdatedAt(LocalDateTime.now());
        if (systemConfigMapper.selectById(key) == null) {
            systemConfigMapper.insert(cfg);
        } else {
            systemConfigMapper.updateById(cfg);
        }
    }

    public void saveBoolean(String key, boolean value, String description) {
        save(key, String.valueOf(value), description);
    }

    public void saveEncrypted(String key, String value, String description) {
        if (value == null) {
            return;
        }
        String encrypted = value;
        if (!value.isEmpty() && cryptoKey != null && !cryptoKey.isEmpty()) {
            encrypted = CryptoUtil.encrypt(value, cryptoKey);
        }
        save(key, encrypted, description);
    }

    public Map<String, String> getByPrefix(String prefix) {
        List<DnSystemConfig> rows = systemConfigMapper.selectList(null);
        Map<String, String> result = new LinkedHashMap<>();
        String normalizedPrefix = prefix.endsWith(".") ? prefix : prefix + ".";
        for (DnSystemConfig row : rows) {
            if (row.getConfigKey() != null && row.getConfigKey().startsWith(normalizedPrefix)) {
                result.put(row.getConfigKey(), row.getConfigValue());
            }
        }
        return result;
    }
}
