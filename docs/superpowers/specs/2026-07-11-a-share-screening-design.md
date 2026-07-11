# A 股主板盘后短线筛选系统设计规格

## 1. 目标与范围

构建一个面向沪深 A 股主板的盘后短线筛选系统。系统在交易日收盘后采集并校验数据，使用 TA4J 对全市场日线执行指标、规则、评分和回测，生成下一交易日观察池。

首期包含：

- MySQL 主数据库。
- Spring Boot WebFlux REST API 与响应式任务编排。
- 基于 R2DBC 的业务数据访问；Flyway 使用 JDBC 执行迁移。
- 多数据源爬虫 SPI、调度、限速、重试、熔断、原始响应归档、标准化和质量校验。
- 不绑定真实站点的模拟数据源适配器；后续真实站点通过 Adapter 接入。
- TA4J 日线序列、因子、规则、策略、T+1 回测和多因子排名。
- 采集任务、数据质量、分析任务、观察池和回测结果的 REST API。
- 由 WebFlux 提供静态资源的轻量管理页，不新建独立前端工程。
- Docker Compose、本地初始化配置、自动化测试和运行说明。

首期不包含自动下单、实时进场、分钟线、验证码绕过、代理池供应商集成和分布式消息队列。

## 2. 市场边界

目标股票池为沪深主板普通 A 股，证券范围由证券主数据的 `board=MAIN` 与 `market in (SSE, SZSE)` 决定，不使用代码前缀散落判断。默认排除 ST、*ST、退市整理、停牌、上市未满 120 个交易日、历史数据不足和流动性不达标的证券。过滤条件全部配置化。

## 3. 架构

采用一个 Maven 多模块仓库、两个可独立启动的 Spring Boot 进程：

1. `crawler-app`：采集调度、源适配、原始归档、标准化、校验和数据集发布。
2. `screening-app`：盘后扫描、TA4J、评分、回测、查询 API 和内置管理页。

共享模块：

- `market-domain`：无框架依赖的证券、行情、批次和结果模型。
- `market-data-api`：`MarketDataSource`、`Normalizer`、`Validator`、`MarketDataSink`、`MarketDataRepository` 契约。
- `market-storage-mysql`：R2DBC Repository 与映射。
- `crawler-core`：通用采集能力和模拟数据源。
- `analysis-core`：股票池、因子、评分和任务流程。
- `ta4j-adapter`：BarSeries、Indicator、Rule、Strategy 和回测适配。

不引入服务注册、网关、Kafka 或 Redis。两个进程以 MySQL 中已发布的数据集作为稳定交接面。

## 4. 数据采集设计

### 4.1 数据源 SPI

`MarketDataSource` 声明数据源代码、能力集及证券、交易日历、日线、公司行为的拉取方法，统一返回 Reactor `Flux`。源站 DTO、分页、鉴权和协议细节仅存在于适配器内部。

### 4.2 采集流水线

`Scheduler -> Source Adapter -> Raw Archive -> Normalizer -> Validator -> MarketDataSink -> Dataset Publisher`

- 调度任务使用数据库租约避免同一分片重复执行。
- 幂等键由数据源、数据类型、市场、证券、日期范围和批次构成。
- 网络重试只覆盖超时、连接异常、429 和部分 5xx；认证、解析和业务校验错误不盲目重试。
- 原始响应以 gzip 文件保存，MySQL 记录路径、哈希、适配器版本和批次。
- 数据集必须通过覆盖率、唯一性、OHLC、交易日及基准数据校验后才能发布。
- 已发布批次不可修改；补采形成新 revision 与 dataset version。

### 4.3 模拟多源

提供两个确定性的模拟适配器，产生少量沪深主板证券与日线数据，用于演示跨源优先级、失败降级和端到端测试。模拟源不伪装成真实行情源。

## 5. 数据模型

核心表：

- `security`、`security_source_mapping`
- `trading_calendar`、`security_status_daily`
- `market_daily_bar`、`corporate_action`、`adjustment_factor`
- `crawler_job`、`raw_object`、`dataset_batch`、`data_quality_issue`
- `analysis_run`、`factor_snapshot`、`screening_result`
- `strategy_definition`、`backtest_run`、`backtest_metric`

关键约束：

- 日线唯一键：`security_id, trade_date, source_code, revision`。
- 分析幂等键：`trade_date, strategy_version, dataset_version, config_hash`。
- 筛选结果唯一键：`analysis_run_id, security_id`。
- 权威价格使用 `DECIMAL`，成交量使用 `BIGINT`。
- 原始行情、公司行为和复权因子分开保存；不以当前前复权价格覆盖历史原始价格。

## 6. 盘后分析

1. 等待目标交易日数据集进入 `PUBLISHED`。
2. 创建并固定分析运行的数据集、策略与配置版本。
3. 读取沪深主板股票池并执行硬过滤。
4. 批量读取每只股票所需历史窗口。
5. 受控并行构建只读 TA4J `BarSeries`。
6. 复用底层 Indicator 计算趋势、动量、量价、波动和流动性因子。
7. 执行入池 Rule，形成候选集。
8. 对候选集进行截面百分位标准化和加权评分。
9. 应用风险惩罚、行业集中度和数据质量约束。
10. 原子发布核心观察池和候补池。

单股失败被隔离并记录；交易日历、数据集或基准行情失败终止整个运行。

## 7. 默认筛选模型

硬过滤包括主板、正常上市、非风险标识、非停牌、上市天数、历史长度、平均成交额和非一字涨停。

默认评分：趋势 25%、动量与相对强度 20%、量价确认 20%、触发形态 15%、流动性 10%、市场状态 10%，再减去波动、过热、跳空、长上影和数据质量惩罚。阈值和权重使用版本化 YAML 配置，运行时保存快照与哈希。

## 8. TA4J 与回测

- 日线结束时间使用交易所收盘时间。
- 一个 `BarSeries` 只对应一个证券、复权模式和数据集版本。
- 扫描阶段使用 TA4J 的高性能数值实现；数据库金额与价格仍使用 `BigDecimal`。
- T 日收盘生成信号，T+1 开盘尝试成交。
- 买入当日不可卖出；停牌、涨跌停不可成交。
- 回测计入佣金、印花税、过户费和可配置滑点。
- 保存收益、最大回撤、胜率、盈亏比、交易次数、持有周期、不可成交率和分期稳定性。

## 9. WebFlux API 与管理页

API 前缀为 `/api`：

- `/api/crawler/jobs`：创建补采任务、查看任务和失败原因。
- `/api/datasets`：批次、覆盖率、质量问题和发布状态。
- `/api/analysis-runs`：触发并查询盘后分析。
- `/api/observation-pools`：按交易日查询观察池和分项解释。
- `/api/backtests`：创建、查询回测及指标。
- `/api/system/health`：业务就绪状态。

管理页使用原生 HTML、CSS 与少量 JavaScript 调用这些 API，包含任务总览、数据质量、观察池和回测结果四个视图。首期不加入登录体系；部署说明要求只在可信内网使用。对公网开放时必须先增加认证授权。

## 10. 错误处理与可观测性

- API 使用统一错误结构：错误码、消息、请求 ID 和时间。
- WebFlux 链路不执行 JDBC 或文件阻塞操作；原始文件归档放入受控 bounded-elastic 调度器。
- Micrometer 暴露采集成功率、429、解析失败、批次覆盖率、扫描耗时、股票失败数和观察池规模。
- 日志使用批次 ID、任务 ID、证券 ID 和数据源作为结构化上下文。

## 11. 性能目标

- 默认历史窗口 300 个交易日。
- 4000 只股票的盘后扫描目标在普通 8 核、16 GB 主机上 10 分钟内完成。
- 不进行逐股票数据库 N+1 查询；行情按分片批量读取。
- 并发度配置化并受数据库连接池上限约束。
- TA4J 序列与指标只在单次股票分析内存活，不做跨任务全局缓存。

## 12. 测试与验收

- Testcontainers MySQL 验证迁移、唯一约束、R2DBC 映射和事务发布。
- StepVerifier 验证响应式采集、重试分类与任务状态。
- 固定 Bar 数据验证因子、规则、评分和 T+1 成交语义。
- 两个模拟源执行端到端测试：采集、校验、发布、分析、观察池查询。
- WebTestClient 验证 API。
- 管理页通过最小静态资源与 API 冒烟测试。

验收结果必须证明：数据集不合格时不能扫描；同一版本输入可重现；单股失败不终止全市场；观察结果可追溯到数据集、策略、配置和因子；T 日信号不会按 T 日收盘成交。

## 13. 运行与安全

Docker Compose 启动 MySQL、crawler-app 和 screening-app。数据库密码从环境变量读取；示例值只用于本地开发。爬虫配置支持每源限速、并发、重试、超时和启停。系统遵守数据源授权与访问条款，不实现验证码绕过或访问控制规避。
