# Multi-factor V2 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the saturated prototype score with a TA4J multi-factor percentile score and add an optional strict maximum-price filter.

**Architecture:** `Ta4jScreeningEngine` produces raw comparable factors and one shared strategy. `AfterCloseAnalysisService` filters by latest close, converts raw factors to cross-sectional percentiles, weights them to 0–100, and ranks the universe. The WebFlux controller passes the optional filter and the static page only renders user-facing results.

**Tech Stack:** Java 21, TA4J 0.22.6, Reactor, Spring WebFlux, JUnit 5.

---

### Task 1: TA4J factors and shared strategy

**Files:**
- Modify: `ta4j-adapter/src/test/java/com/example/stocks/ta4j/Ta4jScreeningEngineTest.java`
- Modify: `ta4j-adapter/src/main/java/com/example/stocks/ta4j/Ta4jScreeningEngine.java`

- [ ] Add a failing test requiring trend, momentum, volume, volatility, RSI and breakout factors from 60+ bars.
- [ ] Run `mvn -q -pl ta4j-adapter -am test` and confirm the missing factors fail.
- [ ] Implement the six TA4J factors and reuse the same entry rule in screening and backtest.
- [ ] Re-run the module tests and confirm they pass.

### Task 2: Cross-sectional score and price cap

**Files:**
- Modify: `analysis-core/src/test/java/com/example/stocks/analysis/AfterCloseAnalysisServiceTest.java`
- Modify: `analysis-core/src/main/java/com/example/stocks/analysis/AfterCloseAnalysisService.java`
- Modify: `screening-app/src/test/java/com/example/stocks/screeningapp/ScreeningApiTest.java`
- Modify: `screening-app/src/main/java/com/example/stocks/screeningapp/ScreeningController.java`

- [ ] Add failing tests proving scores differ and stay within 0–100, and a close equal to the cap is excluded.
- [ ] Run the focused tests and confirm failure for the new behavior.
- [ ] Add weighted percentile ranking and propagate optional positive `maxPrice` through the API.
- [ ] Re-run focused tests and confirm they pass.

### Task 3: User-facing page

**Files:**
- Modify: `screening-app/src/main/resources/static/index.html`
- Modify: `screening-app/src/main/resources/static/app.js`
- Modify: `screening-app/src/main/resources/static/app.css`

- [ ] Add a native numeric maximum-price input with an empty default.
- [ ] Append `maxPrice` only when supplied and remove the raw JSON output from normal actions.
- [ ] Bump the static script version and verify the input and result table in the browser.

### Task 4: Verification

- [ ] Run `mvn -q verify` and confirm exit code 0.
- [ ] Restart port 8080, run a new analysis, and confirm non-uniform scores, strict price filtering, and no console errors.
- [ ] Commit the verified change.
