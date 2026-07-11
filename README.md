# A 股主板盘后筛选系统

基于 Java 21、Spring WebFlux、MySQL/R2DBC 与 TA4J 的沪深主板盘后筛选系统。T 日收盘生成观察信号，回测按 T+1 日开盘成交。系统不执行真实交易。

## 模块

- `crawler-app`：多源采集、降级、校验、批次发布和定时调度，端口 8081。
- `screening-app`：TA4J 筛选、评分、回测、观察池 API 和内置管理页，端口 8080。
- `market-data-api`：真实数据源必须实现的稳定 SPI。
- `market-storage-mysql`：MySQL Flyway 迁移与响应式存储。

## 启动

需要 Java 21、Maven 3.9+。容器启动需要 Docker Compose：

```powershell
Copy-Item .env.example .env
docker compose up --build
```

打开 `http://localhost:8080`。本地默认密码只用于开发，部署前必须修改 `.env`。

不使用 Docker 时，先创建 MySQL 数据库 `stock_screening`，再分别运行：

```powershell
mvn -pl crawler-app -am spring-boot:run
mvn -pl screening-app -am spring-boot:run
```

## 演示流程

模拟源是确定性数据，只用于验证多源降级和系统闭环，不代表真实行情。

```powershell
Invoke-RestMethod -Method Post 'http://localhost:8081/api/crawler/jobs?tradeDate=2026-07-10&historyDays=90'
Invoke-RestMethod -Method Post 'http://localhost:8080/api/analysis-runs?runId=1&tradeDate=2026-07-10'
Invoke-RestMethod 'http://localhost:8080/api/observation-pools/1'
Invoke-RestMethod -Method Post 'http://localhost:8080/api/backtests?securityId=1&tradeDate=2026-07-10'
```

## 接入真实数据源

新增模块并实现 `MarketDataSource`：

- `sourceCode()` 返回稳定且唯一的数据源代码。
- `securities()` 输出内部统一证券模型。
- `dailyBars(tradeDate)` 输出元、股、元口径的未复权日线。

Adapter 内部使用 `CrawlerHttpClient` 获得限速、超时类/429/5xx 分类重试；拿到响应后先用 `GzipRawArchive` 归档，再解析和标准化。401、403、解析错误与业务校验错误不会盲目重试。不得绕过验证码、访问控制或数据许可。

把真实 Adapter Bean 按优先级传给 `CrawlerPipeline`，并移除 `CrawlerApplication` 中的模拟源。真实投产前还应以交易所日历 Adapter 替换调度器中的工作日回退逻辑。

## 配置

- `R2DBC_URL`、`JDBC_URL`、`DB_USER`、`DB_PASSWORD`：数据库连接。
- `CRAWLER_SCHEDULE_ENABLED`：是否启用 16:30 盘后调度，默认关闭。
- `CRAWLER_SCHEDULE_CRON`：采集 cron。
- `app.dashboard-origin`：crawler API 允许的管理页 Origin。

分析默认排除非沪深主板、ST、未上市、上市不足 120 天、历史少于 20 根和平均成交额不足的证券。生产阈值应在完成样本外回测后调整。

## 验证

```powershell
mvn verify
```

有 Docker 时，Testcontainers 可继续扩充为真实 MySQL 集成测试；当前测试覆盖行情校验、多源降级、原始归档、TA4J 因子、T+1 成交、主板过滤、单股失败隔离、WebFlux API 与静态管理页。

## 安全边界

当前管理页未实现登录，只能部署在可信内网。对公网开放前必须增加认证授权、TLS、CSRF 策略、审计日志和 API 限流。
