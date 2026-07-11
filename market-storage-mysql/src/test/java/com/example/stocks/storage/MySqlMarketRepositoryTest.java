package com.example.stocks.storage;

import com.example.stocks.domain.DailyBar;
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
        var bar = new DailyBar(1, LocalDate.of(2026, 7, 10), bd("10"), bd("11"), bd("9"), bd("10.5"), 100, bd("1050"), "TEST", 1);
        var securitySql = "INSERT INTO security(id,symbol,name,market,board,risk_warning,listed,listed_on) VALUES(1,'600000','浦发银行','SSE','MAIN',FALSE,TRUE,'1999-11-10')";
        StepVerifier.create(db.sql(securitySql).fetch().rowsUpdated().then(repository.saveDailyBars(Flux.just(bar, bar)))
                        .then(db.sql("SELECT COUNT(*) c FROM market_daily_bar").map((row, meta) -> row.get("c", Long.class)).one()))
                .expectNext(1L).verifyComplete();
    }

    private static BigDecimal bd(String value) { return new BigDecimal(value); }
}
