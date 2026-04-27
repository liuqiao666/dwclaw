<div align="center">

# DataNote

### 面向中小数据团队的轻量化数据研发工作台
### Lightweight Data Engineering Workspace for Small and Mid-Sized Teams

把 **数据接入、SQL 开发、任务调度、元数据治理、数据质量、AI 辅助** 放进一个可快速落地的工作台里。  
Bring **data ingestion, SQL development, scheduling, metadata governance, data quality, and AI assistance** into one practical workspace.

[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-8+-orange.svg)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-2.7-green.svg)](https://spring.io/projects/spring-boot)
[![Stars](https://img.shields.io/github/stars/datanote1018/datanote?style=social)](https://github.com/datanote1018/datanote/stargazers)

<a href="#overview">Overview / 项目简介</a> ·
<a href="#features">Features / 功能概览</a> ·
<a href="#quick-start">Quick Start / 快速开始</a> ·
<a href="#docs">Docs / 文档</a> ·
<a href="#contributing">Contributing / 参与贡献</a>

</div>

---

<a id="overview"></a>

## Overview | 项目简介

很多数据平台的问题不是功能不够，而是 **部署太重、链路太长、系统太散**。  
The challenge with many data platforms is not missing features, but **heavy deployment, fragmented workflows, and high adoption cost**.

DataNote 的目标很直接：**用更低的部署成本，提供一套更完整的数据研发闭环。**  
DataNote aims to deliver **a more complete data engineering workflow with lower deployment and maintenance cost**.

它采用 **Spring Boot 单体后端 + 极简前端页面** 的方式，将常见的数据研发能力收拢到一个系统中。  
It uses a **Spring Boot monolith plus lightweight front-end pages** to keep common data engineering capabilities inside one system.

适合作为：  
It works well as:

- 中小团队的数据平台起步方案 / A practical starting point for small and mid-sized data teams
- 部门级数据工作台 / A department-level data workspace
- 数仓原型、PoC、教学与演示环境 / A good fit for prototypes, PoCs, demos, and teaching

## Why DataNote | 为什么选择 DataNote

- **轻量部署 / Lightweight deployment**：核心能力集中在一个应用内，更容易安装、启动和维护  
  Keep the core workflow in a single application to reduce setup and ops overhead.
- **研发闭环 / End-to-end workflow**：同步、开发、调度、治理、质量检查放在同一工作台  
  Cover the common data workflow in one place instead of multiple disconnected tools.
- **对中小团队友好 / Built for smaller teams**：不必先引入复杂的平台依赖，再开始做数据建设  
  Start delivering value without adopting a heavy platform stack first.
- **AI 可选增强 / AI as optional enhancement**：支持智能辅助，但不依赖 AI 才能完成核心流程  
  AI improves experience, but the platform still works without it.
- **渐进式演进 / Incremental evolution**：先跑通主链路，再逐步扩展权限、血缘、监控与插件能力  
  Start small, then expand into governance, observability, lineage, and extensibility.

<a id="features"></a>

## Features | 功能概览

| Capability / 能力域 | Description / 说明 |
|------|------|
| Data Ingestion & Sync<br/>数据接入与同步 | Manage DataX-based sync jobs with field mapping, target table generation, and batch or incremental sync flows.<br/>基于 DataX 管理同步任务，支持字段映射、目标表生成以及全量、增量同步。 |
| SQL & Script Development<br/>SQL 与脚本开发 | Develop and run HiveSQL online, and manage reusable scripts as engineering assets.<br/>支持在线编写和执行 HiveSQL，并管理脚本资产。 |
| Scheduling & Execution<br/>调度与执行 | Configure Cron schedules, dependencies, execution history, retries, timeouts, and alerts.<br/>支持 Cron 调度、依赖编排、执行记录、重试、超时和告警配置。 |
| Metadata & Data Map<br/>元数据与数据地图 | Provide metadata discovery, table details, thematic organization, comments, favorites, and lineage analysis.<br/>提供元数据中心、表详情、主题管理、评论收藏与血缘分析能力。 |
| Data Quality<br/>数据质量 | Support rule configuration, baselines, validation runs, and historical tracking.<br/>支持规则配置、基线管理、检查执行与历史追踪。 |
| Metric Management<br/>指标管理 | Maintain metric definitions, categories, and related metadata.<br/>支持指标定义、分类与基础维护。 |
| AI Assistance<br/>AI 辅助 | Offer NL2SQL, SQL explanation and optimization, intelligent search, and naming or Cron generation helpers.<br/>支持 NL2SQL、SQL 解释优化、智能搜索以及命名、Cron 辅助生成。 |

## Who Is It For | 适合谁

如果你正在寻找的是一个 **不想先搭复杂中台**、但又希望快速跑通数据研发主链路的项目，DataNote 会更容易上手。  
If you want a project that helps you **avoid building a heavyweight platform first** while still covering the core data workflow, DataNote is a practical fit.

典型场景包括：  
Typical use cases include:

- 中小型数据团队 / Small and mid-sized data teams
- 数仓建设初期 / Early-stage warehouse platform building
- 原型验证与 PoC / Prototyping and PoC validation
- 教学、演示与内部试点 / Teaching, demos, and internal pilots

## Architecture | 架构一览

```mermaid
flowchart LR
    A["Browser / 浏览器"] --> B["DataNote<br/>Spring Boot App / 应用"]
    B --> C["MySQL<br/>Metadata Store / 元数据存储"]
    B --> D["Hive<br/>Warehouse Engine / 数仓执行"]
    B --> E["DataX<br/>Sync Engine / 同步引擎"]
    B --> F["AI Service<br/>Optional / 可选接入"]
```

## Tech Stack | 技术栈

| Layer / 层次 | Stack / 技术选型 |
|----|------|
| Backend / 后端 | Java 8, Spring Boot 2.7, MyBatis-Plus 3.5 |
| Frontend / 前端 | Single-page HTML + Vanilla JavaScript |
| Metadata Store / 元数据存储 | MySQL 8.0 |
| Warehouse Engine / 数仓执行 | Apache Hive |
| Data Sync / 数据同步 | DataX |
| AI Extension / AI 扩展 | External AI API, optional |

<a id="quick-start"></a>

## Quick Start | 快速开始

推荐按照 **基础环境 → 同步组件 → 平台启动** 的顺序完成部署。  
Recommended setup order: **base environment → sync component → platform startup**.

```bash
git clone https://github.com/datanote1018/datanote.git
cd datanote

# 第一步 / Step 1：安装 Hadoop + Hive（如已有环境可跳过 / skip if already prepared）
./setup-hive.sh
./setup-hive.sh test

# 第二步 / Step 2：安装 DataX（如需数据同步能力 / if sync is needed）
./setup-datax.sh start

# 第三步 / Step 3：安装并启动 DataNote / install and start DataNote
./setup-datanote.sh
```

启动后访问 / Open after startup:

```text
http://localhost:8099
```

首次进入建议完成以下配置：  
Recommended initial setup:

1. 配置 MySQL 元数据库连接 / Configure the MySQL metadata database
2. 配置 Hive / HDFS 数据源 / Configure Hive and HDFS connections
3. 补充 DataX 相关配置（如需同步） / Add DataX settings if sync is required
4. 配置 AI 参数（如需智能辅助） / Add AI settings if AI assistance is needed

## Requirements | 环境要求

- `Java 8+`
- `MySQL 8.0`
- `Apache Hive`
- `Docker Desktop`（如使用脚本快速搭建 Hive / DataX 环境 / if you use the setup scripts for Hive or DataX）

## Highlights | 项目亮点

- **更像工作台 / More like a workspace**：把同步、开发、调度、治理尽量收敛到一个入口  
  Consolidate high-frequency data tasks into one entry point.
- **更适合作为轻量起点 / Better as a lightweight starting point**：先追求“能跑、能用、能交付”  
  Prioritize practical delivery before platform complexity.
- **AI 是增强项 / AI is an enhancer, not a prerequisite**：先跑通基础流程，再逐步增强体验  
  Get the core workflow working first, then layer on AI when needed.

## Repository Layout | 目录结构

```text
datanote/
├── src/main/java/com/datanote/
│   ├── controller/    # 接口入口层 / API entry layer
│   ├── service/       # 业务服务层 / service layer
│   ├── mapper/        # 数据访问层 / data access layer
│   ├── model/         # 领域模型 / domain models
│   ├── dto/           # 传输对象 / DTOs
│   ├── config/        # 配置与基础设施 / config and infra
│   └── util/          # 通用工具 / utilities
├── src/main/resources/
│   ├── application.yml
│   ├── application-example.yml
│   └── static/        # 前端页面资源 / frontend pages
├── sql/               # 初始化与增量脚本 / initialization and migration scripts
├── docker/            # Hive 相关 Docker 配置 / Docker resources for Hive
├── setup-hive.sh      # Hive 环境安装脚本 / Hive setup script
├── setup-datax.sh     # DataX 安装脚本 / DataX setup script
├── setup-datanote.sh  # 平台安装与启动脚本 / platform setup script
├── ARCHITECTURE.md    # 架构说明 / architecture notes
├── DEPLOY.md          # 部署说明 / deployment guide
└── pom.xml
```

<a id="docs"></a>

## Docs | 文档导航

- [DEPLOY.md](DEPLOY.md) — 部署文档 / Deployment guide
- [ARCHITECTURE.md](ARCHITECTURE.md) — 架构设计 / Architecture design
- [CONTRIBUTING.md](CONTRIBUTING.md) — 贡献指南 / Contributing guide

## Roadmap | 发展方向

欢迎一起把项目打磨得更完整，后续值得持续建设的方向包括：  
Future directions that would make the project stronger include:

- 更细粒度的权限体系与角色隔离 / Finer-grained permissions and role isolation
- 更完善的调度执行监控与告警 / Better scheduling observability and alerting
- 更丰富的数据血缘与影响分析 / Richer lineage and impact analysis
- 更规范的脚本版本与发布流程 / Stronger script versioning and release flow
- 更强的数据源与执行引擎插件化支持 / More extensible connectors and execution engines

<a id="contributing"></a>

## Contributing | 参与贡献

欢迎提交 Issue 和 Pull Request。  
Issues and pull requests are welcome.

如果你准备参与开发，建议先阅读：  
Before contributing, please review:

- [CONTRIBUTING.md](CONTRIBUTING.md)
- [ARCHITECTURE.md](ARCHITECTURE.md)

## License | 许可证

本项目基于 [Apache License 2.0](LICENSE) 开源。  
This project is released under the [Apache License 2.0](LICENSE).
