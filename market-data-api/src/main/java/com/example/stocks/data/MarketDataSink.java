package com.example.stocks.data;

import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.DatasetBatch;
import com.example.stocks.domain.Security;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

public interface MarketDataSink {
    Mono<Void> saveSecurities(Flux<Security> securities);
    Mono<Void> saveDailyBars(Flux<DailyBar> bars);
    Mono<DatasetBatch> saveBatch(DatasetBatch batch);
    default Mono<DatasetBatch> publishBatch(DatasetBatch batch, List<DailyBar> bars) {
        return saveBatch(batch);
    }
}
