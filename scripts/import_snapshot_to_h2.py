#!/usr/bin/env python3
# -*- coding: utf-8 -*-

"""
把已导出的 Hologres 元数据快照正式导入 DataNote 本地 H2 元数据库。

导入内容：
1. 自动初始化/补齐本地 schema；
2. 自动补 dn_column_meta 的扩展列；
3. 写入一个“元数据快照型”数据源；
4. 导入 dn_table_meta / dn_column_meta；
5. 输出最终校验结果。

说明：
- 当前脚本默认不在本地 H2 中保存生产密码；
- 目标是让 DataNote 在“本地元数据模式”下可搜索、可浏览；
- 可以重复执行，脚本会先清理同名快照数据源对应的旧导入数据。
"""

from __future__ import annotations

import argparse
import json
import subprocess
import tempfile
from pathlib import Path


DEFAULT_H2_URL = (
    "jdbc:h2:file:/tmp/datanote-h2-sandbox/datanote;"
    "MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;DB_CLOSE_DELAY=-1"
)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="导入 Hologres 元数据快照到 DataNote 本地 H2")
    parser.add_argument(
        "--snapshot-dir",
        default="metadata_snapshots/hologres_sinozo_bi_core",
        help="元数据快照目录，默认 metadata_snapshots/hologres_sinozo_bi_core",
    )
    parser.add_argument(
        "--h2-url",
        default=DEFAULT_H2_URL,
        help="H2 JDBC 连接串",
    )
    parser.add_argument(
        "--java",
        default=".local/tools/jdk-17/Contents/Home/bin/java",
        help="Java 可执行文件路径",
    )
    parser.add_argument(
        "--h2-jar",
        default=".local/extra-libs/h2-2.1.214.jar",
        help="H2 JDBC Jar 路径",
    )
    parser.add_argument(
        "--datasource-name",
        default="Hologres_生产环境_元数据快照",
        help="导入到 dn_datasource 的名称",
    )
    parser.add_argument("--datasource-type", default="Hologres", help="数据源类型")
    parser.add_argument(
        "--host",
        default="hgprecn-cn-sn34i5xj3001-us-east-1.hologres.aliyuncs.com",
        help="源 Hologres 主机，仅用于记录来源",
    )
    parser.add_argument("--port", default=80, type=int, help="源 Hologres 端口，仅用于记录来源")
    parser.add_argument("--database", default="sinozo_bi", help="源数据库名，仅用于记录来源")
    parser.add_argument(
        "--source-username",
        default="",
        help="可选：记录来源用户名；默认不保存",
    )
    return parser.parse_args()


def require_file(path: Path, label: str) -> Path:
    if not path.exists():
        raise FileNotFoundError(f"{label}不存在：{path}")
    return path


def sql_quote(value: str) -> str:
    return value.replace("'", "''")


def run_java_tool(java_bin: Path, h2_jar: Path, tool_class: str, *extra_args: str) -> subprocess.CompletedProcess:
    cmd = [str(java_bin), "-cp", str(h2_jar), tool_class, *extra_args]
    return subprocess.run(cmd, check=True, capture_output=True, text=True)


def write_sql_file(
    snapshot_dir: Path,
    datasource_name: str,
    datasource_type: str,
    host: str,
    port: int,
    database: str,
    source_username: str,
) -> Path:
    tables_csv = require_file(snapshot_dir / "tables.csv", "tables.csv")
    columns_csv = require_file(snapshot_dir / "columns.csv", "columns.csv")

    ds_name = sql_quote(datasource_name)
    ds_type = sql_quote(datasource_type)
    ds_host = sql_quote(host)
    ds_db = sql_quote(database)
    ds_user = sql_quote(source_username)
    tables_csv_sql = sql_quote(str(tables_csv))
    columns_csv_sql = sql_quote(str(columns_csv))

    sql = f"""
-- 1) 兼容已有本地库结构：补字段
ALTER TABLE dn_column_meta ADD COLUMN IF NOT EXISTS ordinal_position INT;
ALTER TABLE dn_column_meta ADD COLUMN IF NOT EXISTS data_type VARCHAR(200);
ALTER TABLE dn_column_meta ADD COLUMN IF NOT EXISTS is_nullable VARCHAR(16);
ALTER TABLE dn_column_meta ADD COLUMN IF NOT EXISTS column_comment VARCHAR(1000);

-- 2) 清理同来源旧数据
DELETE FROM dn_column_meta
WHERE table_meta_id IN (
    SELECT id FROM dn_table_meta
    WHERE datasource_id IN (
        SELECT id FROM dn_datasource
        WHERE name = '{ds_name}'
          AND type = '{ds_type}'
          AND host = '{ds_host}'
          AND port = {port}
          AND database_name = '{ds_db}'
    )
);

DELETE FROM dn_table_meta
WHERE datasource_id IN (
    SELECT id FROM dn_datasource
    WHERE name = '{ds_name}'
      AND type = '{ds_type}'
      AND host = '{ds_host}'
      AND port = {port}
      AND database_name = '{ds_db}'
);

DELETE FROM dn_datasource
WHERE name = '{ds_name}'
  AND type = '{ds_type}'
  AND host = '{ds_host}'
  AND port = {port}
  AND database_name = '{ds_db}';

-- 3) 重建快照型数据源（默认不落生产密码）
INSERT INTO dn_datasource (
    name, type, host, port, database_name, username, password, extra_params, status, created_by, created_at, updated_at
) VALUES (
    '{ds_name}',
    '{ds_type}',
    '{ds_host}',
    {port},
    '{ds_db}',
    '{ds_user}',
    '',
    'mode=metadata_snapshot',
    1,
    'importer',
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
);

-- 4) 从 CSV 建 staging 表
DROP TABLE IF EXISTS tmp_hg_tables;
DROP TABLE IF EXISTS tmp_hg_columns;

CREATE TABLE tmp_hg_tables AS
SELECT * FROM CSVREAD('{tables_csv_sql}', NULL, 'charset=UTF-8');

CREATE TABLE tmp_hg_columns AS
SELECT * FROM CSVREAD('{columns_csv_sql}', NULL, 'charset=UTF-8');

-- 5) 导入表元数据
INSERT INTO dn_table_meta (
    datasource_id, database_name, table_name, table_comment, owner, tags, importance, view_count, row_count, created_at, updated_at
)
SELECT
    (SELECT id FROM dn_datasource
      WHERE name = '{ds_name}'
        AND type = '{ds_type}'
        AND host = '{ds_host}'
        AND port = {port}
        AND database_name = '{ds_db}'
      ORDER BY id DESC LIMIT 1),
    TABLE_SCHEMA,
    TABLE_NAME,
    NULLIF(TABLE_COMMENT, ''),
    '',
    '',
    'normal',
    0,
    NULL,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
FROM tmp_hg_tables
ORDER BY TABLE_SCHEMA, TABLE_NAME;

-- 6) 补齐“仅存在字段快照，但不在 tables.csv 中”的对象
INSERT INTO dn_table_meta (
    datasource_id, database_name, table_name, table_comment, owner, tags, importance, view_count, row_count, created_at, updated_at
)
SELECT
    ds.id,
    c.TABLE_SCHEMA,
    c.TABLE_NAME,
    '【自动补齐】该对象仅出现在字段快照中，未出现在表清单导出结果中。',
    '',
    'snapshot_only_columns',
    'normal',
    0,
    NULL,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
FROM (
    SELECT DISTINCT TABLE_SCHEMA, TABLE_NAME
    FROM tmp_hg_columns
) c
JOIN dn_datasource ds
  ON ds.name = '{ds_name}'
 AND ds.type = '{ds_type}'
 AND ds.host = '{ds_host}'
 AND ds.port = {port}
 AND ds.database_name = '{ds_db}'
LEFT JOIN dn_table_meta tm
  ON tm.datasource_id = ds.id
 AND tm.database_name = c.TABLE_SCHEMA
 AND tm.table_name = c.TABLE_NAME
WHERE tm.id IS NULL
ORDER BY c.TABLE_SCHEMA, c.TABLE_NAME;

-- 7) 导入字段元数据
INSERT INTO dn_column_meta (
    table_meta_id, ordinal_position, column_name, data_type, is_nullable, column_comment,
    business_name, business_desc, tags, created_at, updated_at
)
SELECT
    tm.id,
    CAST(c.ORDINAL_POSITION AS INT),
    c.COLUMN_NAME,
    NULLIF(c.DATA_TYPE_DISPLAY, ''),
    COALESCE(NULLIF(c.IS_NULLABLE, ''), 'YES'),
    NULLIF(c.COLUMN_COMMENT, ''),
    '',
    '',
    '',
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
FROM tmp_hg_columns c
JOIN dn_table_meta tm
  ON tm.datasource_id = (
      SELECT id FROM dn_datasource
      WHERE name = '{ds_name}'
        AND type = '{ds_type}'
        AND host = '{ds_host}'
        AND port = {port}
        AND database_name = '{ds_db}'
      ORDER BY id DESC LIMIT 1
  )
 AND tm.database_name = c.TABLE_SCHEMA
 AND tm.table_name = c.TABLE_NAME
ORDER BY c.TABLE_SCHEMA, c.TABLE_NAME, CAST(c.ORDINAL_POSITION AS INT);

DROP TABLE IF EXISTS tmp_hg_tables;
DROP TABLE IF EXISTS tmp_hg_columns;
""".strip()

    temp = tempfile.NamedTemporaryFile("w", encoding="utf-8", suffix=".sql", delete=False)
    temp.write(sql)
    temp.write("\n")
    temp.flush()
    temp.close()
    return Path(temp.name)


def build_verify_sql(datasource_name: str, datasource_type: str, host: str, port: int, database: str) -> str:
    ds_name = sql_quote(datasource_name)
    ds_type = sql_quote(datasource_type)
    ds_host = sql_quote(host)
    ds_db = sql_quote(database)
    return f"""
SELECT id, name, type, host, port, database_name, extra_params
FROM dn_datasource
WHERE name = '{ds_name}'
  AND type = '{ds_type}'
  AND host = '{ds_host}'
  AND port = {port}
  AND database_name = '{ds_db}'
ORDER BY id DESC
LIMIT 1;

SELECT COUNT(*) AS imported_table_count
FROM dn_table_meta
WHERE datasource_id = (
    SELECT id FROM dn_datasource
    WHERE name = '{ds_name}'
      AND type = '{ds_type}'
      AND host = '{ds_host}'
      AND port = {port}
      AND database_name = '{ds_db}'
    ORDER BY id DESC LIMIT 1
);

SELECT COUNT(*) AS supplemented_table_count
FROM dn_table_meta
WHERE datasource_id = (
    SELECT id FROM dn_datasource
    WHERE name = '{ds_name}'
      AND type = '{ds_type}'
      AND host = '{ds_host}'
      AND port = {port}
      AND database_name = '{ds_db}'
    ORDER BY id DESC LIMIT 1
)
AND tags = 'snapshot_only_columns';

SELECT COUNT(*) AS imported_column_count
FROM dn_column_meta
WHERE table_meta_id IN (
    SELECT id FROM dn_table_meta
    WHERE datasource_id = (
        SELECT id FROM dn_datasource
        WHERE name = '{ds_name}'
          AND type = '{ds_type}'
          AND host = '{ds_host}'
          AND port = {port}
          AND database_name = '{ds_db}'
        ORDER BY id DESC LIMIT 1
    )
);

SELECT COUNT(DISTINCT database_name) AS imported_schema_count
FROM dn_table_meta
WHERE datasource_id = (
    SELECT id FROM dn_datasource
    WHERE name = '{ds_name}'
      AND type = '{ds_type}'
      AND host = '{ds_host}'
      AND port = {port}
      AND database_name = '{ds_db}'
    ORDER BY id DESC LIMIT 1
);
""".strip()


def main() -> int:
    args = parse_args()

    repo_root = Path(__file__).resolve().parents[1]
    snapshot_dir = require_file((repo_root / args.snapshot_dir).resolve(), "snapshot 目录")
    summary_path = require_file(snapshot_dir / "summary.json", "summary.json")
    schema_sql = require_file(repo_root / "src/main/resources/schema-local.sql", "schema-local.sql")
    java_bin = require_file((repo_root / args.java).resolve(), "java")
    h2_jar = require_file((repo_root / args.h2_jar).resolve(), "h2 jar")

    summary = json.loads(summary_path.read_text(encoding="utf-8"))

    # 先确保本地 schema 存在
    run_java_tool(
        java_bin,
        h2_jar,
        "org.h2.tools.RunScript",
        "-url",
        args.h2_url,
        "-user",
        "sa",
        "-password",
        "",
        "-script",
        str(schema_sql),
    )

    import_sql_file = write_sql_file(
        snapshot_dir=snapshot_dir,
        datasource_name=args.datasource_name,
        datasource_type=args.datasource_type,
        host=args.host,
        port=args.port,
        database=args.database,
        source_username=args.source_username,
    )

    try:
        run_java_tool(
            java_bin,
            h2_jar,
            "org.h2.tools.RunScript",
            "-url",
            args.h2_url,
            "-user",
            "sa",
            "-password",
            "",
            "-script",
            str(import_sql_file),
        )

        verify = run_java_tool(
            java_bin,
            h2_jar,
            "org.h2.tools.Shell",
            "-url",
            args.h2_url,
            "-user",
            "sa",
            "-password",
            "",
            "-sql",
            build_verify_sql(
                datasource_name=args.datasource_name,
                datasource_type=args.datasource_type,
                host=args.host,
                port=args.port,
                database=args.database,
            ),
        )
    finally:
        import_sql_file.unlink(missing_ok=True)

    result = {
        "snapshot_dir": str(snapshot_dir),
        "expected_schema_count": summary.get("schema_count"),
        "expected_table_count": summary.get("table_count"),
        "expected_column_count": summary.get("column_count"),
        "verify_output": verify.stdout.strip(),
    }
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
