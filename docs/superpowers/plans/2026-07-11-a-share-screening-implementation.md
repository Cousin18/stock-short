# A 股主板盘后筛选系统 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 交付一个 MySQL + Spring WebFlux + TA4J 的可运行盘后筛选、模拟多源采集、回测和管理查询系统。

**Architecture:** Maven 多模块仓库提供共享领域与端口，`crawler-app` 和 `screening-app` 是两个独立 WebFlux 进程，通过 MySQL 中已发布的数据集解耦。首期只实现必要接口、模拟源和原生管理页，不引入消息队列、Redis 或独立前端构建链。

**Tech Stack:** Java 21、Spring Boot 4.1.0、Spring WebFlux、Spring Data R2DBC、MySQL 8.4、Flyway、TA4J 0.22.6、Reactor、JUnit 5、Testcontainers、Maven。

---

## 文件结构

- `pom.xml`：父工程、版本与模块声明。
- `market-domain/`：领域记录、枚举与评分结果。
- `market-data-api/`：采集源、存储、标准化与校验端口。
- `market-storage-mysql/`：R2DBC 持久化和 Flyway SQL。
- `crawler-core/`：采集流水线、任务状态与两个模拟源。
- `ta4j-adapter/`：BarSeries、筛选指标、策略与 T+1 回测。
- `analysis-core/`：主板股票池、评分与分析编排。
- `crawler-app/`：采集进程、调度与 API。
- `screening-app/`：分析进程、API 与静态管理页。
- `docker-compose.yml`：MySQL 和两个应用。

### Task 1: 建立可编译多模块工程

**Files:**
- Create: `pom.xml`
- Create: `.gitignore`
- Create: 各模块 `pom.xml`

- [ ] 创建 Java 21 / Spring Boot 4.1.0 父 POM，集中锁定 TA4J 0.22.6。
- [ ] 仅给实际使用的模块添加 WebFlux、R2DBC、Flyway、Actuator 和测试依赖。
- [ ] 运行 `mvn test`，预期所有空模块构建成功。

### Task 2: 建立领域模型与稳定端口

**Files:**
- Create: `market-domain/src/main/java/com/example/stocks/domain/*.java`
- Create: `market-data-api/src/main/java/com/example/stocks/data/*.java`
- Test: `market-data-api/src/test/java/com/example/stocks/data/MarketDataValidatorTest.java`

- [ ] 先写失败测试：非法 OHLC、负成交量和非主板证券被拒绝。
- [ ] 定义 `Security`、`DailyBar`、`DatasetBatch`、`AnalysisRun`、`ScreeningResult`。
- [ ] 定义 `MarketDataSource`、`MarketDataSink`、`MarketDataRepository` 和 `DataValidator`，响应式边界统一为 `Mono`/`Flux`。
- [ ] 运行 `mvn -pl market-data-api -am test`，预期通过。

### Task 3: MySQL 模型、迁移与响应式存储

**Files:**
- Create: `market-storage-mysql/src/main/resources/db/migration/V1__init.sql`
- Create: `market-storage-mysql/src/main/java/com/example/stocks/storage/*.java`
- Test: `market-storage-mysql/src/test/java/com/example/stocks/storage/MySqlMarketRepositoryTest.java`

- [ ] 先写 Testcontainers MySQL 失败测试，覆盖日线幂等和只读取 `PUBLISHED` 数据集。
- [ ] 创建规格中的核心表、唯一约束和查询索引。
- [ ] 使用 `DatabaseClient` 实现批量证券、日线、数据集、分析和结果读写，不增加 ORM 映射层。
- [ ] 运行 `mvn -pl market-storage-mysql -am test`，预期通过。

### Task 4: 多数据源采集闭环

**Files:**
- Create: `crawler-core/src/main/java/com/example/stocks/crawler/*.java`
- Test: `crawler-core/src/test/java/com/example/stocks/crawler/CrawlerPipelineTest.java`

- [ ] 先写失败测试：Source A 失败时 Source B 可完成；非法批次不得发布；重复任务幂等。
- [ ] 实现数据库租约任务、限速、分类重试、标准化、校验、gzip 原始归档和批次发布。
- [ ] 实现两个确定性 `MockMarketDataSource`，覆盖沪深主板、ST、停牌和非法行情样本。
- [ ] 运行 `mvn -pl crawler-core -am test`，预期通过。

### Task 5: TA4J 筛选与 T+1 回测

**Files:**
- Create: `ta4j-adapter/src/main/java/com/example/stocks/ta4j/*.java`
- Test: `ta4j-adapter/src/test/java/com/example/stocks/ta4j/Ta4jScreeningEngineTest.java`

- [ ] 先写固定 Bar 测试：趋势/量价信号可复现，T 日信号不会在 T 日收盘成交。
- [ ] 实现 `BarSeries` 构建、共享指标、入池规则、因子快照和解释字段。
- [ ] 使用下一 Bar 开盘模型并补充 A 股 T+1、停牌和不可成交约束。
- [ ] 输出收益、回撤、胜率、盈亏比、交易次数和不可成交率。
- [ ] 运行 `mvn -pl ta4j-adapter -am test`，预期通过。

### Task 6: 全市场分析与评分

**Files:**
- Create: `analysis-core/src/main/java/com/example/stocks/analysis/*.java`
- Test: `analysis-core/src/test/java/com/example/stocks/analysis/AfterCloseAnalysisServiceTest.java`

- [ ] 先写失败测试：只选择沪深主板、排除风险证券、单股异常不终止全局、结果按评分排序。
- [ ] 实现硬过滤、受控并发分析、截面百分位、默认权重、风险惩罚和 Top N。
- [ ] 保存运行配置哈希、因子快照、失败明细和观察池。
- [ ] 运行 `mvn -pl analysis-core -am test`，预期通过。

### Task 7: 两个 WebFlux 应用与 API

**Files:**
- Create: `crawler-app/src/main/java/com/example/stocks/crawlerapp/*.java`
- Create: `screening-app/src/main/java/com/example/stocks/screeningapp/*.java`
- Create: 两应用 `application.yml`
- Test: 两应用 `*ApiTest.java`

- [ ] 先写 WebTestClient 失败测试，覆盖采集触发、批次查询、分析触发、观察池和回测查询。
- [ ] 实现函数式路由或精简 Controller、统一错误响应与请求 ID。
- [ ] 增加 Actuator 健康检查和核心 Micrometer 指标。
- [ ] 运行 `mvn -pl crawler-app,screening-app -am test`，预期通过。

### Task 8: 内置管理页

**Files:**
- Create: `screening-app/src/main/resources/static/index.html`
- Create: `screening-app/src/main/resources/static/app.js`
- Create: `screening-app/src/main/resources/static/app.css`
- Test: `screening-app/src/test/java/com/example/stocks/screeningapp/StaticPageTest.java`

- [ ] 先写静态首页和关键 API 冒烟测试。
- [ ] 用原生 HTML/CSS/JS 实现任务总览、数据质量、观察池和回测结果视图。
- [ ] 运行 `mvn -pl screening-app -am test`，预期通过。

### Task 9: 容器化、文档和端到端验证

**Files:**
- Create: `Dockerfile`
- Create: `docker-compose.yml`
- Create: `.env.example`
- Create: `README.md`
- Test: `screening-app/src/test/java/com/example/stocks/screeningapp/EndToEndFlowTest.java`

- [ ] 先写模拟多源从采集到观察池的端到端测试。
- [ ] 配置 MySQL 8.4、两个应用、健康检查、环境变量和原始文件卷。
- [ ] 写明启动、触发演示、查询结果、接入真实 Adapter 和安全边界。
- [ ] 运行 `mvn verify`，预期所有测试通过。
- [ ] 运行 `docker compose config`，预期配置有效。
- [ ] 运行 `git diff --check`，预期无空白错误。
