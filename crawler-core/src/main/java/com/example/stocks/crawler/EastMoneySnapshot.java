package com.example.stocks.crawler;

import com.example.stocks.domain.DailyBar;
import com.example.stocks.domain.Security;

import java.util.List;

record EastMoneySnapshot(List<Security> securities, List<DailyBar> bars) {}
