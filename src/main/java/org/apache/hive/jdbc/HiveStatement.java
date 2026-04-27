package org.apache.hive.jdbc;

import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * 本地轻量启动占位接口。
 * <p>
 * 正式 Hive JDBC 依赖较重，本地启动模式下只保留 DataNote 实际编译所需的方法签名。
 * 运行到真实 Hive 场景时，会因为未配置 Hive 驱动而优雅降级。
 */
public interface HiveStatement extends Statement {

    List<String> getQueryLog(boolean incremental, int fetchSize) throws SQLException;
}
