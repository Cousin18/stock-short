package com.example.stocks.domain;

import java.time.LocalDate;

public record Security(long id, String symbol, String name, Market market, Board board,
                       boolean riskWarning, boolean listed, LocalDate listedOn) {}
