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
