# 主板短线双池：数据可信底座实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 先修通交易日历、点时历史、不可变 revision、前复权研究序列和历史证券状态，使任一已发布目标批次都能稳定读取截至目标日的完整历史，且不会看到未来修订。

**Architecture:** 不改变现有 Maven 模块边界。`tools/baostock_bootstrap.py` 负责一次性/增量装载交易日历、原始行情、状态和复权因子；MySQL 以发布批次及 `published_at` 作为可见性边界；仓储只组装目标批次当时可见的数据；分析入口在评分前执行数据就绪门禁。本计划只完成已批准总规格的第 1 阶段，不实现市场四状态、A/B 双池评分和页面。

**Tech Stack:** Java 21、Spring Boot 4.1.0、Reactor、Spring Data R2DBC、MySQL 8.4、Flyway、JUnit 5、Testcontainers 2.0.3、Python 3、BaoStock、PyMySQL。

---

## 实施边界与文件地图

- 新迁移只追加 `V6__data_integrity_foundation.sql`，不改写已经存在的 V1-V5。
- 原始 OHLCV 始终以 `PriceMode.RAW` 入库；研究序列只在读取时构造 `FORWARD_ADJUSTED`。
- `dataset_bar` 仍只记录某次日批实际发布的 bar；读取目标数据集时，按目标 `published_at` 聚合此前所有已发布成员，不复制 300 日历史到每个新批次。
- 已发布 bar 不允许原位修改；相同内容可幂等重放，内容变化必须增加 revision 并由新数据集发布。
- 证券状态缺失必须 fail-closed；目标日状态覆盖不足 98% 时整次分析失败。
- 不新增通用 DAO、ORM、事件总线或数据框架。
- 当前工作树已有大量非本计划未提交改动。执行每个任务前先记录其路径的 `git status --short` 和 `git diff`；下文的 `git add`/`git commit` 只在所列路径执行前全部干净时才允许运行。路径原本已脏时，只保留并验证本任务工作区改动，不暂存、不提交，也绝不把既有改动混入任务提交。

主要文件：

- `market-domain/src/main/java/com/example/stocks/domain/DatasetReadiness.java`：数据就绪计数和覆盖率。
- `market-data-api/src/main/java/com/example/stocks/data/MarketDataRepository.java`：数据集感知的证券池、覆盖率与历史读取契约。
- `market-storage-mysql/src/main/resources/db/migration/V6__data_integrity_foundation.sql`：状态修订、因子来源及已发布 bar 不可变约束。
- `market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java`：点时 SQL、复权 fail-closed、就绪统计。
- `crawler-core/src/main/java/com/example/stocks/crawler/CrawlerPipeline.java`：仅按数据库交易日历发布批次。
- `tools/baostock_bootstrap.py`：日历、原始价、状态、后复权因子及 dataset 成员装载。
- `screening-app/src/main/java/com/example/stocks/screeningapp/ScreeningController.java`：运行前数据就绪门禁。

### Task 1: 建立不可变与点时状态数据库约束

**Files:**
- Create: `market-storage-mysql/src/main/resources/db/migration/V6__data_integrity_foundation.sql`
- Modify: `market-storage-mysql/src/test/java/com/example/stocks/storage/MigrationSchemaTest.java`
- Modify: `market-storage-mysql/src/test/java/com/example/stocks/storage/MySqlMarketRepositoryTest.java`

**Interfaces:**
- `security_status_daily` 支持同一证券/日期/来源的多 revision，并记录 `visible_at`。
- `adjustment_factor` 明确保存 `source_code`、`revision` 和可见时间。
- 数据库拒绝修改已被 `PUBLISHED` 批次引用的 bar 内容。

- [ ] **Step 1: 先写失败的迁移结构测试**

在 `MigrationSchemaTest` 增加断言：V6 包含 `visible_at`、状态唯一键、因子来源/修订字段及已发布 bar 保护触发器。

```java
assertTrue(sql.contains("uk_security_status_revision"));
assertTrue(sql.contains("source_code"));
assertTrue(sql.contains("revision"));
assertTrue(sql.contains("visible_at"));
assertTrue(sql.contains("prevent_published_bar_update"));
```

运行：

```powershell
mvn -pl market-storage-mysql -Dtest=MigrationSchemaTest test
```

预期：FAIL，原因是 V6 还不存在。

- [ ] **Step 2: 追加 V6，不回写历史迁移**

V6 完成以下最小变化：

```sql
ALTER TABLE security_status_daily
    DROP PRIMARY KEY,
    ADD COLUMN id BIGINT NOT NULL AUTO_INCREMENT FIRST,
    ADD COLUMN source_code VARCHAR(32) NOT NULL DEFAULT 'LEGACY',
    ADD COLUMN revision INT NOT NULL DEFAULT 1,
    ADD COLUMN visible_at DATETIME(6) NOT NULL DEFAULT '1970-01-01 00:00:00.000000',
    ADD PRIMARY KEY (id),
    ADD UNIQUE KEY uk_security_status_revision
        (security_id, trade_date, source_code, revision),
    ADD KEY idx_security_status_visible
        (security_id, trade_date, visible_at, revision);

ALTER TABLE adjustment_factor
    ADD COLUMN source_code VARCHAR(32) NOT NULL DEFAULT 'LEGACY',
    ADD COLUMN revision INT NOT NULL DEFAULT 1,
    ADD KEY idx_adjustment_factor_visible
        (security_id, trade_date, created_at, revision);
```

同一迁移创建 `prevent_published_bar_update` 触发器：仅当 bar 已被 `PUBLISHED` 批次引用且 OHLCV、成交额、换手、市值、来源、revision 或价格模式发生变化时 `SIGNAL SQLSTATE '45000'`；字段逐一使用 MySQL 空安全比较 `<=>`。完全相同的幂等写入允许通过。

- [ ] **Step 3: 写失败的不可变集成测试**

在 Testcontainers 测试中：插入并发布 revision 1；再次保存完全相同的 revision 1 成功；把同一 revision 1 的收盘价改掉后保存应得到包含 `published market bar is immutable` 的错误；revision 2 可以插入并由新批次发布。

运行：

```powershell
mvn -pl market-storage-mysql -Dtest=MySqlMarketRepositoryTest#publishedBarRequiresANewRevisionForCorrections test
```

预期：第一次 RED 失败；完成迁移后 PASS。若 Docker 不可用，此命令必须明确报告未执行，不能把跳过解释为通过。

- [ ] **Step 4: 验证迁移并提交**

```powershell
mvn -pl market-storage-mysql -Dtest=MigrationSchemaTest,MySqlMarketRepositoryTest test
git add market-storage-mysql/src/main/resources/db/migration/V6__data_integrity_foundation.sql `
        market-storage-mysql/src/test/java/com/example/stocks/storage/MigrationSchemaTest.java `
        market-storage-mysql/src/test/java/com/example/stocks/storage/MySqlMarketRepositoryTest.java
git commit -m "db: enforce point-in-time market data revisions"
```

### Task 2: 用 BaoStock 装载真实交易日历并按交易日发布

**Files:**
- Modify: `tools/baostock_bootstrap.py`
- Modify: `tools/test_baostock_bootstrap.py`
- Modify: `crawler-core/src/main/java/com/example/stocks/crawler/CrawlerPipeline.java`
- Modify: `crawler-core/src/test/java/com/example/stocks/crawler/CrawlerPipelineTest.java`
- Modify: `crawler-app/src/main/java/com/example/stocks/crawlerapp/CrawlerApplication.java`
- Modify: `crawler-app/src/test/java/com/example/stocks/crawlerapp/CrawlerApiTest.java`

**Interfaces:**
- Python: `load_trading_calendar(connection, bs, start, end)`。
- Java: `CrawlerPipeline` 接收 `MarketDataRepository`，以 `findTradingDays(Market.SSE, from, to)` 为唯一日期来源。

- [ ] **Step 1: 写失败的 Python 日历测试**

用记录 SQL/参数的轻量 fake connection 验证：BaoStock 返回 `calendar_date/is_trading_day` 后，每个日期同时写入 `SSE` 和 `SZSE`，节假日写 `FALSE`，重复执行使用幂等 upsert。

```python
rows = [
    {"calendar_date": "2026-10-08", "is_trading_day": "1"},
    {"calendar_date": "2026-10-09", "is_trading_day": "0"},
]
self.assertEqual(
    [("SSE", "2026-10-08", True), ("SZSE", "2026-10-08", True)],
    written[:2],
)
```

运行：

```powershell
python -m unittest tools.test_baostock_bootstrap.BaoStockBootstrapTest.test_trading_calendar_writes_both_main_board_markets
```

预期：FAIL，函数不存在。

- [ ] **Step 2: 实现日历装载**

调用 BaoStock 官方 `query_trade_dates(start_date=start, end_date=end)`，校验 `error_code`，将每行写入两市场：

```sql
INSERT INTO trading_calendar(market,trade_date,trading_day)
VALUES(%s,%s,%s)
ON DUPLICATE KEY UPDATE trading_day=VALUES(trading_day)
```

`load()` 登录成功后先装载日历，再抓证券；任何日历 API 错误都回滚并终止，不继续产生数据集。

- [ ] **Step 3: 写失败的 Java 节假日测试**

仓储 fake 只返回 2026-10-08 和 2026-10-12 两个交易日。对 10-08 至 10-12 采集时断言只发布这两日，不发布周五节假日和周末。

运行：

```powershell
mvn -pl crawler-core -Dtest=CrawlerPipelineTest#publishesOnlyRepositoryTradingDays test
```

预期：FAIL，当前流水线仍按工作日枚举。

- [ ] **Step 4: 让采集流水线只使用交易日历**

将 `CrawlerPipeline` 的 sink 类型收窄为现有 `MarketDataRepository`；删除 `weekday()`。发布日期改为：

```java
repository.findTradingDays(Market.SSE, from, to)
        .concatMap(date -> publish(source, date, expected,
                summary.counts.getOrDefault(date, 0),
                !summary.invalidDates.contains(date),
                summary.bars.getOrDefault(date, List.of())))
```

测试 fake 实现所需仓储方法，不新增第二套日历接口。

- [ ] **Step 5: 验证并提交**

```powershell
python -m unittest tools.test_baostock_bootstrap
mvn -pl crawler-core,crawler-app -am test
git add tools/baostock_bootstrap.py tools/test_baostock_bootstrap.py crawler-core crawler-app/src/main/java/com/example/stocks/crawlerapp/CrawlerApplication.java
git commit -m "feat: load and enforce exchange trading calendar"
```

### Task 3: 让目标数据集读取其发布时可见的完整历史

**Files:**
- Modify: `market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java`
- Modify: `market-storage-mysql/src/test/java/com/example/stocks/storage/MySqlMarketRepositoryTest.java`
- Modify: `tools/baostock_bootstrap.py`
- Modify: `tools/test_baostock_bootstrap.py`

**Interfaces:**
- `findDailyBars(long securityId, LocalDate from, LocalDate to, String datasetVersion, PriceMode.RAW)` 返回目标批次 `published_at` 之前所有已发布成员中的点时历史。
- BaoStock 每个 `PUBLISHED` 日批写入当日 `dataset_bar` 成员并设置 `published_at`。

- [ ] **Step 1: 写 30 日历史 RED 测试**

在 MySQL 中连续发布 30 个交易日批次，每批只关联当日一根 bar；对第 30 日 dataset 查询整个窗口，应返回有序 30 根且最后一根为目标日。再在第 31 个批次发布某历史日 revision 2，查询第 30 日 dataset 仍返回 revision 1。

运行：

```powershell
mvn -pl market-storage-mysql -Dtest=MySqlMarketRepositoryTest#targetDatasetReadsVisibleHistoryWithoutFutureRevision test
```

预期：FAIL，当前 SQL 只读取目标批次自己的成员。

- [ ] **Step 2: 把目标 `published_at` 作为唯一可见性边界**

`findRawDailyBars` 使用三个 CTE：

```sql
WITH target AS (
    SELECT id,trade_date,published_at
    FROM dataset_batch
    WHERE dataset_version=:version AND status='PUBLISHED'
), visible AS (
    SELECT b.*,d.published_at batch_published_at
    FROM target t
    JOIN dataset_batch d
      ON d.status='PUBLISHED'
     AND (d.published_at<t.published_at
          OR (d.published_at=t.published_at AND d.id<=t.id))
    JOIN dataset_bar x ON x.dataset_batch_id=d.id
    JOIN market_daily_bar b ON b.id=x.market_daily_bar_id
    WHERE b.security_id=:sid
      AND b.trade_date BETWEEN :from AND :to
      AND b.trade_date<=t.trade_date
      AND b.price_mode='RAW'
), ranked AS (
    SELECT visible.*,
           ROW_NUMBER() OVER (
             PARTITION BY security_id,trade_date
             ORDER BY revision DESC,
               CASE source_code WHEN 'BAOSTOCK' THEN 0 WHEN 'TENCENT' THEN 1
                    WHEN 'EASTMONEY' THEN 2 ELSE 3 END,
               batch_published_at DESC,id DESC) rn
    FROM visible
)
SELECT security_id,trade_date,open_price,high_price,low_price,close_price,
       volume,amount,source_code,revision,turnover_rate,
       total_market_cap,circulating_market_cap
FROM ranked WHERE rn=1 ORDER BY trade_date
```

风险字段只能从同一 `visible` 集合补齐，不能查询目标批次之后的行。

- [ ] **Step 3: 写 BaoStock 发布成员 RED 测试**

测试 `publish_batches` 对 `PUBLISHED` 批次依次完成：插入不可变新版本、取得 batch ID、关联当日实际 bar、核对成员数、最后设置 `published_at`；`REJECTED` 批次不得有成员。

运行：

```powershell
python -m unittest tools.test_baostock_bootstrap.BaoStockBootstrapTest.test_publish_links_each_daily_bar_to_its_batch
```

预期：FAIL，当前脚本不写 `dataset_bar`。

- [ ] **Step 4: 实现不可变批次发布**

每次脚本运行生成一次 UTC 微秒级 `run_version`，日批版本为 `<tradeDate>-BAOSTOCK-<runVersion>`；不再覆盖旧 `dataset_batch`。只有覆盖率达标时才在同一事务写 `dataset_bar` 并设置 `status='PUBLISHED', published_at=UTC_TIMESTAMP(6)`。成员数与 `actual_count` 不一致时回滚。

- [ ] **Step 5: 验证并提交**

```powershell
mvn -pl market-storage-mysql -Dtest=MySqlMarketRepositoryTest test
python -m unittest tools.test_baostock_bootstrap
git add market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java `
        market-storage-mysql/src/test/java/com/example/stocks/storage/MySqlMarketRepositoryTest.java `
        tools/baostock_bootstrap.py tools/test_baostock_bootstrap.py
git commit -m "fix: read complete history as of dataset publication"
```

### Task 4: 原始 bar 修订只新增、不覆盖

**Files:**
- Modify: `market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java`
- Modify: `market-storage-mysql/src/test/java/com/example/stocks/storage/MySqlMarketRepositoryTest.java`
- Modify: `tools/baostock_bootstrap.py`
- Modify: `tools/test_baostock_bootstrap.py`

**Interfaces:**
- Java 仓储允许完全相同的 `(security,date,source,revision,priceMode)` 重放，不更新内容。
- Python: `revisioned_bars(existing_by_date, incoming_rows)` 对变化数据产生 `latestRevision + 1`。

- [ ] **Step 1: 写 Python 修订选择 RED 测试**

覆盖三种情况：新日期用 revision 1；相同数据不新增；同日期任一行情字段变化用 revision 2 且保留 revision 1。

```python
self.assertEqual(1, inserts[0]["revision"])
self.assertEqual([], revisioned_bars({date: same_revision_one}, [same_row]))
self.assertEqual(2, revisioned_bars({date: old_revision_one}, [changed_row])[0]["revision"])
```

- [ ] **Step 2: 删除原位行情更新**

Java `saveBarBatch` 的重复键分支只保持原值；由 Task 1 触发器验证内容一致。Python `save_stock` 先批量读取请求区间内 BaoStock 最新 revision，对字段按规范化 `Decimal`/整数比较，只插入新日或变化日，不再 `ON DUPLICATE KEY UPDATE` OHLCV。

- [ ] **Step 3: 增加显式历史刷新开关**

CLI 增加 `--refresh`：默认增量仍从最后日期之后开始；传入时严格重查用户给定区间，让上游修订有机会形成新 revision。不得自动重写旧 batch。

- [ ] **Step 4: 验证旧数据集不变并提交**

```powershell
python -m unittest tools.test_baostock_bootstrap
mvn -pl market-storage-mysql -Dtest=MySqlMarketRepositoryTest test
git add market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java `
        market-storage-mysql/src/test/java/com/example/stocks/storage/MySqlMarketRepositoryTest.java `
        tools/baostock_bootstrap.py tools/test_baostock_bootstrap.py
git commit -m "fix: append corrected bars as new revisions"
```

### Task 5: 装载后复权因子并 fail-closed 构造前复权研究序列

**Files:**
- Modify: `tools/baostock_bootstrap.py`
- Modify: `tools/test_baostock_bootstrap.py`
- Modify: `market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java`
- Modify: `market-storage-mysql/src/test/java/com/example/stocks/storage/PriceAdjustmentTest.java`
- Modify: `market-storage-mysql/src/test/java/com/example/stocks/storage/MySqlMarketRepositoryTest.java`

**Interfaces:**
- Python: `derive_back_adjustment_factors(raw_rows, back_adjusted_rows)`。
- 仓储：请求 `FORWARD_ADJUSTED` 时，任何 bar 缺少目标批次可见因子都报错；绝不把 RAW 只改标签。

- [ ] **Step 1: 写因子推导 RED 测试**

对相同日期的 raw 和 BaoStock `adjustflag=1` 后复权序列，以 `backAdjustedClose / rawClose` 推导日因子，量化到 12 位；日期集合不一致、零/负价格或非正因子应失败。

```python
self.assertEqual(Decimal("2.000000000000"), factors[date])
with self.assertRaises(ValueError):
    derive_back_adjustment_factors(raw_rows, missing_date_rows)
```

- [ ] **Step 2: 抓取并保存带可见时间的日因子**

保留现有 `adjustflag=3` 原始行情请求，再用同一区间 `adjustflag=1` 获取后复权行情。因子写入：`source_code='BAOSTOCK'`、`version=run_version`、`revision=1`、`created_at` 为本次抓取完成时间。旧版本不更新。

- [ ] **Step 3: 写仓储缺因子 RED 测试**

发布两个含 RAW bar 的数据集：目标批次之前写入完整因子时，前复权价格连续；删去其中一天因子时，请求 `FORWARD_ADJUSTED` 发出 `missing adjustment factor`，且返回值中不存在伪造的 `FORWARD_ADJUSTED` bar；目标批次之后插入的新因子版本对旧数据集不可见。

- [ ] **Step 4: 修复仓储可见性与缺失行为**

因子查询以目标 batch 的 `published_at` 为上限，按 `(trade_date, created_at DESC, revision DESC, version DESC)` 选当时可见版本。若 `rawBars` 非空且因子数或日期集合不一致，直接报错。删除当前 `visibleFactors.isEmpty()` 时调用 `withPriceMode(FORWARD_ADJUSTED)` 的分支。

- [ ] **Step 5: 验证并提交**

```powershell
python -m unittest tools.test_baostock_bootstrap
mvn -pl market-storage-mysql -Dtest=PriceAdjustmentTest,MySqlMarketRepositoryTest test
git add tools/baostock_bootstrap.py tools/test_baostock_bootstrap.py market-storage-mysql
git commit -m "fix: build adjusted research prices from visible factors"
```

### Task 6: 历史证券状态与数据就绪门禁

**Files:**
- Create: `market-domain/src/main/java/com/example/stocks/domain/DatasetReadiness.java`
- Modify: `market-data-api/src/main/java/com/example/stocks/data/MarketDataRepository.java`
- Modify: `market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java`
- Modify: `market-storage-mysql/src/test/java/com/example/stocks/storage/MySqlMarketRepositoryTest.java`
- Modify: `tools/baostock_bootstrap.py`
- Modify: `tools/test_baostock_bootstrap.py`
- Modify: `analysis-core/src/main/java/com/example/stocks/analysis/AfterCloseAnalysisService.java`
- Modify: `analysis-core/src/test/java/com/example/stocks/analysis/AfterCloseAnalysisServiceTest.java`
- Modify: `screening-app/src/main/java/com/example/stocks/screeningapp/ScreeningController.java`
- Modify: `screening-app/src/test/java/com/example/stocks/screeningapp/ScreeningApiTest.java`

**Interfaces:**

```java
record DatasetReadiness(int tradingDayCount, long targetCount, long statusCoveredCount,
                        long historyCoveredCount, long adjustmentCoveredCount) {
    boolean ready(int requiredTradingDays, double minimumCoverage) {
        if (targetCount <= 0 || tradingDayCount < requiredTradingDays) return false;
        return (double) statusCoveredCount / targetCount >= minimumCoverage
                && (double) historyCoveredCount / targetCount >= minimumCoverage
                && (double) adjustmentCoveredCount / targetCount >= minimumCoverage;
    }
}
```

```java
Flux<Security> findTargetSecurities(LocalDate tradeDate, String datasetVersion);
Mono<DatasetReadiness> findDatasetReadiness(
        String datasetVersion, LocalDate tradeDate, int requiredBars);
```

- [ ] **Step 1: 写状态 fail-closed RED 测试**

创建三只主板证券：目标日正常、目标日 ST、目标日无状态。数据集感知查询只返回正常证券；缺失状态不能再被 `COALESCE(FALSE)` 当作安全。再发布较晚的状态 revision，旧 dataset 仍读取旧状态。

- [ ] **Step 2: 保存状态 revision 而非覆盖**

BaoStock 原始响应不再先过滤 `tradestatus!='1'`。有合法价格且 `tradestatus='1'` 的行进入 bar；所有返回行进入状态：`suspended = tradestatus!='1'`、`risk_warning = isST=='1'`、`delisted` 默认 false，`visible_at` 为抓取时间。相同状态复用旧 revision；变化状态新增 revision。

- [ ] **Step 3: 实现数据集感知的证券查询**

先取得目标 batch 截止点；用窗口函数对 `(security_id, trade_date)` 选择 `visible_at<=target.published_at` 的最新状态。内连接该状态集合，明确要求非 ST、非停牌、非退市。删除所有把缺失状态回退为 `FALSE` 的 `COALESCE` 表达式。

- [ ] **Step 4: 写数据就绪 RED 测试**

依次构造：交易日不足 300、状态覆盖 97/100、历史覆盖 97/100、复权覆盖 97/100，均断言 `ready(300,.98)==false`；四项达标时为 true。计数必须来自目标 dataset 的可见历史，不能统计全表未来数据。

- [ ] **Step 5: 实现一次 SQL 就绪快照**

`findDatasetReadiness` 返回实际计数，不返回模糊 boolean。覆盖率分母固定为目标日 `SSE/SZSE + MAIN + listed_on<=tradeDate` 的证券数；历史要求至少 `requiredBars` 根且最后一根为目标日；复权要求这些可见 bars 日期全覆盖。

- [ ] **Step 6: 在分析入口执行门禁**

`ScreeningController` 在创建 `AnalysisRun` 前调用：

```java
repository.findDatasetReadiness(batch.version(), tradeDate, analysis.config().historyBars())
    .filter(value -> value.ready(analysis.config().historyBars(), .98))
    .switchIfEmpty(Mono.error(new IllegalStateException("dataset is not ready")))
```

`AfterCloseAnalysisService` 改用 `findTargetSecurities(tradeDate, datasetVersion)`。保留单股关键数据缺失时排除，但整批门禁失败不得创建成功运行或覆盖旧结果。

- [ ] **Step 7: 验证并提交**

```powershell
mvn -pl market-domain,market-data-api,market-storage-mysql,analysis-core,screening-app -am test
python -m unittest tools.test_baostock_bootstrap
git add market-domain market-data-api market-storage-mysql analysis-core screening-app `
        tools/baostock_bootstrap.py tools/test_baostock_bootstrap.py
git commit -m "fix: fail closed on historical state and dataset readiness"
```

### Task 7: 第一阶段端到端验收与文档同步

**Files:**
- Modify: `README.md`
- Modify: `docs/USAGE.zh-CN.md`
- Modify only test/production files required by failures discovered below.

**Interfaces:**
- 从空 MySQL 到目标日研究序列的可重复闭环。

- [ ] **Step 1: 运行完整自动化验证**

```powershell
mvn clean verify
python -m unittest discover -s tools -p "test_*.py"
git diff --check
```

预期：Maven、Python 和空白检查均通过；记录实际测试数。MySQL Testcontainers 必须真实执行。若 Docker 不可用，本阶段不能宣称验收完成，应明确记录阻断。

- [ ] **Step 2: 执行空库最小闭环**

用固定 30 个交易日、2 只沪深主板测试证券完成：日历装载、证券/状态/RAW bar/因子装载、30 个日批发布、目标批次读取。断言：

1. 每只证券读取 30 根且末根等于目标日；
2. RAW 与 FORWARD_ADJUSTED 标识和值符合预期；
3. 目标日后发布 revision 2 后，旧 dataset 的逐字段结果不变；
4. 删除一个目标日状态后 readiness 失败；
5. 删除一个因子后不会把 RAW 冒充前复权价。

- [ ] **Step 3: 同步运行说明**

文档明确 BaoStock 初始化现在写入日历、状态、因子和 dataset 成员；说明 `--refresh` 只用于检查上游修订；说明本阶段输出仍标记为“研究候选”，市场四状态和 A/B 双池在后续计划实现。

- [ ] **Step 4: 检查范围并提交**

```powershell
git status --short
git diff --name-only HEAD~6..HEAD
git add README.md docs/USAGE.zh-CN.md
git commit -m "docs: document point-in-time data bootstrap"
```

预期：只包含本计划文件和每个任务明确列出的改动；现有用户未提交文件未被顺带加入提交。

## 第一阶段完成定义

- 任意目标 `PUBLISHED` dataset 能读取截至该批次发布时间的完整交易日历史。
- 旧 dataset 不读取未来 batch、未来 revision、未来状态或未来因子。
- RAW 行情不可原位修订；变化数据产生新 revision 和新 dataset。
- 前复权研究序列由可见的独立因子构造；缺因子 fail-closed。
- 目标日状态缺失不再视为安全；状态覆盖低于 98% 时不创建分析运行。
- 周末和节假日不产生伪批次，所有窗口均由数据库交易日历驱动。
- MySQL 集成测试真实执行，不以 `disabledWithoutDocker` 的静默跳过代替验收。
