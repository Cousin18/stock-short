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
  const tradeDateEdited = useRef(false);
  const tradeDateRef = useRef(tradeDate);
  const selectedIdRef = useRef(null);
  const backtestGeneration = useRef(0);

  const selected = useMemo(() => rows.find((row) => row.securityId === selectedId) || null, [rows, selectedId]);
  const coverage = quality?.expectedCount > 0
    ? Math.min(100, Math.max(0, quality.actualCount / quality.expectedCount * 100))
    : 0;

  useEffect(() => {
    const controller = new AbortController();
    api.latestDataset(controller.signal)
      .then((result) => {
        if (result?.tradeDate && !tradeDateEdited.current) {
          tradeDateRef.current = result.tradeDate;
          invalidateBacktest();
          setTradeDate(result.tradeDate);
        }
      })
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
      if (historyController.current === controller) {
        historyController.current = null;
        setBusy((current) => ({ ...current, history: false }));
      }
    }
  }

  function invalidateBacktest() {
    backtestGeneration.current += 1;
    setBacktest(null);
    setBusy((current) => current.backtest ? { ...current, backtest: false } : current);
  }

  function changeTradeDate(event) {
    tradeDateEdited.current = true;
    tradeDateRef.current = event.target.value;
    invalidateBacktest();
    setTradeDate(event.target.value);
  }

  function analyze(event) {
    event.preventDefault();
    invalidateBacktest();
    return execute("analysis", "分析中", async () => {
      const result = await api.analyze(runId, tradeDate, maxPrice);
      const nextRows = Array.isArray(result) ? result : [];
      const nextSelectedId = nextRows[0]?.securityId ?? null;
      invalidateBacktest();
      setRows(nextRows);
      setHasAnalyzed(true);
      selectedIdRef.current = nextSelectedId;
      setSelectedId(nextSelectedId);
      setStatus({ tone: "success", text: `分析完成 · ${nextRows.length} 只` });
    });
  }

  function choose(securityId) {
    selectedIdRef.current = securityId;
    invalidateBacktest();
    setSelectedId(securityId);
  }

  async function runBacktest() {
    if (!selected) return;
    const securityId = selected.securityId;
    const symbol = selected.symbol;
    const requestedTradeDate = tradeDate;
    const token = ++backtestGeneration.current;
    const isCurrent = () => (
      backtestGeneration.current === token
      && selectedIdRef.current === securityId
      && tradeDateRef.current === requestedTradeDate
    );
    setBusy((current) => ({ ...current, backtest: true }));
    setError(null);
    setStatus({ tone: "running", text: "回测中" });
    try {
      const result = await api.backtest(securityId, requestedTradeDate);
      if (!isCurrent()) return;
      setBacktest(result);
      setStatus({ tone: "success", text: `回测完成 · ${symbol}` });
    } catch (requestError) {
      if (!isAbort(requestError) && isCurrent()) {
        setError(errorDetails(requestError, "回测失败"));
        setStatus({ tone: "error", text: "回测失败" });
      }
    } finally {
      if (isCurrent()) setBusy((current) => ({ ...current, backtest: false }));
    }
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
          <label className="field"><span>目标交易日</span><input type="date" required value={tradeDate} onChange={changeTradeDate} /></label>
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
