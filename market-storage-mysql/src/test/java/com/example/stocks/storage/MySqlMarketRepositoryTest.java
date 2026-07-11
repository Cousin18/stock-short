package com.example.stocks.storage;

import com.example.stocks.domain.BatchStatus;
import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.DatasetBatch;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;

@Testcontainers(disabledWithoutDocker = true)
class MySqlMarketRepositoryTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");
    static DatabaseClient db;

    @BeforeAll
    static void migrate() {
        Flyway.configure().dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword()).load().migrate();
        var url = "r2dbc:mysql://" + MYSQL.getHost() + ":" + MYSQL.getMappedPort(3306) + "/" + MYSQL.getDatabaseName();
        db = DatabaseClient.create(ConnectionFactories.get(url + "?user=" + MYSQL.getUsername() + "&password=" + MYSQL.getPassword()));
    }

    @Test
    void dailyBarUpsertIsIdempotent() {
        var repository = new MySqlMarketRepository(db);
        var bar = new DailyBar(1, LocalDate.of(2026, 7, 10), bd("10"), bd("11"), bd("9"), bd("10.5"),
                100, bd("1050"), "TEST", 1);
        var securitySql = "INSERT INTO security(id,symbol,name,market,board,risk_warning,listed,listed_on) "
                + "VALUES(1,'600000','浦发银行','SSE','MAIN',FALSE,TRUE,'1999-11-10')";
        StepVerifier.create(db.sql(securitySql).fetch().rowsUpdated().then(repository.saveDailyBars(Flux.just(bar, bar)))
                        .then(db.sql("SELECT COUNT(*) c FROM market_daily_bar").map((row, meta) -> row.get("c", Long.class)).one()))
                .expectNext(1L).verifyComplete();
    }

    @Test
    void readsOnePreferredBarAndMergesRiskMetricsAcrossSources() {
        var repository = new MySqlMarketRepository(db);
        var date = LocalDate.of(2026, 7, 11);
        var tencent = new DailyBar(2, date, bd("10"), bd("11"), bd("9"), bd("10.5"),
                100, bd("1050"), "TENCENT", 1);
        var eastMoney = new DailyBar(2, date, bd("10"), bd("11"), bd("9"), bd("10.5"), 100, bd("1050"), "EASTMONEY", 1,
                bd("2.35"), bd("300000000000"), bd("250000000000"));
        var securitySql = "INSERT INTO security(id,symbol,name,market,board,risk_warning,listed,listed_on) "
                + "VALUES(2,'600001','测试','SSE','MAIN',FALSE,TRUE,'2000-01-01')";
        var batch = new DatasetBatch(0, "D2", date, BatchStatus.PUBLISHED, 1, 1, Instant.now());
        StepVerifier.create(db.sql(securitySql).fetch().rowsUpdated().then(repository.saveDailyBars(Flux.just(tencent, eastMoney)))
                        .then(repository.publishBatch(batch, java.util.List.of(tencent, eastMoney)))
                        .thenMany(repository.findDailyBars(2, date, date, "D2")).collectList())
                .assertNext(bars -> {
                    org.junit.jupiter.api.Assertions.assertEquals(1, bars.size());
                    org.junit.jupiter.api.Assertions.assertEquals(bd("2.350000"), bars.getFirst().turnoverRate());
                    org.junit.jupiter.api.Assertions.assertEquals("TENCENT", bars.getFirst().sourceCode());
                }).verifyComplete();
    }

    @Test
    void oldDatasetDoesNotSeeLaterRevision() {
        var repository = new MySqlMarketRepository(db);
        var date = LocalDate.of(2026, 7, 12);
        var revisionOne = new DailyBar(3, date, bd("10"), bd("10"), bd("10"), bd("10"),
                100, bd("1000"), "TEST", 1);
        var revisionTwo = new DailyBar(3, date, bd("20"), bd("20"), bd("20"), bd("20"),
                100, bd("2000"), "TEST", 2);
        var securitySql = "INSERT INTO security(id,symbol,name,market,board,risk_warning,listed,listed_on) "
                + "VALUES(3,'600003','版本测试','SSE','MAIN',FALSE,TRUE,'2000-01-01')";
        var first = new DatasetBatch(0, "D3-R1", date, BatchStatus.PUBLISHED, 1, 1, Instant.now());
        var second = new DatasetBatch(0, "D3-R2", date, BatchStatus.PUBLISHED, 1, 1, Instant.now());

        StepVerifier.create(db.sql(securitySql).fetch().rowsUpdated()
                        .then(repository.saveDailyBars(Flux.just(revisionOne)))
                        .then(repository.publishBatch(first, java.util.List.of(revisionOne)))
                        .then(repository.saveDailyBars(Flux.just(revisionTwo)))
                        .then(repository.publishBatch(second, java.util.List.of(revisionTwo)))
                        .thenMany(repository.findDailyBars(3, date, date, first.version())).single())
                .assertNext(bar -> org.junit.jupiter.api.Assertions.assertEquals(bd("10.0000"), bar.close()))
                .verifyComplete();
    }

    private static BigDecimal bd(String value) { return new BigDecimal(value); }
}
