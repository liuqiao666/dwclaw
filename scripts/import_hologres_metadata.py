#!/usr/bin/env python3
# -*- coding: utf-8 -*-

"""
从 Hologres 导出表与字段元数据快照到项目目录。

用途：
1. 在当前执行环境无法直连生产 Hologres 时，可在本机外部网络环境执行；
2. 将表清单、字段清单沉淀到仓库，便于后续导入 DataNote 或做二次加工。

依赖：
- Python 3
- pg8000（当前机器已内置可用）

示例：
python3 scripts/import_hologres_metadata.py \
  --host hgprecn-cn-sn34i5xj3001-us-east-1.hologres.aliyuncs.com \
  --port 80 \
  --database sinozo_bi \
  --user YOUR_USER \
  --password YOUR_PASSWORD
"""

from __future__ import annotations

import argparse
import csv
import json
from pathlib import Path
from typing import Iterable, List, Dict, Any

import pg8000


SQL_SCHEMAS = """
SELECT schema_name
FROM information_schema.schemata
WHERE schema_name <> 'information_schema'
  AND schema_name NOT LIKE 'pg_%'
ORDER BY schema_name
"""


SQL_TABLES = """
SELECT
  t.table_schema,
  t.table_name,
  t.table_type,
  COALESCE(pd.description, '') AS table_comment
FROM information_schema.tables t
LEFT JOIN pg_catalog.pg_namespace pn
  ON pn.nspname = t.table_schema
LEFT JOIN pg_catalog.pg_class pc
  ON pc.relname = t.table_name
 AND pc.relnamespace = pn.oid
LEFT JOIN pg_catalog.pg_description pd
  ON pd.objoid = pc.oid
 AND pd.objsubid = 0
WHERE t.table_schema = %s
  AND t.table_type IN ('BASE TABLE', 'VIEW', 'FOREIGN TABLE')
ORDER BY t.table_name
"""


SQL_COLUMNS = """
SELECT
  c.table_schema,
  c.table_name,
  c.ordinal_position,
  c.column_name,
  CASE
    WHEN c.data_type = 'character varying' AND c.character_maximum_length IS NOT NULL THEN 'varchar(' || c.character_maximum_length || ')'
    WHEN c.data_type = 'character' AND c.character_maximum_length IS NOT NULL THEN 'char(' || c.character_maximum_length || ')'
    WHEN c.data_type = 'numeric' AND c.numeric_precision IS NOT NULL AND c.numeric_scale IS NOT NULL THEN 'numeric(' || c.numeric_precision || ',' || c.numeric_scale || ')'
    WHEN c.data_type = 'numeric' AND c.numeric_precision IS NOT NULL THEN 'numeric(' || c.numeric_precision || ')'
    WHEN c.data_type = 'ARRAY' THEN c.udt_name
    ELSE c.data_type
  END AS data_type_display,
  c.is_nullable,
  COALESCE(pd.description, '') AS column_comment
FROM information_schema.columns c
LEFT JOIN pg_catalog.pg_namespace pn
  ON pn.nspname = c.table_schema
LEFT JOIN pg_catalog.pg_class pc
  ON pc.relname = c.table_name
 AND pc.relnamespace = pn.oid
LEFT JOIN pg_catalog.pg_description pd
  ON pd.objoid = pc.oid
 AND pd.objsubid = c.ordinal_position
WHERE c.table_schema = %s
ORDER BY c.table_name, c.ordinal_position
"""


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="导出 Hologres 元数据快照")
    parser.add_argument("--host", required=True, help="Hologres 主机")
    parser.add_argument("--port", type=int, default=80, help="Hologres 端口，默认 80")
    parser.add_argument("--database", required=True, help="数据库名")
    parser.add_argument("--user", required=True, help="用户名")
    parser.add_argument("--password", required=True, help="密码")
    parser.add_argument(
        "--schema",
        action="append",
        dest="schemas",
        help="只导出指定 schema，可重复传入；不传则导出所有业务 schema",
    )
    parser.add_argument(
        "--out-dir",
        default=None,
        help="输出目录，默认 metadata_snapshots/hologres_<database>",
    )
    return parser.parse_args()


def ensure_out_dir(database: str, out_dir: str | None) -> Path:
    path = Path(out_dir) if out_dir else Path("metadata_snapshots") / f"hologres_{database}"
    path.mkdir(parents=True, exist_ok=True)
    return path


def query_all(cur, sql: str, params: Iterable[Any] | None = None) -> List[Dict[str, Any]]:
    cur.execute(sql, tuple(params or ()))
    cols = [desc[0] for desc in cur.description]
    rows = []
    for raw in cur.fetchall():
        rows.append({cols[i]: raw[i] for i in range(len(cols))})
    return rows


def write_json(path: Path, data: Any) -> None:
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")


def write_csv(path: Path, rows: List[Dict[str, Any]]) -> None:
    if not rows:
        path.write_text("", encoding="utf-8")
        return
    with path.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)


def write_summary_md(path: Path, database: str, schemas: List[str], tables: List[Dict[str, Any]], columns: List[Dict[str, Any]]) -> None:
    table_count = len(tables)
    column_count = len(columns)
    lines = [
        f"# Hologres 元数据快照：{database}",
        "",
        f"- Schema 数：{len(schemas)}",
        f"- 表数：{table_count}",
        f"- 字段数：{column_count}",
        "",
        "## Schema 列表",
        "",
    ]
    for schema in schemas:
        schema_table_count = sum(1 for row in tables if row["table_schema"] == schema)
        lines.append(f"- {schema}：{schema_table_count} 张表")
    lines.append("")
    lines.append("## 文件说明")
    lines.append("")
    lines.append("- `tables.json`：表级元数据 JSON")
    lines.append("- `tables.csv`：表级元数据 CSV")
    lines.append("- `columns.json`：字段级元数据 JSON")
    lines.append("- `columns.csv`：字段级元数据 CSV")
    path.write_text("\n".join(lines), encoding="utf-8")


def main() -> int:
    args = parse_args()
    out_dir = ensure_out_dir(args.database, args.out_dir)

    conn = pg8000.connect(
        host=args.host,
        port=args.port,
        database=args.database,
        user=args.user,
        password=args.password,
        timeout=30,
    )
    try:
        cur = conn.cursor()
        schemas = args.schemas or [row["schema_name"] for row in query_all(cur, SQL_SCHEMAS)]

        tables: List[Dict[str, Any]] = []
        columns: List[Dict[str, Any]] = []

        for schema in schemas:
            schema_tables = query_all(cur, SQL_TABLES, [schema])
            tables.extend(schema_tables)

            schema_columns = query_all(cur, SQL_COLUMNS, [schema])
            columns.extend(schema_columns)

        summary = {
            "database": args.database,
            "schema_count": len(schemas),
            "table_count": len(tables),
            "column_count": len(columns),
            "schemas": schemas,
        }

        write_json(out_dir / "summary.json", summary)
        write_json(out_dir / "tables.json", tables)
        write_json(out_dir / "columns.json", columns)
        write_csv(out_dir / "tables.csv", tables)
        write_csv(out_dir / "columns.csv", columns)
        write_summary_md(out_dir / "README.md", args.database, schemas, tables, columns)

        print(json.dumps(summary, ensure_ascii=False))
        return 0
    finally:
        conn.close()


if __name__ == "__main__":
    raise SystemExit(main())
