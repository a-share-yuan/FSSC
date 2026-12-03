# FSSC · 集团财务共享服务平台

> 集团财务共享服务平台（FSSC）：费用报销·应付三单匹配·应收核销·资金与银企·影像与发票·总账与月结·共享作业运营——把共享中心当生产线管，而不是一堆待办列表；从费用申请到税务，从合同签订到资金付款，从供应商对账到客户开票等每一个业务域都是完整闭环
>
> 名称说明：这里的 **FSSC** 是"财务共享服务中心"这一行业通用缩写的字面含义，指本软件所服务的业务形态本身；本项目与任何同名或近名的商业软件、认证体系没有隶属或关联关系，也不包含其代码、界面素材或文档。

![license](https://img.shields.io/badge/license-AGPL--3.0-blue)

![java](https://img.shields.io/badge/JDK-26-orange)

![spring-boot](https://img.shields.io/badge/Spring%20Boot-4.1.0-green)

![vue](https://img.shields.io/badge/Vue-3.5-brightgreen)

![flowable](https://img.shields.io/badge/Flowable-8.0.0-yellow)

<details>

<summary>English 本仓库不做整篇中英对照，理由见下）</summary>

**What this is.** A multi-tenant SaaS **financial shared service center** backend: expense claims → compliance pre-check → budget control → multi-level approval (Flowable BPMN) → shared-service work queues and scheduling → invoice verification → payment → journal vouchers → image archiving, with full cross-document drill-through and row-level data scope.

**Stack.** JDK 26 + Spring Boot 4.1 + Flowable 8 + MyBatis-Plus (245 mappers, **no Mapper XML**) on MySQL 8; Vue 3.5 + Vite 6 + Element Plus + bpmn-js 16.5 for the front end and the process designer.

**Read this first.** `docs/代码阅读指南.md` (how to orient in a large codebase), then `docs/模块地图.md`, `docs/数据模型.md`, `docs/权限与多租户.md`, `docs/流程引擎技术说明.md` §9 ("I need to change something — where do I touch?"). Every `path:line` citation in the docs is checked by `_tools/cite_check.mjs` in CI.

**Honest caveats.**

- **Internationalisation is wired up and the UI text is extracted.** `fssc/fssc-web/package.json` depends on `vue-i18n`, `fssc/fssc-web/src/i18n/index.js` builds the instance, `main.js` registers it plus a global `LocaleSwitch`, and `src/i18n/locales/{zh-CN,en-US}.js` carry 4,948 keys each. Measured on this snapshot: 175 of 268 `.vue`/`.js` files under `src/` call `$t()`/`t()`/`useI18n()` (7,715 call sites) — every user-visible string in templates (labels, placeholders, table columns, button captions, dialog titles) and in the script layer (toasts, confirmations, table-column definitions) is routed through the locale files. The remaining Chinese literals are source comments, log text, data dictionaries (`enums.js`, `billStatus.js`, `permMappings.js`) and the bpmn-js canvas patch — none of which are interface copy. `scripts/i18n_check.py` gates this in CI: key-set alignment, dangling references, dynamic-key splicing, message compilation and a hard-coded-Chinese baseline that may only go down, never up.
- **Source-only release.** The front-end package keeps `"private": true`; there is no npm package and no hosted demo. You build and run it yourself — from source (`mvn spring-boot:run` on `fssc/fssc-server/fssc-start`, `npm run dev` on `fssc/fssc-web`) or as a jar (`mvn package` then `java -jar`). See "Three steps to run it" above.
- **Database bootstrap = one full database dump.** `db/Dump<导出日期>/` (395 files: 394 one-table-per-file dumps plus a routines file, ≈6.7 MB) is the supported way to create the databases; import it as `db/README.md` describes. Only one slice of incremental SQL is published: `db/upgrade/` carries the paired apply/rollback scripts for **v1.0.0 → v1.2.2** (structure, parameters, menus, seeds) — older per-version scripts stay unpublished, and there is no Flyway/Liquibase. The dump is a **clean** drill database: master data, menus, permissions and process definitions are populated, but it holds **no** business documents (`exp_bill` / `op_voucher` / `wf_instance` are empty), and the 2.2 MB in `act_ge_bytearray` is 190 BPMN definitions plus 183 diagrams, not uploaded attachments.
- The declared JDK is pinned to **26**, a non-LTS release whose end of availability has already passed; the maintainers have adjudicated a move to the current LTS line but have not run that build yet — that migration is not yet verified by a build.
- This code has been hardened through long manual business drills; treat documented behaviour as *documented*, not *guaranteed*. Each doc states which claims were measured and which were only read off the code.

</details>

---

## 本次更新（v1.2.3）

本版以程序能力为主：接入与扩展通道、业务审批收口、资金台账和一批业务修正。

- **统一身份接入**：新增 `/api/auth/sso/**`，OIDC 协议实现可插拔，配置从 `sys_config` 读取；state 防 CSRF、身份字段映射本地账号，外部身份不自动建号。
- **审批扩展点**：新增待办行后处理与审批前／后钩子，实现为 Spring Bean 即生效；前置钩子可阻断审批，后置钩子只记日志，无实现时行为不变。
- **通知异步化**：站内信仍同步必达，外部消息渠道写 `sys_notify_outbox` 由定时任务投递；`notify.async.enabled=false` 可回退为同步发送。
- **跨组织费用分摊**：`/api/tenant/expense/cost-share` 按比例或金额合计校验，申请→审批→生成目标组织报销草稿，撤回／驳回／重提状态完整。
- **发票变更与交接**：补录票金额更正收口为 `INV_CHANGE` 审批，未审批不改值；纸质票交接须接收方本人确认才更新保管台账；新增实物台账与异常发票扫描告警。
- **内部往来与预提核销**：内部往来申请走发起→内部审批→对方确认→期末抵消，仅已确认对进入抵消；预提／待摊可下推报销草稿并登记核销台账。
- **开放通道**：新增档案桥接 `/api/archive-bridge/**`（HMAC 验签，租户头参与签名，裸对象契约）、组织人员入站同步 `/api/open/ext-sync/push`（幂等写入）、商超版结算金额绑定与确认后回传 `/api/open/linku-market/**`。
- **银企异步查询**：`fssc.bank.async.enabled` 默认关闭，开启后登记异步请求并轮询，同步付款主链不变。
- **资金与台账**：新增资金计划项目／映射主数据、付款批次草稿态拆分（子批各自审批出证）、凭证台账借贷合计与关键字检索、对公预付待冲销汇总／明细导出。
- **业务修正**：借款在贷余额统一读口径并接上额度强控；月结红字冲销与零金额过账不再卡死；新增／编辑单据由服务端写公司归属；供应商核准同步往来单位档案，开票严格按客户档案解析购买方；表单配置发布追加版本快照。

> 数据库提醒：建库入口是 `db/Dump20261202/`（395 个文件 / 394 张表 / 约 6.7 MB），本期新增表、菜单与参数已随快照落库，导入后直接换 1.2.3 的 jar。`fssc/fssc-server/sql/` 的 `V1.6.110`～`V1.6.139` 等成对脚本只用于不能重导库的存量环境；`db/upgrade/` 仍是 v1.0.0 → v1.2.2 的历史增量。

逐条变更见 [`CHANGELOG.md`](CHANGELOG.md) 的 1.2.3 条目。

## 30 秒看懂：这是什么

假设你是一家有 20 家分子公司、每天 3,000 张报销单的企业集团。员工在手机上提单，单据要经过**预算控制 → 合规预检 → 多级审批 → 共享中心作业排班 → 发票查验 → 出纳付款 → 自动生成凭证 → 影像归档**，还要保证 A 公司的人看不见 B 公司的单据。

FSSC 就是为这条完整链路准备的系统：

```mermaid
flowchart LR
  U[员工 / 领导<br/>提单·审批] --> W[前端 Vue3<br/>:8080]
  O[共享作业员<br/>审核·派工] --> W
  W -->|/api 反代| S[后端 Spring Boot<br/>:8089 · 36 个业务域]
  S --> DB[(MySQL 主库 fssc<br/>258+ 表)]
  S --> IDB[(影像分库 fssc_image)]
  S --> F[Flowable 8<br/>BPMN 流程引擎]
  S -.可选.-> G[发票/OCR 网关 :8096]
  S -.可选.-> R[(Redis<br/>多实例分布式状态)]
  S -.可选.-> B[银企直联网关]
```

**为什么值得看**：市面上开源 OA 很多、ERP 不少，但把「财务共享中心全业务共享 + 财务共享中心的作业运营 +业/财/税/金全流程打通+ 单据全链路联查 + 可配置审批引擎 + 多租户 SaaS 底座」一起做成的开源实现没有。这个仓库可以直接读到这套业务的表设计、状态机和引擎接入方式。

## 能力地图（真实数字，来自源码扫描）

|            |                    数量 | 说明                                          |
| ---------- | --------------------: | ------------------------------------------- |
| 后端 Java 文件 |                 1,123 | `fssc/fssc-server/fssc-start/src/main/java` |
| 后端代码行      |               163,759 | 不含测试与前端                                     |
| REST 控制器   |                   173 | `@RestController`                           |
| HTTP 端点    |                 1,365 | `@*Mapping` 计数                              |
| 业务域包       |                    36 | `com.fssc.<domain>`                         |
| 实体映射表      |                   259 | `@TableName` 计数；库内实际表数更多                    |
| 前端页面组件     |                   141 | `fssc/fssc-web/src/views/**/*.vue`          |
| 流程模型（BPMN） | 见 `bpmn-repo/publish` | 审批流模板库                                      |

> 数字由 `_tools/emit_facts.mjs` 从源码抽取，落在 `docs/_facts/facts.json`（本表与其同源，改代码后重跑该脚本即可刷新）。

按域看规模（代码行排序，前 12）：

`workflow` 33.9k · `sharing` 16.4k · `masterdata` 9.3k · `expense` 8.8k · `compliance` 8.6k · `system` 8.1k · `arflow` 6.3k · `framework` 6.1k · `glex` 6.1k · `ai` 5.5k · `image` 4.1k · `document` 3.7k

另见：逐域职责、API 前缀与对应表 → **[`docs/模块地图.md`](docs/模块地图.md)**

### 功能域一览

| 分类 | 域                                                                                         | 一句话                                              |
| -- | ----------------------------------------------------------------------------------------- | ------------------------------------------------ |
| 底座 | `framework` `platform` `auth` `system`                                                    | 多租户隔离、JWT 鉴权、平台开租户、用户/角色/菜单/参数/编号规则              |
| 主线 | `expense` `document` `invoice` `image` `compliance` `budget`                              | 报销提单 → 合规预检 → 预算占用 → 发票查验 → 影像调阅                 |
| 审批 | `workflow` `collab`                                                                       | Flowable BPMN + 自研 `wf_*` 台账：会签/票签/加签/转办/委托/超时升级 |
| 财务 | `glex` `gl` `arflow` `apflow` `receivable` `treasury` `payplan` `bank` `purchase` `asset` | 凭证自动生成、应收应付、资金计划、批量付款、银企直联、采购、资产折旧与存货            |
| 运营 | `sharing` `report` `audit` `tracing` `match`                                              | 共享作业池/派工/SLA/绩效、报表看板、操作留痕、单据全链路联查、三单匹配           |
| 扩展 | `ai` `contract` `customer` `returns`                                                      | AI 动作网关、合同、客户、退单                                 |

## 快速开始

本仓是**完整源码**（后端 Java + 前端 Vue3 + 流程模型 BPMN + 建库 dump），两种启动方式都支持：

| 方式                     | 适用                | 后端启动命令                        |
| ---------------------- | ----------------- | ----------------------------- |
| **A. 源码调试**（推荐开发用）     | 改代码即时生效、断点调试、热改前端 | `mvn spring-boot:run`（不起 jar） |
| **B. 打 jar 运行**（推荐部署用） | 交付一份可执行产物、部署到服务器  | `mvn package` 后 `java -jar`   |

> 后端源码在 `fssc/fssc-server/`（Maven 父工程 `fssc-server` + 模块 `fssc-common` / `fssc-start`），  
> 可执行主类是 `com.fssc.FsscApplication`。前端源码在 `fssc/fssc-web/`。

### 前置（版本必须对齐）

| 依赖    | 版本                                          | 校验命令              |
| ----- | ------------------------------------------- | ----------------- |
| JDK   | **26.0.1**（`maven.compiler.release=26`）     | `java -version`   |
| Maven | 3.9.x                                       | `mvn -v`          |
| MySQL | 8.x，字符集 `utf8mb4`，排序规则 `utf8mb4_general_ci` | `mysql --version` |
| Node  | **24.x**（Vite 6）                            | `node -v`         |
| Redis | 可选，单机部署不需要                                  | —                 |

> 后端依赖 MySQL 8 的窗口函数与 `utf8mb4`，且 MyBatis-Plus 走 JSqlParser 做租户条件注入。用 MariaDB 或 5.7 未经验证。

### 三步跑起来

```bash
# ── ① 建库：导入整库 dump（结构 + 演示数据，建库入口只有这一条）
bash db/import.sh          # 脚本自动选最新的 db/Dump<日期>/ 并逐文件导入（Windows 用 db\import.bat）
# 等价手工命令：
for f in db/Dump*/fssc_*.sql; do mysql --default-character-set=utf8mb4 -uroot -p < "$f"; done
# 每个文件自带 CREATE DATABASE + USE，主库 fssc 与影像库 fssc_image 一起建好；
# 都是 DROP TABLE IF EXISTS + CREATE + INSERT，可重复执行，文件顺序不影响成败（各自关掉外键检查）
# Flowable 的 ACT_* / FLW_* 表已在 dump 内，首启时 database-schema-update=true 会补齐缺项

# ── ② 配环境：复制 .env.example 并填两个必填项
cp .env.example .env
#   FSSC_DB_PASSWORD = MySQL 口令
#   FSSC_JWT_SECRET  = ≥32 字节随机串（openssl rand -base64 48）
# 【注意】.env 是**纯文本文件**，本仓不内置 dotenv 加载器 ⇒ 必须靠下面的
#    --spring.config.import 参数把它读进来（或自己 export 成环境变量）。

# ── ③ 起后端 + 前端
```

#### ③-A 源码调试（不起 jar，改代码即时生效）

```bash
# 后端：直接在 fssc-start 模块跑主类，Spring Boot 会用 target/classes 而非 jar
cd fssc/fssc-server/fssc-start
mvn spring-boot:run \
  -Dspring-boot.run.arguments="--spring.config.import=optional:file:../../../../.env"
# → http://localhost:8089

# 前端：Vite dev server，改 .vue 即时热更新
cd fssc/fssc-web && npm install && npm run dev
# → http://localhost:8080
```


> **IDEA / VS Code 直接调试**：用 IDE 打开 `fssc/fssc-server/` 目录（作为 Maven 工程导入），  
> 运行 `com.fssc.FsscApplication` 即可。断点、热改、Profiler 都能用，比 `mvn spring-boot:run` 更顺手。  
> 建议把 `.env` 的内容配进 Run Configuration 的环境变量，或在 VM options 里加  
> `-Dspring.config.import=optional:file:<仓库绝对路径>/.env`。  
> 注意 `fssc-server` 是**父工程**（`packaging=pom`），`mvn spring-boot:run` 要在 `fssc-start` 目录跑，  
> 或在父目录用 `mvn -pl fssc-start -am spring-boot:run`。

#### ③-B 打 jar 运行（交付 / 部署用）

```bash
cd fssc/fssc-server
mvn -q clean package -DskipTests        # 产出 fssc-start/target/fssc-server.jar（约 90MB fat jar）

# 把 .env 里的变量导出到当前 shell，再起 jar
set -a && . ../../.env && set +a        # bash；Windows 用 PowerShell 的 Get-Content + 环境变量
java -jar fssc-start/target/fssc-server.jar
# → http://localhost:8089

cd ../fssc-web && npm install && npm run dev
# → http://localhost:8080
```

浏览器打开 `http://localhost:8080`。dump 里带着演练期间的账号、组织、菜单、参数与单据数据，导入后界面就有内容可点。登录用演示租户 **`DEMO1`**，口令统一 **`123456`**，工号即账号：`admin`（系统管理员）或 `100001`（普通员工）。

想跑完整业务链路，照 **[`docs/真实场景测试/`](docs/真实场景测试/) 的三本逐步操作手册**做——不讲概念，每步写清"谁、登哪个账号、点哪里、应该看到什么"。**同一张单不能由同一个人既提单又审批**（引擎有防自审判定），至少需要提单人（`100001` 丁宇轩）+ 部门审批人（`100005` 叶思琪）+ 共享会计（`100002` 赵勇）+ 出纳（`100003` 雷子涵）四类身份，各册 §1.2 有本册完整账号表。审批链路与状态语义以 `docs/` 各册为准，不要用截图或印象推断。

另见：端口、双库路由、数据源路由键、OCR/银企 mock 通道、启动失败排查 → **[`docs/快速上手.md`](docs/快速上手.md)**

Windows 部署机上直接运行 jar 与构建产物的启动脚本、环境变量模板与自检脚本见 [`deploy-examples/`](deploy-examples/)。

## 技术栈

**后端**：Spring Boot 4.1.0 · Spring MVC + 自研 `JwtAuthFilter` · MyBatis-Plus 3.5.15（含 JSqlParser 租户拦截）· Flowable 8.0.0（BPMN）· jjwt 0.12.6 · Lombok 1.18.46 · commons-lang3 3.17.0 · springdoc-openapi 3.1.0（`/swagger-ui.html`）· Actuator + Micrometer/Prometheus · 多路由键数据源 HikariCP（影像分库，档案/发票/只读副本就位待开）· 可选 Redis（`com.fssc.framework.spi.DistributedState` 可插拔）

**前端**：Vue 3.5 + Vite 6 · Element Plus 2.9 · Pinia 2 · vue-router 4 · bpmn-js 16 + properties-panel（在线流程设计器）· ECharts 5 · vitest 3 + jsdom

**运维**：`fssc/docker/Dockerfile` · `fssc/docker/k8s-fssc.yaml` · 优雅停机（`server.shutdown=graceful`，30s 窗口）· 免鉴权探针 `/actuator/health/{liveness,readiness}`

## 界面

截图取自本仓源码实跑（`fssc/fssc-web` + `fssc-server`，演示租户 `DEMO1`，行政管理员视角），  
数据来自 `db/` 的整库导出。

**报表看板**（报销统计、付款进度、审批时效、月度趋势、部门排行与预算执行率等指标一屏聚合，登录后首页即呈现）

![报表看板](docs/images/01-dashboard.png)

**报账工作台 · 我的单据**（费用报账、资金收付、采购应付、应收收入、资产存货五条线统一收口；  
下方单据列表带状态、操作人与"去台账查看"跳转）

![我的单据](docs/images/04-my-bills.png)

**报销提单**（费用明细、预算占用预览、发票与附件；必填校验按单据类型动态下发）

![报销提单](docs/images/02-expense-form.png)

**三单匹配**（订单·收货·发票自动比对，容差可配，不齐就拦下，从源头杜绝错付漏付、漏收）

![三单匹配](docs/images/06-3-match-1.png)

**流程配置 · 流程图**（BPMN 画布，节点/网关/连线可拖拽；左侧模型列表带版本与发布状态，  
右侧七个页签覆盖节点配置、流程绑定、全局配置、运行实例、委托代理）

![流程设计器](docs/images/03-bpmn-designer.png)

**单据全链路核查**

一张单据从发起、审批、生成凭证到付款归档的完整处理轨迹在一屏内呈现：业务链时间线按节点展示状态与处理人，点击任意节点即可展开对应的联查明细（付款记录、付款批次、记账凭证、电子档案）。异常环节与退回原因直接定位到具体节点，便于审计追踪与责任厘清。

![单据全链路核查](docs/images/07-bill-fullchain.png)

## 文档索引

| 想做什么                                                   | 读哪份                                                                 |
| ------------------------------------------------------ | ------------------------------------------------------------------- |
| 5 分钟跑起来、排查启动失败                                         | [`docs/快速上手.md`](docs/快速上手.md)                                      |
| 找一个功能在哪改                                               | [`docs/模块地图.md`](docs/模块地图.md)                                      |
| 理解分层与请求生命周期                                            | [`docs/架构总览.md`](docs/架构总览.md)                                      |
| **第一次接手这个库、不知从哪读起**                                    | [`docs/代码阅读指南.md`](docs/代码阅读指南.md)                                  |
| 查表 / 写 SQL / 加字段                                       | [`docs/数据模型.md`](docs/数据模型.md)                                      |
| 看不懂业务黑话（会签、核销、联查…）                                     | [`docs/术语表.md`](docs/术语表.md)                                        |
| 搞清审批引擎能配什么、不能配什么                                       | [`docs/流程引擎技术说明.md`](docs/流程引擎技术说明.md)                              |
| **第一次动手改代码，不知道要动哪几处**（加查询条件 / 加字段 / 加权限 / 改节点 / 改状态文案） | [`docs/流程引擎技术说明.md`](docs/流程引擎技术说明.md) §9                           |
| 权限怎么加、为什么 403 显示"暂无数据"                                 | [`docs/权限与多租户.md`](docs/权限与多租户.md)                                  |
| 业务故事：这张单据是谁提的、谁审的、钱怎么出去                                | [`docs/business-flows/`](docs/business-flows/)                      |
| 部署到生产                                                  | [`docs/部署手册.md`](docs/部署手册.md) · [`docs/部署运维.md`](docs/部署运维.md)     |
| 想知道这系统解决什么问题、给谁用                                       | [`docs/系统介绍.md`](docs/系统介绍.md) · [`docs/系统特点.md`](docs/系统特点.md)     |
| 演示环境该登哪个账号、照着一步步跑通业务                                   | [`docs/真实场景测试/`](docs/真实场景测试/)（5 本逐步操作手册，每步写明账号与预期状态）               |
| 全部文档一览                                                 | [`docs/README.md`](docs/README.md)（每篇散文文档另有同名 `.docx`）              |
| 提 PR 前必读                                               | [`CONTRIBUTING.md`](CONTRIBUTING.md) · [`SECURITY.md`](SECURITY.md) |

## 成熟度声明

| 状态            | 内容                                                                                                                                                                                                                                                                                                                        |
| ------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 已实现且真实运行验证    | 费用报账全流程（事前申请→提单→多级审批→共享作业审核→发票查验→付款批次与执行→凭证生成与过账→归档联查，含差旅、借款核销、费用分摊、超标自动升级审批链与大额档）；合同、采购与应付三单匹配、应收对账开票与坏账、资金与付款、资产与存货、共享作业派工与 SLA、影像与发票、总账核算与月结、预算、管理报表共 **上百个页面**；系统管理员与流程配置。机制面：多级审批与会签／加签／转办／委托、凭证由业务单据自动生成并过账、多租户＋RBAC＋数据范围三层权限、单据全链路联查、影像采集与可插拔 OCR 通道框架、BPMN 在线设计器改完发布即生效、界面文案国际化（zh-CN / en-US 双语，4,948 键，含 CI ） |
| 已实现，需结合客户业务定制 | 税务链、预算链、SaaS 多租户、资产折旧与存货、资金计划与银企（内置 mock 通道）、预算控制细则、合规规则引擎多数规则、AI 动作网关——功能与界面都在，但科目口径、审批链、规则阈值与单据类型要按你自己的组织、政策和流程配一遍才算「能上线」                                                                                                                                                                                               |
| 需要自行扩展才能生产    | 真实 OCR/发票查验/认证抵扣/申报通道接入、银企直联真实实现、对象存储、SSO/LDAP、短信渠道                                                                                                                                                                                                                                                                       |
| 明确不具备         | 生产级高可用验证（经大规模压测，但需要根据客户业务进行重新优化）、财务报表准则级审计背书、集团型大客户需要按照 [分库路由与服务拆分 进行架构优化](docs/分库路由与服务拆分.md)                                                                                                                                                                                                                             |

本项目为了安装，演示便捷，对架构进行了简化，并内置脱敏后的真实系统数据，**不适合**直接当生产财务系统上线，适合作为二次开发底座、教学参考或同类系统能力研究。

## 开源许可：AGPL-3.0 与商业许可（双许可）

> 本项目以**双许可（Dual Licensing）**&#x65B9;式发布：默认按 AGPL-3.0 开源；需要闭源或免予 copyleft / 网络条款义务的场景，另行取得商业许可。

| 通道       | 许可文件                          | 适用场景                                  | 主要义务                                                |
| :------- | :---------------------------- | :------------------------------------ | :-------------------------------------------------- |
| **开源默认** | [AGPL-3.0](LICENSE)           | 学习、自部署、修改后自用或再分发                      | 强 copyleft + **网络条款**：修改后作为网络服务（SaaS）对外提供，须公开你的修改源码 |
| **商业许可** | [商业许可](LICENSE-COMMERCIAL.md) | 闭源分发、去除 copyleft / 网络条款义务、获取商业支持与 SLA | 取得商业许可后免予上述义务；条款与采购见该文件                             |

【注意】**重点提醒（使用前务必读完）**

1. **AGPL-3.0 含「网络条款」**：只要你修改本程序并**作为网络服务向他人提供**（含私有部署但对外多租户），就必须以 AGPL-3.0 公开你的**修改源码**。是否触发以 AGPL-3.0 原文及你的具体部署形态为准。
2. **商业许可目前为占位文件**：`LICENSE-COMMERCIAL.md` 的**条款尚未拟定**，当前没有可据以主张的商业授权。在正文就绪前，任何"已取得商业许可"的说法均不成立——现阶段**实际可用的只有 AGPL-3.0**。
3. **分发须保留 `NOTICE`**：其中的第三方组件许可清单（含 MySQL Connector/J 的 FOSS Exception 说明）独立于本项目许可，须逐条核对兼容性。
4. **选型本意**：AGPL-3.0 的专利授权与网络条款，对含自研流程引擎接入的企业软件是必要的；如需更宽松的闭源路径，请待商业许可正文就绪后取得授权，而非改用其它开源许可。

**一句话选型**：能接受开源你的修改 → 直接按 AGPL-3.0 使用；要闭源商用 → 等 `LICENSE-COMMERCIAL.md` 条款就绪并取得商业许可。

## 免责声明

开源通道（AGPL-3.0）下本仓库不提供任何形式的商业支持或 SLA；商业支持与 SLA 以 [`LICENSE-COMMERCIAL.md`](LICENSE-COMMERCIAL.md) 约定的商业许可为准。财务与税务处理请以你所在司法辖区的法规与准则为准。
