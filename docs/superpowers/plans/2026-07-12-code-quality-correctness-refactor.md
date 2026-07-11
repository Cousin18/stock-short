# Short-Term Screening Quality and Correctness Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make screening and backtesting reproducible against immutable point-in-time datasets while adding a Java 21-compatible Alibaba-style build gate and narrowly scoped Hutool usage.

**Architecture:** Keep the existing Maven modules and make correctness explicit at their current boundaries: the database owns run and dataset identity, repositories expose point-in-time reads, analysis owns cross-sectional ranking, and TA4J owns one shared signal rule. Implement in independently verifiable phases so every commit leaves a working system.

**Tech Stack:** Java 21, Spring Boot 4.1.0, Reactor, Spring Data R2DBC, MySQL 8, Flyway, TA4J 0.22.6, Hutool 5.8.43, Maven Checkstyle Plugin 3.6.0, Checkstyle 13.2.0, JUnit 5, Reactor Test, Testcontainers 2.0.3, Python unittest.

## Global Constraints

- Add only `hutool-json` and `hutool-crypto` at version `5.8.43`; do not add `hutool-all`.
- Run Maven Checkstyle Plugin `3.6.0` with Checkstyle `13.2.0` during `validate`.
- Keep Java 21, Spring Boot, WebFlux, R2DBC, MySQL, and TA4J.
- Keep the embedded EastMoney Cookie unchanged.
- Do not address image leakage, authentication, public deployment, or production isolation.
- Do not add Kafka, Redis, microservices, machine learning, minute bars, or automatic order execution.
- Prefer JDK APIs over Hutool except for JSON persistence and SHA-256 configuration hashing.
- Preserve all pre-existing uncommitted work; stage only files named by the active task.
- Every behavior change follows RED-GREEN-REFACTOR and ends with an independently reviewable commit.

---

### Task 1: Java Quality Gate and Narrow Hutool Dependencies

**Files:**
- Create: `config/checkstyle/alibaba-checks.xml`
- Modify: `pom.xml`
- Modify: `market-storage-mysql/pom.xml`
- Modify: `screening-app/pom.xml`
- Modify: only Java files reported by Checkstyle
- Test: Maven reactor build

**Interfaces:**
- Consumes: existing Maven reactor.
- Produces: `mvn validate` quality gate and managed `${hutool.version}` dependency version.

- [ ] **Step 1: Add a failing build-gate assertion**

Run before editing:

```powershell
mvn -q validate
Select-String -Path pom.xml -Pattern 'maven-checkstyle-plugin' -Quiet
```

Expected: Maven may pass, but `Select-String` returns `False`, proving the gate is absent.

- [ ] **Step 2: Add dependency management and Checkstyle execution**

Add to root `pom.xml` properties and dependency management:

```xml
<hutool.version>5.8.43</hutool.version>
<checkstyle.version>13.2.0</checkstyle.version>
<maven-checkstyle-plugin.version>3.6.0</maven-checkstyle-plugin.version>
```

```xml
<dependency>
    <groupId>cn.hutool</groupId>
    <artifactId>hutool-bom</artifactId>
    <version>${hutool.version}</version>
    <type>pom</type>
    <scope>import</scope>
</dependency>
```

Add this plugin under root `<build><plugins>` so it is inherited and executed, not merely managed:

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-checkstyle-plugin</artifactId>
    <version>${maven-checkstyle-plugin.version}</version>
    <dependencies>
        <dependency>
            <groupId>com.puppycrawl.tools</groupId>
            <artifactId>checkstyle</artifactId>
            <version>${checkstyle.version}</version>
        </dependency>
    </dependencies>
    <executions>
        <execution>
            <id>alibaba-style-check</id>
            <phase>validate</phase>
            <goals><goal>check</goal></goals>
            <configuration>
                <configLocation>config/checkstyle/alibaba-checks.xml</configLocation>
                <includeTestSourceDirectory>true</includeTestSourceDirectory>
                <failOnViolation>true</failOnViolation>
                <consoleOutput>true</consoleOutput>
            </configuration>
        </execution>
    </executions>
</plugin>
```

Add `cn.hutool:hutool-json` to `market-storage-mysql/pom.xml`, and both `cn.hutool:hutool-json` and `cn.hutool:hutool-crypto` to `screening-app/pom.xml`, with no explicit child versions.

- [ ] **Step 3: Add the Java 21-compatible rule file**

Create `config/checkstyle/alibaba-checks.xml` with `Checker`, UTF-8, `LineLength` at 120, `NewlineAtEndOfFile`, and a `TreeWalker` containing `AvoidStarImport`, `UnusedImports`, `NeedBraces`, `EmptyCatchBlock`, `OneTopLevelClass`, `TypeName`, `MethodName`, `MemberName`, `LocalVariableName`, `ParameterName`, `ConstantName`, `WhitespaceAround`, `WhitespaceAfter`, `OperatorWrap`, `EqualsHashCode`, and `IllegalCatch` for `java.lang.Throwable` and `java.lang.Error`. Do not enable Javadoc coverage or legacy parser-dependent P3C rules.

- [ ] **Step 4: Run the gate and fix only reported violations**

Run:

```powershell
mvn validate -DskipTests
```

Expected: first run reports concrete violations. Fix those files without changing behavior, rerun until `BUILD SUCCESS` and zero Checkstyle violations.

- [ ] **Step 5: Verify dependency scope and commit**

Run:

```powershell
mvn -q dependency:tree -Dincludes=cn.hutool
mvn -q -DskipTests compile
```

Expected: only `hutool-json`/its required transitive modules and `hutool-crypto` appear; compile passes.

```powershell
git add pom.xml market-storage-mysql/pom.xml screening-app/pom.xml config/checkstyle/alibaba-checks.xml
git add -- $(git diff --name-only -- '*.java')
git commit -m "build: add Java quality gate and scoped Hutool modules"
```

### Task 2: Replace Hand-Written JSON and Add Canonical Strategy Hashing

**Files:**
- Delete: `market-storage-mysql/src/main/java/com/example/stocks/storage/JsonMaps.java`
- Modify: `market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java`
- Replace: `market-storage-mysql/src/test/java/com/example/stocks/storage/JsonMapsTest.java`
- Create: `screening-app/src/main/java/com/example/stocks/screeningapp/StrategyConfigCodec.java`
- Create: `screening-app/src/test/java/com/example/stocks/screeningapp/StrategyConfigCodecTest.java`

**Interfaces:**
- Consumes: `Map<String, Double>` and `AnalysisConfig`.
- Produces: `StrategyConfigCodec.snapshot(AnalysisConfig, BigDecimal): String` and `StrategyConfigCodec.hash(String): String`.

- [ ] **Step 1: Write failing JSON boundary tests**

Replace `JsonMapsTest` with repository-facing tests that assert: a `LinkedHashMap` round-trips through `saveResults`/`findResults`; malformed stored JSON emits `IllegalStateException` containing the run ID; a factor value of `NaN` is rejected before SQL execution.

Core assertions:

```java
assertEquals(Map.of("trend", 0.25D), result.factors());
assertTrue(error.getMessage().contains("runId=7"));
assertThrows(IllegalArgumentException.class,
        () -> MySqlMarketRepository.validateFactors(Map.of("trend", Double.NaN)));
```

Run:

```powershell
mvn -pl market-storage-mysql -Dtest=JsonMapsTest test
```

Expected: FAIL because repository still delegates to `JsonMaps` and exposes no finite-value validation.

- [ ] **Step 2: Replace `JsonMaps` at the repository boundary**

In `MySqlMarketRepository`, serialize with `JSONUtil.toJsonStr(factors)` and deserialize with:

```java
private static Map<String, Double> factors(String json, long runId) {
    try {
        var object = JSONUtil.parseObj(json);
        var result = new LinkedHashMap<String, Double>();
        object.forEach((key, value) -> result.put(key, Double.valueOf(value.toString())));
        validateFactors(result);
        return Map.copyOf(result);
    } catch (RuntimeException error) {
        throw new IllegalStateException("invalid factors JSON: runId=" + runId, error);
    }
}

static void validateFactors(Map<String, Double> factors) {
    factors.forEach((key, value) -> {
        if (value == null || !Double.isFinite(value)) {
            throw new IllegalArgumentException("factor must be finite: " + key);
        }
    });
}
```

Delete `JsonMaps.java`; do not create a replacement utility class.

- [ ] **Step 3: Run storage tests**

```powershell
mvn -pl market-storage-mysql test
```

Expected: PASS; invalid JSON includes repository context and non-finite factors never reach MySQL.

- [ ] **Step 4: Write failing canonical hash tests**

Create `StrategyConfigCodecTest`:

```java
@Test
void hashIsStableAndChangesWithEffectiveConfiguration() {
    var codec = new StrategyConfigCodec();
    var config = new AnalysisConfig(80, 10, 2, 100_000D);
    var first = codec.snapshot(config, new BigDecimal("30.00"));
    var same = codec.snapshot(config, new BigDecimal("30.0"));
    var changed = codec.snapshot(new AnalysisConfig(80, 20, 2, 100_000D), new BigDecimal("30"));
    assertEquals(codec.hash(first), codec.hash(same));
    assertNotEquals(codec.hash(first), codec.hash(changed));
    assertEquals(64, codec.hash(first).length());
}
```

Run `mvn -pl screening-app -Dtest=StrategyConfigCodecTest test`.

Expected: FAIL because `StrategyConfigCodec` does not exist.

- [ ] **Step 5: Implement the minimum canonical codec**

Create a package-private `StrategyConfigCodec` that builds a `TreeMap<String, Object>`, normalizes `maximumPrice` using `stripTrailingZeros().toPlainString()`, includes `historyBars`, `topN`, `parallelism`, `minimumAverageAmount`, and `strategyVersion`, serializes with `JSONUtil.toJsonStr`, and hashes UTF-8 text with `DigestUtil.sha256Hex`. Keep factor weights in `AnalysisConfig` only when Task 3 moves them there.

- [ ] **Step 6: Verify and commit**

```powershell
mvn -pl market-storage-mysql,screening-app -am test
git add market-storage-mysql screening-app
git commit -m "refactor: use Hutool JSON and canonical strategy hashes"
```

Expected: tests pass and no `JsonMaps` references remain (`rg "JsonMaps"` returns no matches).

### Task 3: Database-Owned Analysis Runs and Atomic Result Replacement

**Files:**
- Modify: `market-domain/src/main/java/com/example/stocks/domain/AnalysisRun.java`
- Create: `market-domain/src/main/java/com/example/stocks/domain/AnalysisRunStatus.java`
- Modify: `market-data-api/src/main/java/com/example/stocks/data/MarketDataRepository.java`
- Create: `market-storage-mysql/src/main/resources/db/migration/V3__analysis_run_traceability.sql`
- Modify: `market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java`
- Modify: `screening-app/src/main/java/com/example/stocks/screeningapp/ScreeningController.java`
- Modify: `analysis-core/src/main/java/com/example/stocks/analysis/AfterCloseAnalysisService.java`
- Test: matching tests in `market-storage-mysql`, `screening-app`, and `analysis-core`.

**Interfaces:**
- Produces: `Mono<AnalysisRun> createAnalysisRun(LocalDate, String, String, String, String)`.
- Produces: `Mono<Void> replaceResults(long, List<ScreeningResult>)`.
- Produces: `Mono<Void> updateAnalysisRunStatus(long, AnalysisRunStatus, String)`.

- [ ] **Step 1: Write failing repository integration tests**

Add tests proving: the returned run ID is greater than zero without caller input; a duplicate completed run fails with a conflict; replacing two prior results with one leaves exactly one row; an error message is stored when status becomes `FAILED`.

Use `StepVerifier` and direct SQL count assertions. Run:

```powershell
mvn -pl market-storage-mysql -Dtest=MySqlMarketRepositoryTest test
```

Expected: FAIL because the current insert binds `analysis_run.id` and `saveResults` only upserts.

- [ ] **Step 2: Add migration and domain status**

Migration:

```sql
ALTER TABLE analysis_run
    ADD COLUMN config_snapshot JSON NOT NULL,
    ADD COLUMN error_message VARCHAR(1000) NULL,
    ADD COLUMN completed_at DATETIME(6) NULL;
```

Create:

```java
public enum AnalysisRunStatus {
    RUNNING, COMPLETED, FAILED
}
```

Change `AnalysisRun.status` to `AnalysisRunStatus` and add `String configSnapshot`, `String errorMessage`, and `Instant completedAt`.

- [ ] **Step 3: Implement database-owned creation and transactional replacement**

Remove `saveAnalysisRun(AnalysisRun)`. Insert without the ID, obtain `LAST_INSERT_ID()` on the same connection/transaction, and map the stored row. Implement `replaceResults` as one R2DBC transaction: delete by `analysis_run_id`, validate all rows have that run ID, then batch insert the supplied list. Empty lists still delete old results. Store only the first 1000 characters of an error message.

- [ ] **Step 4: Write failing controller/service lifecycle tests**

Tests must assert `RUNNING -> COMPLETED`, `RUNNING -> FAILED`, and that `AfterCloseAnalysisService.run` receives the database-generated ID. Also assert a single-security failure records security ID and reason while other securities continue; a repository/system failure terminates the run.

Run:

```powershell
mvn -pl analysis-core,screening-app -am test
```

Expected: FAIL with old client-generated `System.currentTimeMillis()` ID and swallowed `onErrorResume`.

- [ ] **Step 5: Move weights into the immutable configuration snapshot**

Extend `AnalysisConfig` with `BigDecimal maximumPrice`, `Map<String, Double> factorWeights`, and `String strategyVersion`. Its compact constructor copies the map, rejects blank versions, rejects non-finite/non-positive weights, and requires a positive total. Add a backward-compatible four-argument constructor only to minimize existing test churn. Make `AfterCloseAnalysisService.score` consume `config.factorWeights()` instead of constructing the map per run.

- [ ] **Step 6: Wire lifecycle without swallowing system errors**

`ScreeningController` builds the canonical snapshot/hash, calls `createAnalysisRun`, passes `run.id()` to analysis, marks `COMPLETED` after replacement, and on error marks `FAILED` before re-emitting the original error. In per-security analysis, use `onErrorResume` only around the one security and log `securityId`, `tradeDate`, `datasetVersion`, and exception; count these failures in the run error summary.

- [ ] **Step 7: Verify and commit**

```powershell
mvn -pl market-storage-mysql,analysis-core,screening-app -am test
git add market-domain market-data-api market-storage-mysql analysis-core screening-app
git commit -m "fix: make analysis runs traceable and result writes atomic"
```

### Task 4: Immutable Dataset Membership and Point-in-Time Bar Reads

**Files:**
- Create: `market-storage-mysql/src/main/resources/db/migration/V4__dataset_bar_membership.sql`
- Modify: `market-domain/src/main/java/com/example/stocks/domain/DatasetBatch.java`
- Modify: `market-data-api/src/main/java/com/example/stocks/data/MarketDataSink.java`
- Modify: `market-data-api/src/main/java/com/example/stocks/data/MarketDataRepository.java`
- Modify: `market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java`
- Modify: `crawler-core/src/main/java/com/example/stocks/crawler/CrawlerPipeline.java`
- Test: `market-storage-mysql/src/test/java/com/example/stocks/storage/MySqlMarketRepositoryTest.java`
- Test: `crawler-core/src/test/java/com/example/stocks/crawler/CrawlerPipelineTest.java`

**Interfaces:**
- Produces: `Mono<DatasetBatch> publishBatch(DatasetBatch, List<DailyBar>)`.
- Produces: `Flux<DailyBar> findDailyBars(Collection<Long>, LocalDate, LocalDate, String, PriceMode)`.

- [ ] **Step 1: Write failing immutable-membership tests**

Test these cases with two revisions of the same bar: dataset `D1` returns revision 1 after revision 2 is later published in `D2`; `REJECTED` batch bars are unreadable; a failed/cancelled collection leaves no published membership; the last returned bar date must equal the requested analysis date in the analysis service.

Run storage and crawler tests; expect failures because the current query ranks all bars and merely checks that a dataset row exists.

- [ ] **Step 2: Add explicit membership schema**

Create:

```sql
CREATE TABLE dataset_bar (
    dataset_batch_id BIGINT NOT NULL,
    market_daily_bar_id BIGINT NOT NULL,
    PRIMARY KEY (dataset_batch_id, market_daily_bar_id),
    CONSTRAINT fk_dataset_bar_batch FOREIGN KEY (dataset_batch_id) REFERENCES dataset_batch(id),
    CONSTRAINT fk_dataset_bar_bar FOREIGN KEY (market_daily_bar_id) REFERENCES market_daily_bar(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE dataset_batch
    ADD COLUMN published_at DATETIME(6) NULL;
```

Do not duplicate dataset version on new bar rows; membership is the source of truth.

- [ ] **Step 3: Publish bars and membership in one transaction**

Replace `saveDailyBars` followed by `saveBatch` in `CrawlerPipeline` with `publishBatch(batch, bars)`. The repository transaction upserts raw bars, resolves their IDs by the complete unique key, inserts membership, and changes `BUILDING` to `PUBLISHED` only after validation. On validation failure, persist a `REJECTED` batch without membership.

- [ ] **Step 4: Read only explicit point-in-time membership**

Join `dataset_batch -> dataset_bar -> market_daily_bar`; require `dataset_batch.status='PUBLISHED'`, requested version, and `market_daily_bar` date range. For each `(security_id, trade_date)`, select only rows explicitly in that dataset, with deterministic source/revision ordering. Add a collection-of-security-IDs overload and keep the single-ID method as a default delegate.

- [ ] **Step 5: Enforce target-date completeness**

In `AfterCloseAnalysisService.analyze`, after sorting bars, reject the security unless `bars.getLast().tradeDate().equals(tradeDate)`. Add one focused unit test where 30 bars end one trading day early and assert no result is saved.

- [ ] **Step 6: Verify and commit**

```powershell
mvn -pl crawler-core,market-storage-mysql,analysis-core -am test
git add market-domain market-data-api market-storage-mysql crawler-core analysis-core
git commit -m "fix: bind bars to immutable published datasets"
```

### Task 5: Price Mode, Trading Calendar, and Historical Eligibility

**Files:**
- Create: `market-domain/src/main/java/com/example/stocks/domain/PriceMode.java`
- Create: `market-domain/src/main/java/com/example/stocks/domain/SecurityTradeStatus.java`
- Modify: `market-domain/src/main/java/com/example/stocks/domain/DailyBar.java`
- Create: `market-storage-mysql/src/main/resources/db/migration/V5__point_in_time_market_state.sql`
- Modify: `market-data-api/src/main/java/com/example/stocks/data/MarketDataRepository.java`
- Modify: `market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java`
- Modify: `analysis-core/src/main/java/com/example/stocks/analysis/AfterCloseAnalysisService.java`
- Modify: scheduler/history callers that currently use weekdays.
- Test: focused domain, storage, crawler scheduler, and analysis tests.

**Interfaces:**
- Produces: `enum PriceMode { RAW, FORWARD_ADJUSTED }`.
- Produces: `Mono<LocalDate> previousTradingDay(Market, LocalDate)` and `nextTradingDay`.
- Produces: `Flux<SecurityTradeStatus> findSecurityStatuses(Collection<Long>, LocalDate)`.

- [ ] **Step 1: Write failing price-continuity and calendar tests**

Create tests asserting: mixed `PriceMode` bars are rejected by `Ta4jScreeningEngine.series`; a 10-for-10 adjustment leaves adjusted prices continuous across ex-date; Friday followed by a Monday holiday resolves Tuesday as next trading day; a security marked ST or suspended only on the historical date is excluded only on that date.

- [ ] **Step 2: Add domain concepts and migration**

Add `PriceMode priceMode` to `DailyBar`, retaining a constructor that defaults ingestion to `RAW`. Migration adds `price_mode VARCHAR(24) NOT NULL DEFAULT 'RAW'` to `market_daily_bar`, includes it in uniqueness/lookup indexes, adds `delisted` to `security_status_daily`, and adds `created_at` to `adjustment_factor` so dataset creation time can cap factor visibility.

- [ ] **Step 3: Construct adjusted research bars in the repository**

For `RAW`, return stored values unchanged. For `FORWARD_ADJUSTED`, join the latest adjustment-factor version visible no later than the selected dataset's creation time and multiply OHLC by `factor / latestFactor` using `BigDecimal` with scale 4 and `HALF_UP`; volume and amount remain raw. Reject a result set containing more than one price mode.

- [ ] **Step 4: Use the trading calendar as the only date source**

Implement previous/next/range queries against `trading_calendar WHERE market=:market AND trading_day=TRUE`. Replace `weekday` and `minusDays(historyBars * 2L)` assumptions with repository-provided trading dates. If the calendar has no required date, emit an explicit error containing market and date.

- [ ] **Step 5: Apply historical security state**

Batch load `security_status_daily` for candidate IDs and `tradeDate`. Eligibility requires: listed date not after `tradeDate`, at least 120 calendar days listed, no delisting by that date, not suspended, and not risk-warning on that date. Do not consult current `security.riskWarning()` for historical replay.

- [ ] **Step 6: Verify and commit**

```powershell
mvn -pl market-domain,market-storage-mysql,crawler-core,analysis-core,ta4j-adapter -am test
git add market-domain market-data-api market-storage-mysql crawler-core analysis-core ta4j-adapter crawler-app
git commit -m "fix: use point-in-time prices calendar and security state"
```

### Task 6: Shared Screening Rule and Cross-Sectional Historical Replay

**Files:**
- Create: `ta4j-adapter/src/main/java/com/example/stocks/ta4j/ScreeningRules.java`
- Modify: `ta4j-adapter/src/main/java/com/example/stocks/ta4j/Ta4jScreeningEngine.java`
- Create: `analysis-core/src/main/java/com/example/stocks/analysis/HistoricalReplayService.java`
- Modify: `screening-app/src/main/java/com/example/stocks/screeningapp/BacktestController.java`
- Test: `ta4j-adapter/src/test/java/com/example/stocks/ta4j/Ta4jScreeningEngineTest.java`
- Create: `analysis-core/src/test/java/com/example/stocks/analysis/HistoricalReplayServiceTest.java`
- Modify: `screening-app/src/test/java/com/example/stocks/screeningapp/BacktestApiTest.java`

**Interfaces:**
- Produces: `ScreeningSignal Ta4jScreeningEngine.analyze(List<DailyBar>)` as the sole entry decision.
- Produces: `Mono<PortfolioBacktestResult> HistoricalReplayService.run(LocalDate, LocalDate, String)`.

- [ ] **Step 1: Write a failing production/backtest parity test**

For the same 30-bar sequence, assert the final-day entry decision returned by historical replay equals `engine.analyze(bars).candidate()`. Add a two-security replay fixture where only the higher cross-sectional score is selected with `topN=1`.

Expected: FAIL because `backtestTrendStrategy` uses ROC5/MA rules different from production and only one security is replayed.

- [ ] **Step 2: Extract one concrete rule object, not an abstraction hierarchy**

Create final `ScreeningRules` with one package-private `Rule entryRule(BarSeries)` and one `Rule exitRule(BarSeries)`. Build entry from the same close>SMA10, positive trend/momentum, volume ratio, daily-change, and MA20-bias conditions used by `analyze`. Make `analyze` and TA4J backtest call this exact object. Delete the duplicate entry construction in `backtestTrendStrategy`.

- [ ] **Step 3: Replay the real daily selection pipeline**

`HistoricalReplayService` iterates repository trading dates, calls the same `AfterCloseAnalysisService` candidate calculation for each date without persistence, applies cross-sectional percentile scoring and stable ordering (`score DESC`, then `securityId ASC`), takes `topN`, and submits orders for the repository's next trading day. Do not add a generic event framework.

- [ ] **Step 4: Change the backtest endpoint to portfolio replay**

Accept `from`, `to`, and optional dataset version; resolve the published dataset when absent. Keep `execution-check` only as a test-oriented mode if existing API tests require it. Return 400 for invalid ranges, 409 for missing/incomplete published datasets, and 500 for repository failures through `ApiErrorHandler` with request ID.

- [ ] **Step 5: Verify and commit**

```powershell
mvn -pl ta4j-adapter,analysis-core,screening-app -am test
git add ta4j-adapter analysis-core screening-app
git commit -m "fix: replay the shared cross-sectional screening strategy"
```

### Task 7: Tradability, T+1, Fees, and One Net-Value Ledger

**Files:**
- Create: `analysis-core/src/main/java/com/example/stocks/analysis/TradingRules.java`
- Create: `analysis-core/src/main/java/com/example/stocks/analysis/PortfolioLedger.java`
- Create: `analysis-core/src/main/java/com/example/stocks/analysis/PortfolioBacktestResult.java`
- Modify: `analysis-core/src/main/java/com/example/stocks/analysis/HistoricalReplayService.java`
- Test: `analysis-core/src/test/java/com/example/stocks/analysis/PortfolioLedgerTest.java`
- Modify: `analysis-core/src/test/java/com/example/stocks/analysis/HistoricalReplayServiceTest.java`

**Interfaces:**
- Produces: immutable effective-dated `TradingRules` containing commission rate, minimum commission, stamp duty, transfer fee, slippage, and price-limit policy.
- Produces: `PortfolioLedger.buy`, `sell`, `markToMarket`, and `result`.

- [ ] **Step 1: Write one parameterized ledger test covering money-path branches**

Assert: same-day sell is rejected; suspended/zero-volume orders are rejected; one-price limit-up buy and limit-down sell are rejected; commission minimum and effective-dated stamp duty are applied; open positions are valued at final close; maximum drawdown comes from daily net value, including intraday open-position losses.

Use exact `BigDecimal` expectations and a fixed initial cash amount. Expected: FAIL because no portfolio ledger exists.

- [ ] **Step 2: Implement the smallest cash/position ledger**

Use `BigDecimal` for cash, quantity, fees, and market value. Store positions in `Map<Long, PositionLot>` with acquisition trade date. `buy` and `sell` return a small `OrderResult(filled, reason, fees)`; they do not throw for ordinary non-tradability. Reject non-finite or non-positive prices at the boundary. Compute every daily net value as cash plus marked positions.

- [ ] **Step 3: Add effective-dated rules as data, not conditionals**

`TradingRules` is a record with `LocalDate effectiveFrom` and fee/limit fields. Historical replay chooses the latest rule whose effective date is not after the order date. Seed only the currently supported rule versions in `HistoricalReplayService`; add a database table only when rules must be editable outside a deployment.

- [ ] **Step 4: Derive all metrics from the ledger**

`PortfolioBacktestResult` exposes net total return, maximum drawdown, win rate, average holding trading days, total fees, rejected order count/rate, and daily equity points. Remove metric calculations based on multiplying gross per-position returns.

- [ ] **Step 5: Verify and commit**

```powershell
mvn -pl analysis-core,screening-app -am test
git add analysis-core screening-app
git commit -m "fix: calculate backtests from a tradable net-value ledger"
```

### Task 8: Bounded Batch I/O and Full Acceptance

**Files:**
- Modify: `market-storage-mysql/src/main/java/com/example/stocks/storage/MySqlMarketRepository.java`
- Modify: `crawler-core/src/main/java/com/example/stocks/crawler/CsvBootstrapMarketDataSource.java`
- Modify: corresponding storage and crawler tests.
- Modify: Python importer only if its existing tests expose a regression.

**Interfaces:**
- Consumes: collection-based repository methods from Task 4.
- Produces: bounded batches of at most 500 securities/bars per SQL operation and streaming CSV reads.

- [ ] **Step 1: Write failing bounded-I/O checks**

Wrap `DatabaseClient` or use a statement counter in the MySQL integration test. For 1,001 bars assert no more than three write batches; for 1,001 security IDs assert no more than three history query chunks. Add a CSV test with a reader that fails if `readAllLines` is invoked and verify rows are emitted incrementally.

- [ ] **Step 2: Implement fixed-size chunking without a new framework**

Use Reactor `buffer(500)` for writes and `Flux.fromIterable(ids).buffer(500)` for reads. Use R2DBC statement batching where the driver supports it; otherwise execute one prepared statement per 500-item transaction and document the measured statement count in the test. Replace `Files.readAllLines` with `Files.lines(path)` inside `Flux.using`, ensuring the stream closes on completion/error/cancellation.

- [ ] **Step 3: Run the complete verification matrix**

```powershell
mvn verify
python -m unittest discover -s tools -p "test_*.py"
rg -n "hutool-all|JsonMaps|Files\.readAllLines|System\.currentTimeMillis\(\).*run|onErrorResume\([^)]*Mono\.empty" .
git diff --check
```

Expected: Maven and Python tests pass; forbidden-pattern search returns no matches in production code; diff check reports no whitespace errors. If Docker is unavailable, MySQL tests must fail or explicitly report `NOT RUN: Docker unavailable` in the handoff—never silently pass via assumption/disabled annotation.

- [ ] **Step 4: Run reproducibility acceptance fixtures**

Using the integration fixture, run identical dataset/strategy/config twice and compare ordered results byte-for-byte; publish a later bar revision and verify the old dataset result remains unchanged; replay one historical date and compare its candidate IDs/ranks with production screening for that date; reconcile return, drawdown, win rate, and fees against the ledger's daily equity rows.

- [ ] **Step 5: Commit the performance closeout**

```powershell
git add market-storage-mysql crawler-core tools
git commit -m "perf: bound market data reads and writes"
```

### Task 9: Final Review and Handoff

**Files:**
- Modify only files required by failures found during final verification.

**Interfaces:**
- Produces: a clean, reproducible verification report; no new runtime API.

- [ ] **Step 1: Inspect scope**

```powershell
git status --short
git log --oneline --decorate -10
git diff HEAD~8..HEAD --stat
```

Expected: commits correspond to Tasks 1-8, and unrelated user files are neither staged nor committed.

- [ ] **Step 2: Run final verification from the reactor root**

```powershell
mvn clean verify
python -m unittest discover -s tools -p "test_*.py"
```

Expected: all executable checks pass; record exact test counts and any explicitly unexecuted Docker check.

- [ ] **Step 3: Review against global constraints**

Confirm the embedded Cookie text is byte-for-byte unchanged, only scoped Hutool modules are present, no excluded infrastructure was added, and each repository point-in-time query is constrained by explicit dataset membership and publication status.

- [ ] **Step 4: Route any failure back to its owning task**

If final verification finds a defect, return to the task that introduced that behavior, add the smallest reproducing test, fix it, rerun that task's command, and amend that task's commit. If verification is clean, do not create an empty catch-all commit.
