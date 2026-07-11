# React Frontend Separation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the Spring Boot-hosted vanilla page with an independently built and deployed React workbench that preserves all current screening operations and proxies both backend services through Nginx.

**Architecture:** A new `frontend/` Vite application owns the page, browser state, API client, and visual design. Vite proxies `/api/crawler` to port 8081 and the remaining `/api` paths to port 8080 during development; a dedicated Nginx container performs the same routing in Compose. The Spring Boot applications retain REST APIs only.

**Tech Stack:** React, React DOM `createRoot`, Vite, JavaScript modules, native Fetch API, CSS, Node built-in test runner, pnpm, Nginx, Docker Compose, Java 21, Spring WebFlux.

## Global Constraints

- Work in `C:\Users\21zjw\Documents\stock 2\.worktrees\codex-a-share-screening` on branch `codex/a-share-screening`.
- Preserve every pre-existing dirty or untracked file unless a task explicitly names it. Never run a blanket `git add -A`.
- The dirty legacy `static/index.html` and `static/app.js` are deliberate migration inputs; migrate their current on-disk behavior before deleting them.
- Do not stage pre-existing unrelated backend, database, crawler, TA4J, Python, environment, or `docs/USAGE.zh-CN.md` changes.
- Use JavaScript, not TypeScript.
- Add no router, global state library, UI component library, icon library, chart library, authentication, trading action, or backend endpoint.
- Use native date and number inputs, semantic HTML, visible focus, `aria-live`, and keyboard-selectable result rows.
- The page must never embed test fixtures or hard-code `localhost:8080` or `localhost:8081` in browser code.
- Vite currently requires Node 22.12+ on the Node 22 line; the workspace Node 22.14.0 satisfies that floor.
- Leave the existing controller `@CrossOrigin` declarations untouched because one is in a pre-existing untracked file. Both trusted proxies remove the browser `Origin` header on their internal hop, so the browser still uses a same-origin API surface without staging user work.
- The visual baseline is the approved cold financial terminal: graphite background, thin blue-gray borders, mint primary action, amber warning, compact grid, tabular numbers.

## Reference Checks

- Vite manual installation, supported React template, Node floor, and default 5173 port: <https://vite.dev/guide/>
- Vite path-prefix development proxy contract: <https://vite.dev/config/server-options#server-proxy>
- React client root initialization with `createRoot`: <https://react.dev/reference/react-dom/client/createRoot>

---

### Task 1: Minimal React foundation and deterministic date handling

**Files:**
- Create: `frontend/package.json`
- Create: `frontend/pnpm-lock.yaml` through pnpm
- Create: `frontend/index.html`
- Create: `frontend/vite.config.js`
- Create: `frontend/src/main.jsx`
- Create: `frontend/src/App.jsx`
- Create: `frontend/src/styles.css`
- Create: `frontend/src/date.test.js`
- Create: `frontend/src/date.js`
- Create: `frontend/src/api.js`

**Interfaces:**
- Produces: `formatLocalDate(date?: Date): string`.
- Produces: `shiftIsoDate(value: string, days: number): string`.
- Produces: `api.latestDataset(signal)`, `api.collect(tradeDate, historyDays, signal)`, `api.startHistory(startDate, endDate, signal)`, `api.historyStatus(signal)`, `api.analyze(runId, tradeDate, maxPrice, signal)`, and `api.backtest(securityId, tradeDate, signal)`.
- Produces: a Vite development server fixed to port 5173.

- [ ] **Step 0: Capture the dirty-worktree baseline before editing**

Run from the repository root and retain the output in the task log:

```powershell
git status --short
git diff --cached --name-only
```

Expected: no staged files; the existing crawler, analysis, storage, TA4J, Python, environment, database migration, static-page, and `docs/USAGE.zh-CN.md` changes remain visible. Use this output for the final preservation comparison.

- [ ] **Step 1: Create the minimal manifest and browser entry files**

Create `frontend/package.json`:

```json
{
  "name": "stock-screening-frontend",
  "private": true,
  "version": "0.1.0",
  "packageManager": "pnpm@11.7.0",
  "type": "module",
  "scripts": {
    "dev": "vite",
    "build": "vite build",
    "preview": "vite preview",
    "test": "node --test"
  },
  "dependencies": {},
  "devDependencies": {}
}
```

Create `frontend/index.html`:

```html
<!doctype html>
<html lang="zh-CN">
  <head>
    <meta charset="UTF-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1.0" />
    <meta name="color-scheme" content="dark" />
    <title>盘后筛选工作台</title>
  </head>
  <body>
    <div id="root"></div>
    <script type="module" src="/src/main.jsx"></script>
  </body>
</html>
```

Create `frontend/src/main.jsx`:

```jsx
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import App from "./App.jsx";
import "./styles.css";

createRoot(document.getElementById("root")).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
```

Create the temporary `frontend/src/App.jsx` shell:

```jsx
export default function App() {
  return (
    <main className="app-shell">
      <h1>盘后筛选工作台</h1>
    </main>
  );
}
```

Create the temporary `frontend/src/styles.css` shell:

```css
:root {
  font-family: Inter, "Microsoft YaHei", system-ui, sans-serif;
  color: #e7eef5;
  background: #070b10;
}

* { box-sizing: border-box; }
body { margin: 0; }
.app-shell { max-width: 1420px; margin: auto; padding: 32px; }
```

- [ ] **Step 2: Configure the two development proxies**

Create `frontend/vite.config.js`:

```js
import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

function apiProxy(target) {
  return {
    target,
    changeOrigin: true,
    configure(proxy) {
      proxy.on("proxyReq", (request) => request.removeHeader("origin"));
    },
  };
}

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      "/api/crawler": apiProxy("http://localhost:8081"),
      "/api": apiProxy("http://localhost:8080"),
    },
  },
});
```

The crawler key must remain before the general API key. Do not add path rewrites.

- [ ] **Step 3: Install only React and Vite dependencies**

Run:

```powershell
cd frontend
pnpm add react react-dom
pnpm add -D vite @vitejs/plugin-react
```

Expected: `package.json` contains only those four packages and pnpm creates `pnpm-lock.yaml`.

- [ ] **Step 4: Write the failing date tests**

Create `frontend/src/date.test.js` before creating `date.js`:

```js
import test from "node:test";
import assert from "node:assert/strict";
import { formatLocalDate, shiftIsoDate } from "./date.js";

test("formats a Date using local calendar fields", () => {
  assert.equal(formatLocalDate(new Date(2026, 6, 12, 23, 59, 59)), "2026-07-12");
});

test("subtracts 549 calendar days without timezone drift", () => {
  assert.equal(shiftIsoDate("2026-07-10", -549), "2025-01-07");
});

test("preserves leap-day calendar arithmetic", () => {
  assert.equal(shiftIsoDate("2024-03-01", -1), "2024-02-29");
});

test("rejects an invalid ISO calendar date", () => {
  assert.throws(() => shiftIsoDate("2026-02-30", -1), /Invalid ISO date/);
});
```

- [ ] **Step 5: Run the date test and verify the RED state**

Run:

```powershell
pnpm test
```

Expected: FAIL with `ERR_MODULE_NOT_FOUND` for `frontend/src/date.js`.

- [ ] **Step 6: Implement the minimum date helpers**

Create `frontend/src/date.js`:

```js
const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;
const pad = (value) => String(value).padStart(2, "0");

export function formatLocalDate(date = new Date()) {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

export function shiftIsoDate(value, days) {
  const match = ISO_DATE.exec(value);
  if (!match) throw new TypeError(`Invalid ISO date: ${value}`);

  const [, yearText, monthText, dayText] = match;
  const year = Number(yearText);
  const month = Number(monthText);
  const day = Number(dayText);
  const date = new Date(Date.UTC(year, month - 1, day));

  if (
    date.getUTCFullYear() !== year ||
    date.getUTCMonth() !== month - 1 ||
    date.getUTCDate() !== day
  ) {
    throw new TypeError(`Invalid ISO date: ${value}`);
  }

  date.setUTCDate(date.getUTCDate() + days);
  return date.toISOString().slice(0, 10);
}
```

- [ ] **Step 7: Implement the relative-path API client**

Create `frontend/src/api.js`:

```js
function query(parameters) {
  const values = Object.entries(parameters).filter(([, value]) => value !== "" && value != null);
  return new URLSearchParams(values).toString();
}

async function request(path, { method = "GET", signal } = {}) {
  const response = await fetch(path, {
    method,
    signal,
    headers: { Accept: "application/json" },
  });
  const text = await response.text();
  let body = null;

  if (text) {
    try {
      body = JSON.parse(text);
    } catch {
      body = null;
    }
  }

  if (!response.ok) {
    const error = new Error(body?.message || `HTTP ${response.status}`);
    error.code = body?.code;
    error.requestId = body?.requestId;
    error.status = response.status;
    throw error;
  }

  return body;
}

export const api = {
  latestDataset: (signal) => request("/api/datasets/latest", { signal }),
  collect: (tradeDate, historyDays, signal) =>
    request(`/api/crawler/jobs?${query({ tradeDate, historyDays })}`, { method: "POST", signal }),
  startHistory: (startDate, endDate, signal) =>
    request(`/api/crawler/baostock/jobs?${query({ startDate, endDate })}`, { method: "POST", signal }),
  historyStatus: (signal) => request("/api/crawler/baostock/jobs/status", { signal }),
  analyze: (runId, tradeDate, maxPrice, signal) =>
    request(`/api/analysis-runs?${query({ runId, tradeDate, maxPrice })}`, { method: "POST", signal }),
  backtest: (securityId, tradeDate, signal) =>
    request(`/api/backtests?${query({ securityId, tradeDate })}`, { method: "POST", signal }),
};
```

- [ ] **Step 8: Verify the foundation**

Run:

```powershell
pnpm test
pnpm build
```

Expected: four date tests PASS and Vite reports a successful production build in `frontend/dist`.

- [ ] **Step 9: Commit only the new foundation**

Run from the repository root:

```powershell
git add -- frontend/package.json frontend/pnpm-lock.yaml frontend/index.html frontend/vite.config.js frontend/src/main.jsx frontend/src/App.jsx frontend/src/styles.css frontend/src/date.js frontend/src/date.test.js frontend/src/api.js
git diff --cached --name-only
git commit -m "feat: add React frontend foundation"
```

Expected staged list: only the ten frontend paths named above.

---

### Task 2: Functional screening workbench and approved visual design

**Files:**
- Modify: `frontend/src/App.jsx`
- Modify: `frontend/src/styles.css`

**Interfaces:**
- Consumes: every `api` method and date helper from Task 1.
- Consumes: `ScreeningResult` fields `runId`, `securityId`, `symbol`, `name`, `score`, `rank`, `factors.closePrice`, and `reasons`.
- Consumes: `BacktestResult` fields `firstEntryIndex`, `firstExitIndex`, `trades`, `totalReturn`, `maximumDrawdown`, `winRate`, `averageHoldingBars`, and `rejectedSignalRate`.
- Produces: one responsive React page with collection, history polling, quality, analysis, selection, and backtest states.

- [ ] **Step 1: Replace the shell with the complete React workbench**

Replace `frontend/src/App.jsx` with:

```jsx
import { useEffect, useMemo, useRef, useState } from "react";
import { api } from "./api.js";
import { formatLocalDate, shiftIsoDate } from "./date.js";

const INITIAL_BUSY = { collect: false, history: false, analysis: false, backtest: false };
const percent = new Intl.NumberFormat("zh-CN", { style: "percent", maximumFractionDigits: 2 });
const decimal = new Intl.NumberFormat("zh-CN", { maximumFractionDigits: 2 });

function isAbort(error) {
  return error?.name === "AbortError";
}

function wait(milliseconds, signal) {
  return new Promise((resolve, reject) => {
    if (signal.aborted) {
      reject(new DOMException("Aborted", "AbortError"));
      return;
    }
    const onAbort = () => {
      clearTimeout(timer);
      reject(new DOMException("Aborted", "AbortError"));
    };
    const timer = setTimeout(() => {
      signal.removeEventListener("abort", onAbort);
      resolve();
    }, milliseconds);
    signal.addEventListener("abort", onAbort, { once: true });
  });
}

function errorDetails(error, prefix) {
  return {
    message: `${prefix}：${error?.message || "请求失败"}`,
    code: error?.code,
    requestId: error?.requestId,
  };
}

function WorkflowCard({ number, code, title, description, children }) {
  return (
    <article className="stage-card">
      <div className="stage-number">{number} / {code}</div>
      <h2>{title}</h2>
      <p>{description}</p>
      <div className="stage-content">{children}</div>
    </article>
  );
}

function Metric({ label, value, field, warning = false }) {
  return (
    <div className={`metric${warning ? " metric-warning" : ""}`}>
      <span>{label}</span>
      <strong>{value}</strong>
      <small>{field}</small>
    </div>
  );
}

function ObservationTable({ rows, selectedId, hasAnalyzed, onSelect }) {
  return (
    <section className="panel observation-panel" aria-labelledby="observation-title">
      <header className="panel-header">
        <div><h2 id="observation-title">次日观察池</h2><span>分析结果按评分降序排列</span></div>
        <b>{rows.length} 只</b>
      </header>
      <div className="table-wrap">
        <table>
          <thead><tr><th>排名</th><th>代码</th><th>名称</th><th>收盘价</th><th>评分</th><th>高分原因</th></tr></thead>
          <tbody>
            {rows.map((row) => {
              const selected = row.securityId === selectedId;
              const closePrice = Number(row.factors?.closePrice);
              const choose = () => onSelect(row.securityId);
              return (
                <tr
                  key={row.securityId}
                  tabIndex="0"
                  aria-selected={selected}
                  className={selected ? "selected-row" : ""}
                  onClick={choose}
                  onKeyDown={(event) => {
                    if (event.key === "Enter" || event.key === " ") {
                      event.preventDefault();
                      choose();
                    }
                  }}
                >
                  <td className="rank">{String(row.rank).padStart(2, "0")}</td>
                  <td className="symbol">{row.symbol}</td>
                  <td>{row.name}</td>
                  <td>{Number.isFinite(closePrice) ? `${closePrice.toFixed(2)} 元` : "—"}</td>
                  <td className="score">{Number(row.score).toFixed(2)}</td>
                  <td className="reason">{row.reasons || "—"}</td>
                </tr>
              );
            })}
            {!rows.length && (
              <tr><td className="empty-cell" colSpan="6">{hasAnalyzed ? "本日无入池股票" : "运行盘后分析后展示观察池"}</td></tr>
            )}
          </tbody>
        </table>
      </div>
      <footer className="table-note">点击行或使用 Enter / Space 选择需要回测的股票。</footer>
    </section>
  );
}

function BacktestPanel({ selected, result, loading, onRun }) {
  const metrics = result ? [
    ["总收益", percent.format(result.totalReturn), "totalReturn", false],
    ["最大回撤", percent.format(result.maximumDrawdown), "maximumDrawdown", true],
    ["胜率", percent.format(result.winRate), "winRate", false],
    ["交易次数", decimal.format(result.trades), "trades", false],
    ["平均持有", decimal.format(result.averageHoldingBars), "averageHoldingBars", false],
    ["拒绝信号率", percent.format(result.rejectedSignalRate), "rejectedSignalRate", true],
  ] : [];

  return (
    <aside className="panel backtest-panel" aria-labelledby="backtest-title">
      <header className="panel-header"><div><h2 id="backtest-title">策略回测</h2><span>T 日信号，T+1 开盘模型</span></div><b>{loading ? "运行中" : result ? "已完成" : "待运行"}</b></header>
      <div className="backtest-body">
        <div className="selection-card">
          <div><strong>{selected ? `${selected.symbol} · ${selected.name}` : "尚未选择股票"}</strong><span>目标交易日沿用全局条件</span></div>
          <button type="button" className="compact-primary" disabled={!selected || loading} onClick={onRun}>{loading ? "回测中" : "回测所选股票"}</button>
        </div>
        <div className="metrics-grid">
          {(metrics.length ? metrics : [
            ["总收益", "—", "totalReturn"], ["最大回撤", "—", "maximumDrawdown", true],
            ["胜率", "—", "winRate"], ["交易次数", "—", "trades"],
            ["平均持有", "—", "averageHoldingBars"], ["拒绝信号率", "—", "rejectedSignalRate", true],
          ]).map(([label, value, field, warning]) => <Metric key={field} label={label} value={value} field={field} warning={warning} />)}
        </div>
        <div className="execution-detail">
          {result ? `首次进场索引 ${result.firstEntryIndex} · 首次离场索引 ${result.firstExitIndex}` : "回测成功后展示真实指标；失败时保留上一次成功结果。"}
        </div>
      </div>
    </aside>
  );
}

export default function App() {
  const [tradeDate, setTradeDate] = useState(() => formatLocalDate());
  const [runId, setRunId] = useState("1");
  const [maxPrice, setMaxPrice] = useState("");
  const [status, setStatus] = useState({ tone: "idle", text: "系统待命" });
  const [error, setError] = useState(null);
  const [busy, setBusy] = useState(INITIAL_BUSY);
  const [quality, setQuality] = useState(null);
  const [historyState, setHistoryState] = useState("待运行");
  const [rows, setRows] = useState([]);
  const [hasAnalyzed, setHasAnalyzed] = useState(false);
  const [selectedId, setSelectedId] = useState(null);
  const [backtest, setBacktest] = useState(null);
  const historyController = useRef(null);

  const selected = useMemo(() => rows.find((row) => row.securityId === selectedId) || null, [rows, selectedId]);
  const coverage = quality?.expectedCount > 0
    ? Math.min(100, Math.max(0, quality.actualCount / quality.expectedCount * 100))
    : 0;

  useEffect(() => {
    const controller = new AbortController();
    api.latestDataset(controller.signal)
      .then((result) => { if (result?.tradeDate) setTradeDate(result.tradeDate); })
      .catch((requestError) => {
        if (!isAbort(requestError)) setError(errorDetails(requestError, "最近数据集读取失败，已保留本地日期"));
      });
    return () => controller.abort();
  }, []);

  useEffect(() => () => historyController.current?.abort(), []);

  async function execute(name, pendingText, work) {
    setBusy((current) => ({ ...current, [name]: true }));
    setError(null);
    setStatus({ tone: "running", text: pendingText });
    try {
      await work();
    } catch (requestError) {
      if (!isAbort(requestError)) {
        setError(errorDetails(requestError, pendingText.replace(/中$/, "失败")));
        setStatus({ tone: "error", text: pendingText.replace(/中$/, "失败") });
      }
    } finally {
      setBusy((current) => ({ ...current, [name]: false }));
    }
  }

  function collect() {
    return execute("collect", "采集中", async () => {
      const result = await api.collect(tradeDate, 1);
      setQuality(result);
      setStatus({ tone: "success", text: `采集完成 · ${result.status}` });
    });
  }

  async function initializeHistory() {
    historyController.current?.abort();
    const controller = new AbortController();
    historyController.current = controller;
    setBusy((current) => ({ ...current, history: true }));
    setError(null);
    setHistoryState("启动中");
    setStatus({ tone: "running", text: "历史初始化中" });
    try {
      await api.startHistory(shiftIsoDate(tradeDate, -549), tradeDate, controller.signal);
      for (;;) {
        const job = await api.historyStatus(controller.signal);
        setHistoryState(job.state);
        if (job.state !== "RUNNING") {
          if (job.state === "FAILED") throw new Error(job.message || "BaoStock 任务失败");
          setStatus({ tone: "success", text: "历史初始化完成" });
          break;
        }
        await wait(2000, controller.signal);
      }
    } catch (requestError) {
      if (!isAbort(requestError)) {
        setError(errorDetails(requestError, "历史初始化失败"));
        setStatus({ tone: "error", text: "历史初始化失败" });
        setHistoryState("FAILED");
      }
    } finally {
      if (historyController.current === controller) historyController.current = null;
      setBusy((current) => ({ ...current, history: false }));
    }
  }

  function analyze(event) {
    event.preventDefault();
    return execute("analysis", "分析中", async () => {
      const result = await api.analyze(runId, tradeDate, maxPrice);
      const nextRows = Array.isArray(result) ? result : [];
      setRows(nextRows);
      setHasAnalyzed(true);
      setSelectedId(nextRows[0]?.securityId ?? null);
      setBacktest(null);
      setStatus({ tone: "success", text: `分析完成 · ${nextRows.length} 只` });
    });
  }

  function choose(securityId) {
    setSelectedId(securityId);
    setBacktest(null);
  }

  function runBacktest() {
    if (!selected) return;
    return execute("backtest", "回测中", async () => {
      const result = await api.backtest(selected.securityId, tradeDate);
      setBacktest(result);
      setStatus({ tone: "success", text: `回测完成 · ${selected.symbol}` });
    });
  }

  return (
    <main className="app-shell">
      <div className="eyebrow">AFTER CLOSE · T+1 RESEARCH</div>
      <header className="app-header">
        <div><h1>盘后筛选工作台</h1><p>完成数据采集、质量确认、盘后分析与策略回测的单页闭环。</p></div>
        <div className={`status-pill status-${status.tone}`} aria-live="polite"><i />{status.text}</div>
      </header>

      {error && <section className="error-banner" role="alert"><strong>{error.message}</strong>{(error.code || error.requestId) && <details><summary>错误详情</summary><span>错误码：{error.code || "—"}</span><span>请求 ID：{error.requestId || "—"}</span></details>}</section>}

      <form className="control-deck" onSubmit={analyze}>
        <div className="fields">
          <label className="field"><span>目标交易日</span><input type="date" required value={tradeDate} onChange={(event) => setTradeDate(event.target.value)} /></label>
          <label className="field"><span>分析批次 ID</span><input type="number" min="1" step="1" required value={runId} onChange={(event) => setRunId(event.target.value)} /></label>
          <label className="field"><span>最高收盘价（元）</span><input type="number" min="0.01" step="0.01" placeholder="不限制" value={maxPrice} onChange={(event) => setMaxPrice(event.target.value)} /></label>
        </div>
        <button className="primary-button" disabled={busy.analysis}>{busy.analysis ? "分析中" : "运行盘后分析"}</button>
      </form>

      <section className="workflow-grid" aria-label="盘后操作流程">
        <WorkflowCard number="01" code="COLLECT" title="数据采集" description="采集并发布目标交易日数据。">
          <div className="stage-actions"><span>{busy.collect ? "采集中" : `历史：${historyState}`}</span><div><button type="button" className="secondary-button" disabled={busy.history} onClick={initializeHistory}>{busy.history ? "初始化中" : "初始化历史"}</button><button type="button" className="secondary-button" disabled={busy.collect} onClick={collect}>{busy.collect ? "采集中" : "启动采集"}</button></div></div>
        </WorkflowCard>
        <WorkflowCard number="02" code="QUALITY" title="数据质量" description="显示批次状态及实际/预期覆盖率。">
          <div className="quality-meta"><span>{quality?.status || "尚无批次结果"}</span><span>{quality ? `${quality.actualCount} / ${quality.expectedCount}` : "— / —"}</span></div>
          <div className="meter" aria-label={`数据覆盖率 ${coverage.toFixed(1)}%`}><i style={{ width: `${coverage}%` }} /></div>
        </WorkflowCard>
        <WorkflowCard number="03" code="ANALYZE" title="盘后分析" description="执行主板过滤、TA4J 指标和多因子评分。">
          <div className="stage-actions"><span>{busy.analysis ? "分析中" : hasAnalyzed ? `已生成 ${rows.length} 只` : "等待运行"}</span><span>结果在下方展示</span></div>
        </WorkflowCard>
        <WorkflowCard number="04" code="BACKTEST" title="策略回测" description="选择观察池股票并按 T+1 模型回测。">
          <div className="stage-actions"><span>{selected ? selected.symbol : "未选择股票"}</span><span>{busy.backtest ? "回测中" : backtest ? "已完成" : "等待运行"}</span></div>
        </WorkflowCard>
      </section>

      <section className="workspace-grid">
        <ObservationTable rows={rows} selectedId={selectedId} hasAnalyzed={hasAnalyzed} onSelect={choose} />
        <BacktestPanel selected={selected} result={backtest} loading={busy.backtest} onRun={runBacktest} />
      </section>

      <footer className="app-footer"><span>仅用于盘后研究与策略评估，不执行真实交易。</span><div><span className="legend success">成功</span><span className="legend warning">警告</span><span className="legend">待处理</span></div></footer>
    </main>
  );
}
```

- [ ] **Step 2: Apply the approved financial-terminal CSS**

Replace `frontend/src/styles.css` with:

```css
:root {
  font-family: Inter, "Microsoft YaHei", system-ui, sans-serif;
  color: #e7eef5;
  background: #070b10;
  font-synthesis: none;
  --panel: #0e151d;
  --line: #24313d;
  --muted: #8594a3;
  --mint: #72e6a3;
  --amber: #f1b95b;
  --red: #f07d7d;
}

* { box-sizing: border-box; }
body { margin: 0; min-width: 320px; min-height: 100vh; background: radial-gradient(circle at 82% -12%, #113425 0, transparent 29%), linear-gradient(#080d13, #070b10 48%); }
button, input { font: inherit; }
button { cursor: pointer; }
button:disabled { cursor: not-allowed; opacity: .48; }
button:focus-visible, input:focus-visible, tr:focus-visible, summary:focus-visible { outline: 2px solid var(--mint); outline-offset: 2px; }

.app-shell { max-width: 1420px; margin: auto; padding: 30px 34px 46px; }
.eyebrow { color: var(--mint); font-size: 11px; font-weight: 800; letter-spacing: .18em; }
.app-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 20px; margin: 7px 0 24px; }
.app-header h1 { margin: 5px 0 0; font-size: 28px; letter-spacing: -.035em; }
.app-header p { margin: 7px 0 0; color: var(--muted); font-size: 13px; }
.status-pill { display: flex; align-items: center; gap: 8px; border: 1px solid #344452; border-radius: 999px; padding: 8px 12px; color: #b8c4ce; font-size: 12px; font-weight: 700; white-space: nowrap; }
.status-pill i { width: 7px; height: 7px; border-radius: 50%; background: #71808c; }
.status-success { color: #91edb6; border-color: #28543c; background: rgb(16 48 33 / 66%); }
.status-success i { background: var(--mint); box-shadow: 0 0 0 4px rgb(114 230 163 / 10%); }
.status-running { color: #f3c978; border-color: #725d32; }
.status-running i { background: var(--amber); }
.status-error { color: #f3a2a2; border-color: #704040; }
.status-error i { background: var(--red); }

.error-banner { display: flex; justify-content: space-between; gap: 16px; margin-bottom: 14px; border: 1px solid #693c3c; border-radius: 11px; background: #251516; padding: 12px 14px; color: #f2b0b0; font-size: 12px; }
.error-banner details { color: #c99c9c; }
.error-banner summary { cursor: pointer; }
.error-banner details span { display: block; margin-top: 5px; }

.control-deck { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 14px; border: 1px solid var(--line); border-radius: 14px; background: linear-gradient(180deg, #101821, #0d141b); padding: 14px; box-shadow: 0 18px 60px rgb(0 0 0 / 17%); }
.fields { display: grid; grid-template-columns: 1.25fr .72fr 1fr; gap: 10px; }
.field { min-height: 58px; border: 1px solid #202c38; border-radius: 9px; background: #091018; padding: 9px 11px; }
.field > span { display: block; margin-bottom: 6px; color: #758594; font-size: 10px; }
.field input { width: 100%; border: 0; background: transparent; color: #e7eef5; font-size: 13px; font-weight: 650; color-scheme: dark; }
.field input::placeholder { color: #687885; }
.primary-button, .compact-primary { border: 0; border-radius: 9px; background: linear-gradient(135deg, #79e5a6, #63d997); color: #06110a; font-weight: 850; }
.primary-button { min-width: 178px; padding: 0 20px; font-size: 13px; box-shadow: 0 10px 28px rgb(114 230 163 / 16%); }

.workflow-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin: 16px 0; }
.stage-card { position: relative; min-height: 174px; overflow: hidden; border: 1px solid var(--line); border-radius: 13px; background: linear-gradient(180deg, #101821, #0d141b); padding: 15px; }
.stage-card::before { position: absolute; top: 0; left: 0; width: 100%; height: 2px; background: linear-gradient(90deg, transparent, #334250, transparent); content: ""; }
.stage-number { color: #61717f; font-size: 10px; letter-spacing: .14em; }
.stage-card h2 { margin: 22px 0 7px; font-size: 16px; }
.stage-card > p { min-height: 35px; margin: 0; color: var(--muted); font-size: 11px; line-height: 1.6; }
.stage-content { margin-top: 15px; }
.stage-actions, .quality-meta { display: flex; align-items: center; justify-content: space-between; gap: 8px; color: #8ea0af; font-size: 10px; }
.stage-actions > div { display: flex; gap: 6px; }
.secondary-button { border: 1px solid #344452; border-radius: 7px; background: #131d26; padding: 7px 9px; color: #d7e0e8; font-size: 10px; font-weight: 750; }
.meter { height: 5px; overflow: hidden; margin-top: 8px; border-radius: 99px; background: #25313b; }
.meter i { display: block; height: 100%; background: var(--mint); transition: width .2s ease; }

.workspace-grid { display: grid; grid-template-columns: minmax(0, 1.7fr) minmax(290px, .7fr); gap: 14px; }
.panel { overflow: hidden; border: 1px solid var(--line); border-radius: 14px; background: linear-gradient(180deg, #101821, #0d141b); }
.panel-header { display: flex; align-items: center; justify-content: space-between; gap: 12px; border-bottom: 1px solid var(--line); padding: 17px 18px; }
.panel-header h2 { margin: 0; font-size: 16px; }
.panel-header span { display: block; margin-top: 4px; color: #71818f; font-size: 9px; }
.panel-header b { color: #92a2b1; font-size: 11px; }
.table-wrap { overflow-x: auto; }
table { width: 100%; min-width: 760px; border-collapse: collapse; }
th { background: #0c131a; padding: 10px 15px; color: #70808f; font-size: 9px; font-weight: 700; letter-spacing: .08em; text-align: left; text-transform: uppercase; }
td { border-top: 1px solid #202b35; padding: 13px 15px; color: #cbd5dd; font-size: 11px; }
tbody tr { cursor: pointer; }
tbody tr:hover { background: #101d19; }
.selected-row { background: #13221b; box-shadow: inset 2px 0 var(--mint); }
.rank, .score { color: #9af0ba; font-family: "SFMono-Regular", Consolas, monospace; font-weight: 800; }
.symbol { font-family: "SFMono-Regular", Consolas, monospace; font-weight: 700; }
.reason { color: #9baab7; }
.empty-cell { height: 120px; color: #6f7f8d; text-align: center; }
.table-note { border-top: 1px solid var(--line); padding: 12px 17px; color: #6e7e8c; font-size: 10px; }

.backtest-body { padding: 17px; }
.selection-card { display: flex; align-items: center; justify-content: space-between; gap: 12px; border: 1px solid #202d38; border-radius: 10px; background: #0a1118; padding: 12px; }
.selection-card strong { display: block; font-size: 12px; }
.selection-card span { display: block; margin-top: 4px; color: var(--muted); font-size: 9px; }
.compact-primary { padding: 8px 10px; font-size: 10px; white-space: nowrap; }
.metrics-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin-top: 10px; }
.metric { border: 1px solid #202c36; border-radius: 9px; background: #0b1219; padding: 10px; }
.metric span { display: block; color: #71818f; font-size: 9px; }
.metric strong { display: block; margin-top: 8px; color: #dfe8ef; font-family: "SFMono-Regular", Consolas, monospace; font-size: 16px; }
.metric small { display: block; margin-top: 3px; color: #596976; font-size: 8px; }
.metric-warning strong { color: var(--amber); }
.execution-detail { margin-top: 10px; border: 1px dashed #2a3945; border-radius: 9px; padding: 14px; color: #6f7f8d; font-size: 10px; text-align: center; }
.app-footer { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-top: 18px; color: #667684; font-size: 10px; }
.app-footer > div { display: flex; gap: 14px; }
.legend::before { display: inline-block; width: 6px; height: 6px; margin-right: 6px; border-radius: 50%; background: #667684; content: ""; }
.legend.success::before { background: var(--mint); }
.legend.warning::before { background: var(--amber); }

@media (max-width: 1000px) {
  .workflow-grid { grid-template-columns: 1fr 1fr; }
  .workspace-grid { grid-template-columns: 1fr; }
  .control-deck { grid-template-columns: 1fr; }
  .primary-button { min-height: 52px; }
  .metrics-grid { grid-template-columns: repeat(3, 1fr); }
}

@media (max-width: 650px) {
  .app-shell { padding: 22px 16px 34px; }
  .app-header { gap: 14px; }
  .app-header h1 { font-size: 23px; }
  .app-header p { display: none; }
  .status-pill { padding: 7px 9px; font-size: 10px; }
  .error-banner { flex-direction: column; }
  .fields, .workflow-grid { grid-template-columns: 1fr; }
  .stage-card { min-height: 150px; }
  .metrics-grid { grid-template-columns: 1fr 1fr; }
  .app-footer { align-items: flex-start; flex-direction: column; }
}

@media (prefers-reduced-motion: reduce) {
  *, *::before, *::after { scroll-behavior: auto !important; transition-duration: .01ms !important; animation-duration: .01ms !important; }
}
```

- [ ] **Step 3: Run the automated checks**

Run from `frontend/`:

```powershell
pnpm test
pnpm build
```

Expected: four tests PASS; build exits 0 with no JSX or CSS errors.

- [ ] **Step 4: Run a development-browser smoke check**

Start the frontend:

```powershell
pnpm dev
```

Open `http://localhost:5173` and verify:

- Desktop: four workflow cards in one row and observation/backtest panels side-by-side.
- 390px viewport: single-column controls and workflow, two-column metric grid, horizontally scrollable table.
- With backends stopped, the page remains usable and shows a readable latest-dataset error rather than a blank screen.
- Tab through inputs, buttons, and a result row when backend data is available; focus remains visible.

- [ ] **Step 5: Commit the workbench**

Run:

```powershell
git add -- frontend/src/App.jsx frontend/src/styles.css
git diff --cached --name-only
git commit -m "feat: build React screening workbench"
```

Expected staged list: only `frontend/src/App.jsx` and `frontend/src/styles.css`.

---

### Task 3: Independent Nginx deployment and removal of Spring static UI

**Files:**
- Create: `.dockerignore`
- Modify: `.gitignore`
- Create: `frontend/.dockerignore`
- Create: `frontend/Dockerfile`
- Create: `frontend/nginx.conf`
- Modify: `docker-compose.yml`
- Delete: `screening-app/src/main/resources/static/index.html`
- Delete: `screening-app/src/main/resources/static/app.js`
- Delete: `screening-app/src/main/resources/static/app.css`
- Delete: `screening-app/src/test/java/com/example/stocks/screeningapp/StaticPageTest.java`

**Interfaces:**
- Consumes: `frontend/dist` from `pnpm build`.
- Produces: container port 80 mapped to `${FRONTEND_PORT:-3000}`.
- Produces: `/api/crawler/** -> crawler:8081` and `/api/** -> screening:8080` without URI rewriting.

- [ ] **Step 1: Add build-context ignores**

Append to `.gitignore`:

```gitignore
.superpowers/
frontend/node_modules/
frontend/dist/
```

Create `.dockerignore` for the existing root-context Java images:

```dockerignore
.git
.idea
.superpowers
.worktrees
**/target
frontend/node_modules
frontend/dist
raw-data
```

Create `frontend/.dockerignore`:

```dockerignore
node_modules
dist
```

- [ ] **Step 2: Add the multi-stage frontend image**

Create `frontend/Dockerfile`:

```dockerfile
FROM node:22-alpine AS build
WORKDIR /app
RUN corepack enable
COPY package.json pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY . .
RUN pnpm build

FROM nginx:stable-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
```

- [ ] **Step 3: Add Nginx routing with the crawler rule first**

Create `frontend/nginx.conf`:

```nginx
server {
    listen 80;
    server_name _;
    root /usr/share/nginx/html;
    index index.html;

    location ^~ /api/crawler/ {
        proxy_set_header Origin "";
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_pass http://crawler:8081;
    }

    location ^~ /api/ {
        proxy_set_header Origin "";
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_pass http://screening:8080;
    }

    location / {
        try_files $uri $uri/ /index.html;
    }
}
```

Do not add a trailing slash to either `proxy_pass` target; the original `/api/...` URI must reach Spring unchanged.

- [ ] **Step 4: Add the independent frontend service**

Add this service after `screening` in `docker-compose.yml`:

```yaml
  frontend:
    build:
      context: ./frontend
    ports:
      - "${FRONTEND_PORT:-3000}:80"
    depends_on:
      - crawler
      - screening
```

Do not remove the existing 8080 and 8081 host mappings.

- [ ] **Step 5: Remove only the migrated Spring static page**

Delete the four named legacy UI files with `apply_patch`. Before deletion, compare their current on-disk behavior against Task 2 and confirm the following migrated items are present: latest date, one-day collection, 549-day history start, two-second history polling, optional maximum price, analysis table, first-row selection, selected-security backtest, error messages, and responsive layout.

- [ ] **Step 6: Verify the separated build configuration**

Run:

```powershell
cd frontend
pnpm test
pnpm build
cd ..
docker compose config
mvn -q -pl screening-app -am test
```

Expected: frontend tests/build pass, Compose prints four services, and screening-app tests pass without `StaticPageTest`.

If Docker Engine is available, also run:

```powershell
docker compose build frontend
docker compose run --rm --no-deps frontend nginx -t
```

Expected: the Node build stage and Nginx final stage complete successfully, followed by `syntax is ok` and `test is successful` from Nginx.

- [ ] **Step 7: Commit only separation files**

Run:

```powershell
git add -- .gitignore .dockerignore frontend/.dockerignore frontend/Dockerfile frontend/nginx.conf docker-compose.yml screening-app/src/main/resources/static/index.html screening-app/src/main/resources/static/app.js screening-app/src/main/resources/static/app.css screening-app/src/test/java/com/example/stocks/screeningapp/StaticPageTest.java
git diff --cached --name-only
git commit -m "feat: separate frontend deployment"
```

Expected: only the ten named paths are staged. The deleted `index.html` and `app.js` may have had pre-existing changes; deletion is authorized because their current behavior is already migrated in Task 2.

---

### Task 4: Usage documentation and end-to-end verification

**Files:**
- Modify: `README.md`
- Create: `frontend/README.md`

**Interfaces:**
- Produces: exact local-development and Compose commands for future users.
- Verifies: React root, Screening proxy, Crawler proxy, responsive page, and full Maven regression suite.

- [ ] **Step 1: Update the root quick start**

Replace the README browser-entry statement so Compose opens `http://localhost:3000`, while retaining 8080 and 8081 as API ports. Add this local-development section:

````markdown
### 前端本地开发

先分别启动 8081 的采集服务和 8080 的筛选服务，再启动 React：

```powershell
cd frontend
pnpm install
pnpm dev
```

打开 `http://localhost:5173`。Vite 将 `/api/crawler/**` 代理到 8081，将其他 `/api/**` 代理到 8080。
````

Keep the existing backend start commands unchanged.

- [ ] **Step 2: Add the focused Chinese frontend manual**

Create `frontend/README.md`:

````markdown
# 盘后筛选 React 前端

## 本地开发

要求 Node.js 22.12+ 与 pnpm。先启动 `crawler-app`（8081）和 `screening-app`（8080），再执行：

```powershell
pnpm install
pnpm dev
```

打开 `http://localhost:5173`。

## 验证

```powershell
pnpm test
pnpm build
```

## Compose

仓库根目录执行 `docker compose up --build`，打开 `http://localhost:3000`。Nginx 将 `/api/crawler/**` 转发给采集服务，将其余 `/api/**` 转发给筛选服务。

前后端分离不等于已具备公网安全能力；当前页面只能部署在可信内网。
````

Do not edit the already-dirty `docs/USAGE.zh-CN.md`; this focused manual supplies the new frontend commands without staging unrelated documentation work.

- [ ] **Step 3: Run fresh automated verification**

Run from the repository root:

```powershell
cd frontend
pnpm test
pnpm build
cd ..
mvn verify
docker compose config
jar tf screening-app\target\screening-app-0.1.0-SNAPSHOT.jar | Select-String 'BOOT-INF/classes/static/'
rg -n 'localhost:808[01]|securityId=1|600000|浦发银行|88\.50' frontend\src frontend\index.html
```

Expected: four frontend tests pass, Vite build exits 0, Maven exits 0, Compose lists `mysql`, `crawler`, `screening`, and `frontend`, and the final two commands produce no matches.

- [ ] **Step 4: Run the browser acceptance path**

With the two Java services and Vite running, verify at `http://localhost:5173`:

1. Latest dataset date replaces the local date when available.
2. One-day collection reaches port 8081 through `/api/crawler/jobs` and shows status, counts, and bounded coverage.
3. History initialization sends the date range ending at the selected date and starting 549 days earlier; polling stops on a non-`RUNNING` state.
4. Analysis passes run ID, date, and optional positive maximum price to port 8080.
5. Analysis success renders rows and selects the first row; empty success renders “本日无入池股票”.
6. Mouse click and Enter/Space change the selected row.
7. Backtest sends the selected row's `securityId` and renders six core metrics plus entry/exit indices.
8. A failed request keeps the previous successful table or backtest result and shows message, error code, and request ID when supplied.
9. At about 390px width, controls and cards stack, the table scrolls horizontally, and buttons remain reachable.

Then verify the production proxy, when Docker Engine is available, at `http://localhost:3000` with the same root page plus one Screening GET and one Crawler GET/POST request.

- [ ] **Step 5: Confirm dirty-worktree preservation**

Run:

```powershell
git status --short
git diff --name-only 448e814..HEAD
```

Expected: commits since the design spec contain only this plan, frontend separation, migrated static UI, deployment files, and documentation named in this plan. Compare `git status --short` with Task 1 Step 0; pre-existing crawler, analysis, storage, TA4J, Python, environment, database migration, and `docs/USAGE.zh-CN.md` changes remain present and uncommitted.

- [ ] **Step 6: Commit documentation**

Run:

```powershell
git add -- README.md frontend/README.md
git diff --cached --name-only
git commit -m "docs: document React frontend workflow"
```

Expected staged list: only `README.md` and `frontend/README.md`.
