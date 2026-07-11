#!/usr/bin/env python3
"""Fallback exporter: Sina universe + Tencent qfq daily bars."""

import argparse, csv, json, re, time
from concurrent.futures import ThreadPoolExecutor
from decimal import Decimal
from pathlib import Path
from urllib.parse import urlencode
from urllib.request import Request, urlopen


def get_json(url, params):
    request = Request(url + "?" + urlencode(params), headers={"User-Agent": "Mozilla/5.0", "Referer": "https://finance.sina.com.cn"})
    with urlopen(request, timeout=30) as response:
        return json.loads(response.read().decode("utf-8"))


def main_board(code):
    return bool(re.fullmatch(r"60[0135]\d{3}|00[0123]\d{3}", code))


def universe():
    result = []
    for page in range(1, 60):
        rows = get_json("https://vip.stock.finance.sina.com.cn/quotes_service/api/json_v2.php/Market_Center.getHQNodeData", {"page": page, "num": 100, "sort": "symbol", "asc": 1, "node": "hs_a", "symbol": ""})
        if not rows:
            break
        result.extend(row for row in rows if main_board(row["code"]))
    return result


def history(stock, start, end):
    code, prefix = stock["code"], "sh" if stock["symbol"].startswith("sh") else "sz"
    key = prefix + code
    for attempt in range(3):
        try:
            data = get_json("https://web.ifzq.gtimg.cn/appstock/app/fqkline/get", {"param": f"{key},day,{start},{end},640,qfq"})["data"][key]
            rows = data.get("qfqday") or data.get("day") or []
            return stock, rows, None
        except Exception as error:
            if attempt == 2:
                return stock, [], str(error)
            time.sleep(2 ** attempt)


def ensure(path, header):
    if not path.exists():
        with path.open("w", newline="", encoding="utf-8") as file:
            csv.writer(file).writerow(header)


def export(start, end, output, workers):
    output.mkdir(parents=True, exist_ok=True)
    securities, bars, checkpoint = output / "securities.csv", output / "daily-bars.csv", output / "completed.txt"
    ensure(securities, ["id", "symbol", "name", "market", "board", "risk_warning", "listed", "listed_on"])
    ensure(bars, ["security_id", "trade_date", "open", "high", "low", "close", "volume", "amount", "source_code", "revision"])
    completed = set(checkpoint.read_text(encoding="utf-8").splitlines()) if checkpoint.exists() else set()
    stocks = [stock for stock in universe() if stock["code"] not in completed]
    with securities.open("a", newline="", encoding="utf-8") as sf, bars.open("a", newline="", encoding="utf-8") as bf, checkpoint.open("a", encoding="utf-8") as cf, ThreadPoolExecutor(max_workers=workers) as pool:
        sw, bw = csv.writer(sf), csv.writer(bf)
        failures = []
        for index, (stock, rows, error) in enumerate(pool.map(lambda s: history(s, start, end), stocks), 1):
            if error:
                failures.append(f"{stock['code']}: {error}")
                print(f"[{index}/{len(stocks)}] {stock['code']} failed: {error}", flush=True)
                continue
            if not rows:
                continue
            code, name = stock["code"], stock["name"].replace(",", "")
            sw.writerow([int(code), code, name, "SSE" if code.startswith("6") else "SZSE", "MAIN", "ST" in name.upper() or "退" in name, True, rows[0][0]])
            for date, open_, close, high, low, volume, *_ in rows:
                shares = int(Decimal(volume) * 100)
                amount = Decimal(shares) * sum(map(Decimal, [open_, high, low, close])) / 4
                bw.writerow([int(code), date, open_, high, low, close, shares, amount.quantize(Decimal("0.01")), "TENCENT", 1])
            sf.flush(); bf.flush(); cf.write(code + "\n"); cf.flush()
            print(f"[{index}/{len(stocks)}] {code} {len(rows)} bars", flush=True)
    if failures:
        (output / "failures.txt").write_text("\n".join(failures), encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--start", required=True)
    parser.add_argument("--end", required=True)
    parser.add_argument("--output", type=Path, default=Path("raw-data/tencent"))
    parser.add_argument("--workers", type=int, default=4)
    args = parser.parse_args()
    export(args.start, args.end, args.output, args.workers)
