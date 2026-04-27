package com.datanote.service;

import com.datanote.DataNoteApplication;
import com.datanote.model.ColumnInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        classes = DataNoteApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.main.banner-mode=off",
                "logging.level.root=ERROR",
                "logging.level.com.datanote=ERROR"
        }
)
@ActiveProfiles("local")
class LocalMetadataImportVerificationTest {

    @Autowired
    private DataMapService dataMapService;

    @Test
    void shouldBrowseImportedLocalMetadata() throws Exception {
        List<String> databases = dataMapService.getHiveDatabases();
        assertTrue(databases.contains("bi_ads"));
        assertTrue(databases.contains("bi_dim"));
        assertTrue(databases.contains("bi_dwd"));
        assertTrue(databases.contains("bi_dws"));
        assertTrue(databases.contains("bi_ods"));

        List<String> biAdsTables = dataMapService.getHiveTables("bi_ads");
        assertTrue(biAdsTables.contains("ads_iaa_period_revenue_d"));

        List<ColumnInfo> columns = dataMapService.getHiveColumns("bi_ads", "ads_iaa_period_revenue_d");
        assertFalse(columns.isEmpty());

        List<Map<String, Object>> fieldSearchResults = dataMapService.searchTables("rec_time");
        assertFalse(fieldSearchResults.isEmpty());

        Map<String, Object> detail = dataMapService.getTableDetail("bi_ads", "ads_iaa_period_revenue_d");
        Map<String, Object> tableInfo = (Map<String, Object>) detail.get("tableInfo");
        assertEquals("Hologres（本地元数据模式）", tableInfo.get("engine"));
        assertEquals("IAA同期表", tableInfo.get("comment"));

        Map<String, Object> preview = dataMapService.preview("bi_ads", "ads_iaa_period_revenue_d");
        assertTrue(String.valueOf(preview.get("message")).contains("本地元数据浏览模式"));

        Map<String, Object> profile = dataMapService.profile("bi_ads", "ads_iaa_period_revenue_d");
        assertEquals(columns.size(), profile.get("columnCount"));
        assertTrue(String.valueOf(profile.get("message")).contains("本地元数据浏览模式"));
    }
}
