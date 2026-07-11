package com.example.stocks.storage;

import com.example.stocks.data.MarketDataRepository;
import com.example.stocks.domain.*;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

public final class MySqlMarketRepository implements MarketDataRepository {
    private final DatabaseClient db;

    public MySqlMarketRepository(DatabaseClient db) {
        this.db = db;
    }

    @Override
    public Mono<Void> saveSecurities(Flux<Security> securities) {
        return securities.concatMap(s -> db.sql("""
                INSERT INTO security(id,symbol,name,market,board,risk_warning,listed,listed_on)
                VALUES(:id,:symbol,:name,:market,:board,:risk,:listed,:listedOn)
                ON DUPLICATE KEY UPDATE name=VALUES(name),board=VALUES(board),risk_warning=VALUES(risk_warning),listed=VALUES(listed)
                """).bind("id", s.id()).bind("symbol", s.symbol()).bind("name", s.name())
                .bind("market", s.market().name()).bind("board", s.board().name()).bind("risk", s.riskWarning())
                .bind("listed", s.listed()).bind("listedOn", s.listedOn()).fetch().rowsUpdated()).then();
    }

    @Override
    public Mono<Void> saveDailyBars(Flux<DailyBar> bars) {
        return bars.concatMap(b -> db.sql("""
                INSERT INTO market_daily_bar(security_id,trade_date,open_price,high_price,low_price,close_price,volume,amount,source_code,revision)
                VALUES(:sid,:date,:open,:high,:low,:close,:volume,:amount,:source,:revision)
                ON DUPLICATE KEY UPDATE amount=VALUES(amount)
                """).bind("sid", b.securityId()).bind("date", b.tradeDate()).bind("open", b.open())
                .bind("high", b.high()).bind("low", b.low()).bind("close", b.close()).bind("volume", b.volume())
                .bind("amount", b.amount()).bind("source", b.sourceCode()).bind("revision", b.revision())
                .fetch().rowsUpdated()).then();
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
    public Flux<Security> findTargetSecurities() {
        return db.sql("SELECT * FROM security WHERE board='MAIN' AND market IN ('SSE','SZSE') AND listed=TRUE AND risk_warning=FALSE")
                .map((row, meta) -> new Security(row.get("id", Long.class), row.get("symbol", String.class),
                        row.get("name", String.class), Market.valueOf(row.get("market", String.class)),
                        Board.valueOf(row.get("board", String.class)), databaseBoolean(row.get("risk_warning", Byte.class)),
                        databaseBoolean(row.get("listed", Byte.class)), row.get("listed_on", LocalDate.class))).all();
    }

    @Override
    public Flux<DailyBar> findDailyBars(long securityId, LocalDate from, LocalDate to, String datasetVersion) {
        return db.sql("""
                SELECT b.* FROM market_daily_bar b JOIN dataset_batch d ON d.dataset_version=:version AND d.status='PUBLISHED'
                WHERE b.security_id=:sid AND b.trade_date BETWEEN :from AND :to ORDER BY b.trade_date
                """).bind("version", datasetVersion).bind("sid", securityId).bind("from", from).bind("to", to)
                .map((r, m) -> new DailyBar(r.get("security_id", Long.class), r.get("trade_date", LocalDate.class),
                        r.get("open_price", java.math.BigDecimal.class), r.get("high_price", java.math.BigDecimal.class),
                        r.get("low_price", java.math.BigDecimal.class), r.get("close_price", java.math.BigDecimal.class),
                        r.get("volume", Long.class), r.get("amount", java.math.BigDecimal.class),
                        r.get("source_code", String.class), r.get("revision", Integer.class))).all();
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
        return results.concatMap(r -> db.sql("""
                INSERT INTO screening_result(analysis_run_id,security_id,symbol,name,score,rank_no,factors_json,reasons)
                VALUES(:run,:sid,:symbol,:name,:score,:rank,:factors,:reasons)
                ON DUPLICATE KEY UPDATE score=VALUES(score),rank_no=VALUES(rank_no),factors_json=VALUES(factors_json),reasons=VALUES(reasons)
                """).bind("run", r.runId()).bind("sid", r.securityId()).bind("symbol", r.symbol()).bind("name", r.name())
                .bind("score", r.score()).bind("rank", r.rank()).bind("factors", JsonMaps.write(r.factors()))
                .bind("reasons", r.reasons()).fetch().rowsUpdated()).then();
    }

    @Override
    public Flux<ScreeningResult> findResults(long runId) {
        return db.sql("SELECT * FROM screening_result WHERE analysis_run_id=:run ORDER BY rank_no").bind("run", runId)
                .map((r, m) -> new ScreeningResult(runId, r.get("security_id", Long.class), r.get("symbol", String.class),
                        r.get("name", String.class), r.get("score", java.math.BigDecimal.class).doubleValue(),
                        r.get("rank_no", Integer.class), JsonMaps.read(r.get("factors_json", String.class)), r.get("reasons", String.class))).all();
    }

    @Override
    public Mono<AnalysisRun> saveAnalysisRun(AnalysisRun run) {
        return db.sql("""
                INSERT INTO analysis_run(id,trade_date,dataset_version,strategy_version,config_hash,status,created_at)
                VALUES(:id,:date,:dataset,:strategy,:hash,:status,:created)
                ON DUPLICATE KEY UPDATE status=VALUES(status)
                """).bind("id", run.id()).bind("date", run.tradeDate()).bind("dataset", run.datasetVersion())
                .bind("strategy", run.strategyVersion()).bind("hash", run.configHash()).bind("status", run.status())
                .bind("created", local(run.createdAt())).fetch().rowsUpdated().thenReturn(run);
    }

    @Override
    public Mono<Void> updateAnalysisRunStatus(long runId, String status) {
        return db.sql("UPDATE analysis_run SET status=:status WHERE id=:id").bind("status", status).bind("id", runId)
                .fetch().rowsUpdated().then();
    }

    private static LocalDateTime local(java.time.Instant value) { return LocalDateTime.ofInstant(value, ZoneOffset.UTC); }
    private static java.time.Instant instant(LocalDateTime value) { return value.toInstant(ZoneOffset.UTC); }
}
