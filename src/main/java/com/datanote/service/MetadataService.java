package com.datanote.service;

import com.datanote.model.ColumnInfo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 元数据查询服务 — 支持默认数据源和自定义外部连接
 */
@Service
@RequiredArgsConstructor
public class MetadataService {

    private final DataSource dataSource;

    private static final String SQL_DATABASES =
            "SELECT SCHEMA_NAME FROM information_schema.SCHEMATA "
            + "WHERE SCHEMA_NAME NOT IN ('information_schema','performance_schema','mysql','sys') "
            + "ORDER BY SCHEMA_NAME";

    private static final String SQL_TABLES =
            "SELECT TABLE_NAME FROM information_schema.TABLES "
            + "WHERE TABLE_SCHEMA = ? AND TABLE_TYPE = 'BASE TABLE' "
            + "ORDER BY TABLE_NAME";

    private static final String SQL_COLUMNS =
            "SELECT COLUMN_NAME, COLUMN_TYPE, COLUMN_COMMENT, COLUMN_KEY, IS_NULLABLE, EXTRA "
            + "FROM information_schema.COLUMNS "
            + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? "
            + "ORDER BY ORDINAL_POSITION";

    private static final String SQL_PG_SCHEMAS =
            "SELECT schema_name FROM information_schema.schemata "
            + "WHERE schema_name <> 'information_schema' "
            + "AND schema_name NOT LIKE 'pg_%' "
            + "ORDER BY schema_name";

    private static final String SQL_PG_TABLES =
            "SELECT table_name FROM information_schema.tables "
            + "WHERE table_schema = ? "
            + "AND table_type IN ('BASE TABLE', 'VIEW', 'FOREIGN TABLE') "
            + "ORDER BY table_name";

    private static final String SQL_PG_COLUMNS =
            "SELECT c.column_name, "
            + "CASE "
            + "  WHEN c.data_type = 'character varying' AND c.character_maximum_length IS NOT NULL THEN 'varchar(' || c.character_maximum_length || ')' "
            + "  WHEN c.data_type = 'character' AND c.character_maximum_length IS NOT NULL THEN 'char(' || c.character_maximum_length || ')' "
            + "  WHEN c.data_type = 'numeric' AND c.numeric_precision IS NOT NULL AND c.numeric_scale IS NOT NULL THEN 'numeric(' || c.numeric_precision || ',' || c.numeric_scale || ')' "
            + "  WHEN c.data_type = 'numeric' AND c.numeric_precision IS NOT NULL THEN 'numeric(' || c.numeric_precision || ')' "
            + "  WHEN c.data_type = 'ARRAY' THEN c.udt_name "
            + "  ELSE c.data_type "
            + "END AS column_type, "
            + "COALESCE(pg_catalog.col_description((quote_ident(c.table_schema) || '.' || quote_ident(c.table_name))::regclass::oid, c.ordinal_position), '') AS column_comment, "
            + "CASE WHEN EXISTS ( "
            + "  SELECT 1 "
            + "  FROM information_schema.table_constraints tc "
            + "  JOIN information_schema.key_column_usage kcu "
            + "    ON tc.constraint_name = kcu.constraint_name "
            + "   AND tc.table_schema = kcu.table_schema "
            + "   AND tc.table_name = kcu.table_name "
            + "  WHERE tc.constraint_type = 'PRIMARY KEY' "
            + "    AND kcu.table_schema = c.table_schema "
            + "    AND kcu.table_name = c.table_name "
            + "    AND kcu.column_name = c.column_name "
            + ") THEN 'PRI' ELSE '' END AS column_key, "
            + "c.is_nullable, "
            + "'' AS extra "
            + "FROM information_schema.columns c "
            + "WHERE c.table_schema = ? AND c.table_name = ? "
            + "ORDER BY c.ordinal_position";

    /**
     * 获取默认数据源的所有数据库（排除系统库）
     */
    public List<String> getDatabases() throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            return queryDatabases(conn, detectDbType(conn));
        }
    }

    /**
     * 获取外部连接的所有数据库
     */
    public List<String> getDatabasesByConnection(String host, int port, String username, String password) throws SQLException {
        return getDatabasesByConnection("mysql", host, port, null, username, password);
    }

    /**
     * 获取外部连接的所有数据库/Schema
     */
    public List<String> getDatabasesByConnection(String type, String host, int port, String databaseName,
                                                 String username, String password) throws SQLException {
        try (Connection conn = getExternalConnection(type, host, port, databaseName, username, password)) {
            return queryDatabases(conn, normalizeDbType(type));
        }
    }

    /**
     * 获取默认数据源指定库的所有表
     */
    public List<String> getTables(String db) throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            return queryTables(conn, db, detectDbType(conn));
        }
    }

    /**
     * 获取外部连接指定库的所有表
     */
    public List<String> getTablesByConnection(String host, int port, String username, String password, String db) throws SQLException {
        return getTablesByConnection("mysql", host, port, null, username, password, db);
    }

    /**
     * 获取外部连接指定库/Schema 的所有表
     */
    public List<String> getTablesByConnection(String type, String host, int port, String databaseName,
                                              String username, String password, String db) throws SQLException {
        try (Connection conn = getExternalConnection(type, host, port, databaseName, username, password)) {
            return queryTables(conn, db, normalizeDbType(type));
        }
    }

    /**
     * 获取默认数据源指定表的所有字段信息
     */
    public List<ColumnInfo> getColumns(String db, String table) throws SQLException {
        try (Connection conn = dataSource.getConnection()) {
            return queryColumns(conn, db, table, detectDbType(conn));
        }
    }

    /**
     * 获取外部连接指定表的所有字段信息
     */
    public List<ColumnInfo> getColumnsByConnection(String host, int port, String username, String password, String db, String table) throws SQLException {
        return getColumnsByConnection("mysql", host, port, null, username, password, db, table);
    }

    /**
     * 获取外部连接指定表的所有字段信息
     */
    public List<ColumnInfo> getColumnsByConnection(String type, String host, int port, String databaseName,
                                                   String username, String password, String db, String table) throws SQLException {
        try (Connection conn = getExternalConnection(type, host, port, databaseName, username, password)) {
            return queryColumns(conn, db, table, normalizeDbType(type));
        }
    }

    /**
     * 打开一个外部连接，供需要执行真实查询的业务复用
     */
    public Connection openConnectionByConnection(String type, String host, int port, String databaseName,
                                                 String username, String password) throws SQLException {
        return getExternalConnection(type, host, port, databaseName, username, password);
    }

    /**
     * 暴露统一类型归一化能力，供其它服务复用
     */
    public String normalizeDatasourceType(String type) {
        return normalizeDbType(type);
    }

    // ========== 核心查询逻辑（消除重复） ==========

    private List<String> queryDatabases(Connection conn, String type) throws SQLException {
        List<String> list = new ArrayList<>();
        String sql = isPostgresLike(type) ? SQL_PG_SCHEMAS : SQL_DATABASES;
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                list.add(rs.getString(1));
            }
        }
        return list;
    }

    private List<String> queryTables(Connection conn, String db, String type) throws SQLException {
        List<String> list = new ArrayList<>();
        String sql = isPostgresLike(type) ? SQL_PG_TABLES : SQL_TABLES;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, db);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(rs.getString(1));
                }
            }
        }
        return list;
    }

    private List<ColumnInfo> queryColumns(Connection conn, String db, String table, String type) throws SQLException {
        List<ColumnInfo> list = new ArrayList<>();
        String sql = isPostgresLike(type) ? SQL_PG_COLUMNS : SQL_COLUMNS;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, db);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ColumnInfo col = new ColumnInfo();
                    col.setName(rs.getString("COLUMN_NAME"));
                    col.setType(rs.getString("COLUMN_TYPE"));
                    col.setComment(rs.getString("COLUMN_COMMENT"));
                    col.setKey(rs.getString("COLUMN_KEY"));
                    col.setNullable(rs.getString("IS_NULLABLE"));
                    col.setExtra(rs.getString("EXTRA"));
                    col.setHiveType(col.getType());
                    list.add(col);
                }
            }
        }
        return list;
    }

    private Connection getExternalConnection(String type, String host, int port, String databaseName,
                                             String username, String password) throws SQLException {
        if (isPostgresLike(type)) {
            String dbName = (databaseName == null || databaseName.trim().isEmpty()) ? "postgres" : databaseName.trim();
            String url = "jdbc:postgresql://" + host + ":" + port + "/" + dbName
                    + "?ApplicationName=DataNote&loginTimeout=5&socketTimeout=60&sslmode=disable";
            return DriverManager.getConnection(url, username, password);
        }

        String url = "jdbc:mysql://" + host + ":" + port
                + "/?useUnicode=true&characterEncoding=UTF-8&useSSL=false&allowPublicKeyRetrieval=true";
        return DriverManager.getConnection(url, username, password);
    }

    private String detectDbType(Connection conn) {
        try {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null) {
                return "mysql";
            }
            String normalized = product.toLowerCase(Locale.ROOT);
            if (normalized.contains("postgres")) {
                return "postgresql";
            }
            return "mysql";
        } catch (SQLException e) {
            return "mysql";
        }
    }

    private String normalizeDbType(String type) {
        if (type == null || type.trim().isEmpty()) {
            return "mysql";
        }
        String normalized = type.trim().toLowerCase(Locale.ROOT);
        if (normalized.contains("hologres") || normalized.contains("postgres")) {
            return "postgresql";
        }
        return "mysql";
    }

    private boolean isPostgresLike(String type) {
        return "postgresql".equals(normalizeDbType(type));
    }
}
