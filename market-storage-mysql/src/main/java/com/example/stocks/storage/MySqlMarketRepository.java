package com.example.stocks.storage;

import cn.hutool.json.JSONUtil;
import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.AnalysisRun;
import com.example.stocks.domain.AnalysisRunStatus;
import com.example.stocks.domain.BatchStatus;
import com.example.stocks.domain.Board;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.DatasetBatch;
import com.example.stocks.domain.Market;
import com.example.stocks.domain.PriceMode;
import com.example.stocks.domain.ScreeningResult;
import com.example.stocks.domain.Security;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.math.RoundingMode;

public final class MySqlMarketRepository implements MarketDataRepository {
    private static final int BATCH_SIZE = 500;
    private final DatabaseClient db;
    private final TransactionalOperator transactions;

    public MySqlMarketRepository(DatabaseClient db) {
        this(db, null);
    }

    public MySqlMarketRepository(DatabaseClient db, TransactionalOperator transactions) {
        this.db = db;
        this.transactions = transactions;
    }

    @Override
    public Mono<Void> saveSecurities(Flux<Security> securities) {
        return securities.buffer(BATCH_SIZE).concatMap(this::saveSecurityBatch).then();
    }

    @Override
    public Mono<Void> saveDailyBars(Flux<DailyBar> bars) {
        return bars.buffer(BATCH_SIZE).concatMap(this::saveBarBatch).then();
    }

    private Flux<Long> saveSecurityBatch(java.util.List<Security> securities) {
        return db.inConnectionMany(connection -> {
            var statement = connection.createStatement("""
                    INSERT INTO security(id,symbol,name,market,board,risk_warning,listed,listed_on)
                    VALUES(?,?,?,?,?,?,?,?)
                    ON DUPLICATE KEY UPDATE name=VALUES(name),board=VALUES(board),
                      risk_warning=VALUES(risk_warning),listed=VALUES(listed)
                    """);
            for (int index = 0; index < securities.size(); index++) {
                var security = securities.get(index);
                statement.bind(0, security.id()).bind(1, security.symbol()).bind(2, security.name())
                        .bind(3, security.market().name()).bind(4, security.board().name())
                        .bind(5, security.riskWarning()).bind(6, security.listed()).bind(7, security.listedOn());
                if (index + 1 < securities.size()) statement.add();
            }
            return Flux.from(statement.execute()).flatMap(result -> result.getRowsUpdated());
        });
    }

    private Flux<Long> saveBarBatch(java.util.List<DailyBar> bars) {
        return db.inConnectionMany(connection -> {
            var statement = connection.createStatement("""
                    INSERT INTO market_daily_bar(
                      security_id,trade_date,open_price,high_price,low_price,close_price,volume,amount,source_code,
                      revision,turnover_rate,total_market_cap,circulating_market_cap,price_mode)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    ON DUPLICATE KEY UPDATE amount=VALUES(amount),
                      turnover_rate=COALESCE(VALUES(turnover_rate),turnover_rate),
                      total_market_cap=COALESCE(VALUES(total_market_cap),total_market_cap),
                      circulating_market_cap=COALESCE(VALUES(circulating_market_cap),circulating_market_cap)
                    """);
            for (int index = 0; index < bars.size(); index++) {
                bindBar(statement, bars.get(index));
                if (index + 1 < bars.size()) statement.add();
            }
            return Flux.from(statement.execute()).flatMap(result -> result.getRowsUpdated());
        });
    }

    private static void bindBar(io.r2dbc.spi.Statement statement, DailyBar bar) {
        statement.bind(0, bar.securityId()).bind(1, bar.tradeDate()).bind(2, bar.open())
                .bind(3, bar.high()).bind(4, bar.low()).bind(5, bar.close()).bind(6, bar.volume())
                .bind(7, bar.amount()).bind(8, bar.sourceCode()).bind(9, bar.revision());
        bindNullable(statement, 10, bar.turnoverRate());
        bindNullable(statement, 11, bar.totalMarketCap());
        bindNullable(statement, 12, bar.circulatingMarketCap());
        statement.bind(13, bar.priceMode().name());
    }

    private static void bindNullable(io.r2dbc.spi.Statement statement, int index, java.math.BigDecimal value) {
        if (value == null) statement.bindNull(index, java.math.BigDecimal.class);
        else statement.bind(index, value);
    }

    @Override
    public Mono<DatasetBatch> saveBatch(DatasetBatch b) {
        return db.sql("""
                INSERT INTO dataset_batch(dataset_version,trade_date,status,expected_count,actual_count,created_at)
                VALUES(:version,:date,:status,:expected,:actual,:created)
                ON DUPLICATE KEY UPDATE status=VALUES(status),actual_count=VALUES(actual_count)
                """).bind("version", b.version()).bind("date", b.tradeDate()).bind("status", b.status().name())
                .bind("expected", b.expectedCount()).bind("actual", b.actualCount()).bind("created", local(b.createdAt()))
                .fetch().rowsUpdated().thenReturn(b);
    }

    @Override
    public Mono<DatasetBatch> publishBatch(DatasetBatch batch, java.util.List<DailyBar> bars) {
        if (batch.status() != BatchStatus.PUBLISHED) {
            return saveBatch(batch);
        }
        var publication = db.sql("""
                INSERT INTO dataset_batch(
                  dataset_version,trade_date,status,expected_count,actual_count,created_at,published_at)
                VALUES(:version,:date,:status,:expected,:actual,:created,:published)
                ON DUPLICATE KEY UPDATE status=VALUES(status),actual_count=VALUES(actual_count),
                  published_at=VALUES(published_at)
                """).bind("version", batch.version()).bind("date", batch.tradeDate())
                .bind("status", batch.status().name()).bind("expected", batch.expectedCount())
                .bind("actual", batch.actualCount()).bind("created", local(batch.createdAt()))
                .bind("published", local(java.time.Instant.now())).fetch().rowsUpdated()
                .then(db.sql("SELECT id FROM dataset_batch WHERE dataset_version=:version")
                        .bind("version", batch.version()).map((row, metadata) -> row.get("id", Long.class)).one())
                .flatMap(batchId -> linkBars(batchId, bars)
                        .then(Mono.just(new DatasetBatch(batchId, batch.version(), batch.tradeDate(), batch.status(),
                                batch.expectedCount(), batch.actualCount(), batch.createdAt()))));
        return transactions == null ? publication : transactions.transactional(publication);
    }

    private Mono<Void> linkBars(long batchId, java.util.List<DailyBar> bars) {
        return Flux.fromIterable(bars).buffer(BATCH_SIZE).concatMap(batch -> db.inConnectionMany(connection -> {
            var statement = connection.createStatement("""
                    INSERT IGNORE INTO dataset_bar(dataset_batch_id,market_daily_bar_id)
                    SELECT ?,id FROM market_daily_bar
                    WHERE security_id=? AND trade_date=? AND source_code=? AND revision=? AND price_mode=?
                    """);
            for (int index = 0; index < batch.size(); index++) {
                var bar = batch.get(index);
                statement.bind(0, batchId).bind(1, bar.securityId()).bind(2, bar.tradeDate())
                        .bind(3, bar.sourceCode()).bind(4, bar.revision()).bind(5, bar.priceMode().name());
                if (index + 1 < batch.size()) statement.add();
            }
            return Flux.from(statement.execute()).flatMap(result -> result.getRowsUpdated());
        })).then(db.sql("SELECT COUNT(*) count FROM dataset_bar WHERE dataset_batch_id=:batch")
                .bind("batch", batchId).map((row, metadata) -> row.get("count", Long.class)).one())
                .filter(count -> count == bars.size())
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "published bar membership is incomplete: datasetBatchId=" + batchId)))
                .then();
    }

    @Override
    public Flux<Security> findTargetSecurities() {
        return db.sql("SELECT * FROM security WHERE board='MAIN' AND market IN ('SSE','SZSE') AND listed=TRUE AND risk_warning=FALSE")
                .map((row, meta) -> new Security(row.get("id", Long.class), row.get("symbol", String.class),
                        row.get("name", String.class), Market.valueOf(row.get("market", String.class)),
                        Board.valueOf(row.get("board", String.class)), databaseBoolean(row.get("risk_warning", Byte.class)),
                        databaseBoolean(row.get("listed", Byte.class)), row.get("listed_on", LocalDate.class))).all();
    }

    @Override
    public Flux<Security> findTargetSecurities(LocalDate tradeDate) {
        return db.sql("""
                SELECT s.*,COALESCE(st.risk_warning,FALSE) historical_risk,
                       COALESCE(st.suspended,FALSE) suspended,COALESCE(st.delisted,FALSE) delisted
                FROM security s
                LEFT JOIN security_status_daily st ON st.security_id=s.id AND st.trade_date=:date
                WHERE s.board='MAIN' AND s.market IN ('SSE','SZSE') AND s.listed_on<=:date
                  AND COALESCE(st.risk_warning,FALSE)=FALSE
                  AND COALESCE(st.suspended,FALSE)=FALSE
                  AND COALESCE(st.delisted,FALSE)=FALSE
                """).bind("date", tradeDate)
                .map((row, metadata) -> new Security(row.get("id", Long.class), row.get("symbol", String.class),
                        row.get("name", String.class), Market.valueOf(row.get("market", String.class)),
                        Board.valueOf(row.get("board", String.class)),
                        databaseBoolean(row.get("historical_risk", Byte.class)), true,
                        row.get("listed_on", LocalDate.class))).all();
    }

    @Override
    public Flux<LocalDate> findTradingDays(Market market, LocalDate from, LocalDate to) {
        return db.sql("""
                SELECT trade_date FROM trading_calendar
                WHERE market=:market AND trading_day=TRUE AND trade_date BETWEEN :from AND :to
                ORDER BY trade_date
                """).bind("market", market.name()).bind("from", from).bind("to", to)
                .map((row, metadata) -> row.get("trade_date", LocalDate.class)).all();
    }

    @Override
    public Flux<LocalDate> findTradingDaysEndingAt(Market market, LocalDate tradeDate, int count) {
        return db.sql("""
                SELECT trade_date FROM (
                    SELECT trade_date FROM trading_calendar
                    WHERE market=:market AND trading_day=TRUE AND trade_date<=:date
                    ORDER BY trade_date DESC LIMIT :count
                ) days ORDER BY trade_date
                """).bind("market", market.name()).bind("date", tradeDate).bind("count", count)
                .map((row, metadata) -> row.get("trade_date", LocalDate.class)).all();
    }

    @Override
    public Mono<Boolean> isTradingDay(Market market, LocalDate tradeDate) {
        return db.sql("""
                SELECT COUNT(*) count FROM trading_calendar
                WHERE market=:market AND trade_date=:date AND trading_day=TRUE
                """).bind("market", market.name()).bind("date", tradeDate)
                .map((row, metadata) -> row.get("count", Long.class) > 0).one();
    }

    @Override
    public Flux<DailyBar> findDailyBars(long securityId, LocalDate from, LocalDate to, String datasetVersion) {
        return findRawDailyBars(securityId, from, to, datasetVersion);
    }

    @Override
    public Flux<DailyBar> findDailyBars(long securityId, LocalDate from, LocalDate to,
                                        String datasetVersion, PriceMode priceMode) {
        if (priceMode == PriceMode.RAW) {
            return findRawDailyBars(securityId, from, to, datasetVersion);
        }
        var bars = findRawDailyBars(securityId, from, to, datasetVersion).collectList();
        var factors = db.sql("""
                WITH ranked AS (
                    SELECT af.trade_date,af.factor,
                           ROW_NUMBER() OVER (PARTITION BY af.trade_date ORDER BY af.created_at DESC,af.version DESC) rn
                    FROM adjustment_factor af
                    JOIN dataset_batch d ON d.dataset_version=:version
                    WHERE af.security_id=:sid AND af.trade_date BETWEEN :from AND :to
                      AND af.created_at<=d.created_at
                )
                SELECT trade_date,factor FROM ranked WHERE rn=1 ORDER BY trade_date
                """).bind("version", datasetVersion).bind("sid", securityId).bind("from", from).bind("to", to)
                .map((row, metadata) -> Map.entry(row.get("trade_date", LocalDate.class),
                        row.get("factor", java.math.BigDecimal.class))).all().collectMap(Map.Entry::getKey, Map.Entry::getValue);
        return Mono.zip(bars, factors).flatMapMany(tuple -> {
            var rawBars = tuple.getT1();
            var visibleFactors = tuple.getT2();
            if (visibleFactors.isEmpty()) {
                return Flux.fromIterable(rawBars).map(bar -> bar.withPriceMode(PriceMode.FORWARD_ADJUSTED));
            }
            var latestFactor = visibleFactors.entrySet().stream().max(Map.Entry.comparingByKey())
                    .orElseThrow().getValue();
            return Flux.fromIterable(rawBars).map(bar -> {
                var factor = visibleFactors.get(bar.tradeDate());
                if (factor == null) {
                    throw new IllegalStateException("missing adjustment factor: securityId=" + securityId
                            + ", tradeDate=" + bar.tradeDate() + ", dataset=" + datasetVersion);
                }
                return adjust(bar, factor, latestFactor);
            });
        });
    }

    static DailyBar adjust(DailyBar bar, java.math.BigDecimal factor, java.math.BigDecimal latestFactor) {
        if (factor.signum() <= 0 || latestFactor.signum() <= 0) {
            throw new IllegalArgumentException("adjustment factors must be positive");
        }
        var ratio = factor.divide(latestFactor, 12, RoundingMode.HALF_UP);
        return new DailyBar(bar.securityId(), bar.tradeDate(), adjusted(bar.open(), ratio),
                adjusted(bar.high(), ratio), adjusted(bar.low(), ratio), adjusted(bar.close(), ratio),
                bar.volume(), bar.amount(), bar.sourceCode(), bar.revision(), bar.turnoverRate(),
                bar.totalMarketCap(), bar.circulatingMarketCap(), PriceMode.FORWARD_ADJUSTED);
    }

    private static java.math.BigDecimal adjusted(java.math.BigDecimal price, java.math.BigDecimal ratio) {
        return price.multiply(ratio).setScale(4, RoundingMode.HALF_UP);
    }

    private Flux<DailyBar> findRawDailyBars(long securityId, LocalDate from, LocalDate to, String datasetVersion) {
        return db.sql("""
                WITH members AS (
                    SELECT b.*
                    FROM dataset_batch d
                    JOIN dataset_bar x ON x.dataset_batch_id=d.id
                    JOIN market_daily_bar b ON b.id=x.market_daily_bar_id
                    WHERE d.dataset_version=:version AND d.status='PUBLISHED'
                      AND b.security_id=:sid AND b.trade_date BETWEEN :from AND :to
                ), ranked AS (
                    SELECT b.*, ROW_NUMBER() OVER (PARTITION BY b.security_id,b.trade_date ORDER BY
                        CASE b.source_code WHEN 'BAOSTOCK' THEN 0 WHEN 'TENCENT' THEN 1 WHEN 'EASTMONEY' THEN 2 ELSE 3 END,
                        b.revision DESC) rn
                    FROM members b
                ), risk AS (
                    SELECT security_id,trade_date,MAX(turnover_rate) turnover_rate,
                           MAX(total_market_cap) total_market_cap,MAX(circulating_market_cap) circulating_market_cap
                    FROM members
                    GROUP BY security_id,trade_date
                )
                SELECT b.id,b.security_id,b.trade_date,b.open_price,b.high_price,b.low_price,b.close_price,b.volume,b.amount,
                       b.source_code,b.revision,b.dataset_version,b.quality_status,
                       COALESCE(b.turnover_rate,r.turnover_rate) turnover_rate,
                       COALESCE(b.total_market_cap,r.total_market_cap) total_market_cap,
                       COALESCE(b.circulating_market_cap,r.circulating_market_cap) circulating_market_cap
                FROM ranked b
                LEFT JOIN risk r ON r.security_id=b.security_id AND r.trade_date=b.trade_date
                WHERE b.rn=1 ORDER BY b.trade_date
                """).bind("version", datasetVersion).bind("sid", securityId).bind("from", from).bind("to", to)
                .map((r, m) -> new DailyBar(r.get("security_id", Long.class), r.get("trade_date", LocalDate.class),
                        r.get("open_price", java.math.BigDecimal.class), r.get("high_price", java.math.BigDecimal.class),
                        r.get("low_price", java.math.BigDecimal.class), r.get("close_price", java.math.BigDecimal.class),
                        r.get("volume", Long.class), r.get("amount", java.math.BigDecimal.class),
                        r.get("source_code", String.class), r.get("revision", Integer.class),
                        r.get("turnover_rate", java.math.BigDecimal.class), r.get("total_market_cap", java.math.BigDecimal.class),
                        r.get("circulating_market_cap", java.math.BigDecimal.class), PriceMode.RAW)).all();
    }

    @Override
    public Mono<DatasetBatch> findPublishedBatch(LocalDate tradeDate) {
        return db.sql("SELECT * FROM dataset_batch WHERE trade_date=:date AND status='PUBLISHED' ORDER BY id DESC LIMIT 1")
                .bind("date", tradeDate).map((r, m) -> new DatasetBatch(r.get("id", Long.class),
                        r.get("dataset_version", String.class), r.get("trade_date", LocalDate.class),
                        BatchStatus.valueOf(r.get("status", String.class)), r.get("expected_count", Integer.class),
                r.get("actual_count", Integer.class), instant(r.get("created_at", LocalDateTime.class)))).one();
    }

    @Override
    public Mono<LocalDate> findLatestPublishedTradeDate() {
        return db.sql("SELECT trade_date FROM dataset_batch WHERE status='PUBLISHED' ORDER BY trade_date DESC LIMIT 1")
                .map((row, meta) -> row.get("trade_date", LocalDate.class)).one();
    }

    @Override
    public Mono<Boolean> hasSufficientHistory(LocalDate tradeDate, int minimumBars, double minimumCoverage) {
        return db.sql("""
                SELECT totals.target_count, covered.covered_count
                FROM (SELECT COUNT(*) target_count FROM security
                      WHERE board='MAIN' AND market IN ('SSE','SZSE') AND listed=TRUE AND risk_warning=FALSE) totals
                CROSS JOIN (SELECT COUNT(*) covered_count FROM (
                    SELECT b.security_id FROM market_daily_bar b JOIN security s ON s.id=b.security_id
                    WHERE b.trade_date<=:date AND s.board='MAIN' AND s.market IN ('SSE','SZSE')
                      AND s.listed=TRUE AND s.risk_warning=FALSE
                    GROUP BY b.security_id HAVING COUNT(DISTINCT b.trade_date)>=:bars
                ) histories) covered
                """).bind("date", tradeDate).bind("bars", minimumBars)
                .map((row, meta) -> sufficientHistory(row.get("target_count", Long.class),
                        row.get("covered_count", Long.class), minimumCoverage)).one();
    }

    static boolean sufficientHistory(long targetCount, long coveredCount, double minimumCoverage) {
        return targetCount > 0 && (double) coveredCount / targetCount >= minimumCoverage;
    }

    static boolean databaseBoolean(Number value) { return value != null && value.intValue() != 0; }

    @Override
    public Mono<Void> saveResults(Flux<ScreeningResult> results) {
        return insertResults(results);
    }

    @Override
    public Mono<Void> replaceResults(long runId, java.util.List<ScreeningResult> results) {
        if (results.stream().anyMatch(result -> result.runId() != runId)) {
            return Mono.error(new IllegalArgumentException("result run ID mismatch"));
        }
        var replacement = db.sql("DELETE FROM screening_result WHERE analysis_run_id=:run")
                .bind("run", runId).fetch().rowsUpdated()
                .then(insertResults(Flux.fromIterable(results)));
        return transactions == null ? replacement : transactions.transactional(replacement);
    }

    private Mono<Void> insertResults(Flux<ScreeningResult> results) {
        return results.concatMap(r -> db.sql("""
                INSERT INTO screening_result(analysis_run_id,security_id,symbol,name,score,rank_no,factors_json,reasons)
                VALUES(:run,:sid,:symbol,:name,:score,:rank,:factors,:reasons)
                ON DUPLICATE KEY UPDATE score=VALUES(score),rank_no=VALUES(rank_no),factors_json=VALUES(factors_json),reasons=VALUES(reasons)
                """).bind("run", r.runId()).bind("sid", r.securityId()).bind("symbol", r.symbol()).bind("name", r.name())
                .bind("score", r.score()).bind("rank", r.rank()).bind("factors", writeFactors(r.factors()))
                .bind("reasons", r.reasons()).fetch().rowsUpdated()).then();
    }

    @Override
    public Flux<ScreeningResult> findResults(long runId) {
        return db.sql("SELECT * FROM screening_result WHERE analysis_run_id=:run ORDER BY rank_no").bind("run", runId)
                .map((r, m) -> new ScreeningResult(runId, r.get("security_id", Long.class), r.get("symbol", String.class),
                        r.get("name", String.class), r.get("score", java.math.BigDecimal.class).doubleValue(),
                        r.get("rank_no", Integer.class), readFactors(r.get("factors_json", String.class), runId),
                        r.get("reasons", String.class))).all();
    }

    @Override
    public Mono<AnalysisRun> createAnalysisRun(LocalDate tradeDate, String datasetVersion,
                                               String strategyVersion, String configHash,
                                               String configSnapshot) {
        var createdAt = java.time.Instant.now();
        return db.sql("SELECT UUID_SHORT() AS id")
                .map((row, metadata) -> row.get("id", Long.class)).one()
                .flatMap(id -> db.sql("""
                        INSERT INTO analysis_run(
                          id,trade_date,dataset_version,strategy_version,config_hash,config_snapshot,status,created_at)
                        VALUES(:id,:date,:dataset,:strategy,:hash,:snapshot,:status,:created)
                        """).bind("id", id).bind("date", tradeDate).bind("dataset", datasetVersion)
                        .bind("strategy", strategyVersion).bind("hash", configHash)
                        .bind("snapshot", configSnapshot).bind("status", AnalysisRunStatus.RUNNING.name())
                        .bind("created", local(createdAt)).fetch().rowsUpdated()
                        .thenReturn(new AnalysisRun(id, tradeDate, datasetVersion, strategyVersion, configHash,
                                configSnapshot, AnalysisRunStatus.RUNNING, null, createdAt, null)));
    }

    @Override
    public Mono<Void> updateAnalysisRunStatus(long runId, AnalysisRunStatus status, String errorMessage) {
        var spec = db.sql("""
                UPDATE analysis_run SET status=:status,error_message=:error,
                  completed_at=CASE WHEN :status='RUNNING' THEN NULL ELSE UTC_TIMESTAMP(6) END
                WHERE id=:id
                """).bind("status", status.name()).bind("id", runId);
        spec = errorMessage == null ? spec.bindNull("error", String.class)
                : spec.bind("error", errorMessage.substring(0, Math.min(1000, errorMessage.length())));
        return spec.fetch().rowsUpdated().then();
    }

    static String writeFactors(Map<String, Double> factors) {
        validateFactors(factors);
        return JSONUtil.toJsonStr(factors);
    }

    static Map<String, Double> readFactors(String json, long runId) {
        try {
            var result = new LinkedHashMap<String, Double>();
            JSONUtil.parseObj(json).forEach((key, value) -> result.put(key, Double.valueOf(value.toString())));
            validateFactors(result);
            return result;
        } catch (RuntimeException error) {
            throw new IllegalStateException("invalid factors JSON: runId=" + runId, error);
        }
    }

    private static void validateFactors(Map<String, Double> factors) {
        factors.forEach((key, value) -> {
            if (value == null || !Double.isFinite(value)) {
                throw new IllegalArgumentException("factor must be finite: " + key);
            }
        });
    }

    private static LocalDateTime local(java.time.Instant value) { return LocalDateTime.ofInstant(value, ZoneOffset.UTC); }
    private static java.time.Instant instant(LocalDateTime value) { return value.toInstant(ZoneOffset.UTC); }
    private static DatabaseClient.GenericExecuteSpec nullable(DatabaseClient.GenericExecuteSpec spec, String name, Object value) {
        return value == null ? spec.bindNull(name, java.math.BigDecimal.class) : spec.bind(name, value);
    }
}
