import { useEffect, useRef, useState } from "react";
import { api } from "./api.js";
import { formatLocalDate, shiftIsoDate } from "./date.js";

const INITIAL_BUSY = { collect: false, history: false, analysis: false };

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

function ObservationTable({ rows, hasAnalyzed }) {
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
              const closePrice = Number(row.factors?.closePrice);
              return (
                <tr key={row.securityId}>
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
      <footer className="table-note">观察池仅展示筛选结果，后续交易判断请结合人工复核。</footer>
    </section>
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
  const historyController = useRef(null);
  const tradeDateEdited = useRef(false);

  const coverage = quality?.expectedCount > 0
    ? Math.min(100, Math.max(0, quality.actualCount / quality.expectedCount * 100))
    : 0;

  useEffect(() => {
    const controller = new AbortController();
    api.latestDataset(controller.signal)
      .then((result) => {
        if (result?.tradeDate && !tradeDateEdited.current) {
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

  function changeTradeDate(event) {
    tradeDateEdited.current = true;
    setTradeDate(event.target.value);
  }

  function analyze(event) {
    event.preventDefault();
    return execute("analysis", "分析中", async () => {
      const result = await api.analyze(runId, tradeDate, maxPrice);
      const nextRows = Array.isArray(result) ? result : [];
      setRows(nextRows);
      setHasAnalyzed(true);
      setStatus({ tone: "success", text: `分析完成 · ${nextRows.length} 只` });
    });
  }

  return (
    <main className="app-shell">
      <div className="eyebrow">AFTER CLOSE · A-SHARE RESEARCH</div>
      <header className="app-header">
        <div><h1>盘后筛选工作台</h1><p>完成数据采集、质量确认与盘后分析的单页闭环。</p></div>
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
      </section>

      <section className="workspace-grid">
        <ObservationTable rows={rows} hasAnalyzed={hasAnalyzed} />
      </section>

      <footer className="app-footer"><span>仅用于盘后研究，不执行真实交易。</span><div><span className="legend success">成功</span><span className="legend warning">警告</span><span className="legend">待处理</span></div></footer>
    </main>
  );
}
