#!/usr/bin/env python3
"""Export BaoStock main-board history into the crawler's normalized CSV format."""

import argparse
import csv
import re
import socket
import time
from pathlib import Path


def is_main_board(code: str) -> bool:
    return bool(re.fullmatch(r"sh\.60[0135]\d{3}|sz\.00[0123]\d{3}", code))


def rows(result):
    while result.error_code == "0" and result.next():
        yield dict(zip(result.fields, result.get_row_data()))


def query_with_retry(bs, code: str, start: str, end: str):
    for attempt in range(3):
        result = bs.query_history_k_data_plus(
            code,
            "date,code,open,high,low,close,volume,amount,tradestatus,isST",
            start_date=start,
            end_date=end,
            frequency="d",
            adjustflag="3",
        )
        data = [row for row in rows(result) if row["tradestatus"] == "1" and row["close"]]
        if result.error_code == "0":
            return data
        if attempt < 2:
            time.sleep(5 * (attempt + 1))
    raise RuntimeError(f"{code}: {result.error_msg}")


def ensure_csv(path: Path, header):
    if not path.exists():
        with path.open("w", newline="", encoding="utf-8") as file:
            csv.writer(file).writerow(header)


def export(start: str, end: str, output: Path):
    socket.setdefaulttimeout(30)
    import baostock as bs

    output.mkdir(parents=True, exist_ok=True)
    security_file = output / "securities.csv"
    bar_file = output / "daily-bars.csv"
    checkpoint_file = output / "completed.txt"
    ensure_csv(security_file, ["id", "symbol", "name", "market", "board", "risk_warning", "listed", "listed_on"])
    ensure_csv(bar_file, ["security_id", "trade_date", "open", "high", "low", "close", "volume", "amount", "source_code", "revision"])
    completed = set(checkpoint_file.read_text(encoding="utf-8").splitlines()) if checkpoint_file.exists() else set()

    login = bs.login()
    if login.error_code != "0":
        raise RuntimeError(login.error_msg)
    failures = []
    try:
        universe = [row for row in rows(bs.query_all_stock(end)) if is_main_board(row["code"])]
        with security_file.open("a", newline="", encoding="utf-8") as securities, bar_file.open("a", newline="", encoding="utf-8") as bars, checkpoint_file.open("a", encoding="utf-8") as checkpoint:
            security_writer, bar_writer = csv.writer(securities), csv.writer(bars)
            for index, stock in enumerate(universe, 1):
                code = stock["code"]
                if code in completed:
                    continue
                try:
                    history = query_with_retry(bs, code, start, end)
                    if not history:
                        continue
                    symbol = code.split(".")[1]
                    security_id = int(symbol)
                    security_writer.writerow([security_id, symbol, stock["code_name"].replace(",", ""), "SSE" if code.startswith("sh.") else "SZSE", "MAIN", history[-1]["isST"] == "1", True, history[0]["date"]])
                    for row in history:
                        bar_writer.writerow([security_id, row["date"], row["open"], row["high"], row["low"], row["close"], row["volume"], row["amount"], "BAOSTOCK", 1])
                    securities.flush(); bars.flush()
                    checkpoint.write(code + "\n"); checkpoint.flush()
                    print(f"[{index}/{len(universe)}] {code} {len(history)} bars")
                except Exception as error:
                    failures.append(f"{code}: {error}")
    finally:
        bs.logout()
    if failures:
        (output / "failures.txt").write_text("\n".join(failures), encoding="utf-8")
        raise RuntimeError(f"{len(failures)} symbols failed; rerun to resume")


def main():
    parser = argparse.ArgumentParser(description="Export free BaoStock history for Shanghai/Shenzhen main boards")
    parser.add_argument("--start", required=True, help="YYYY-MM-DD")
    parser.add_argument("--end", required=True, help="trading date YYYY-MM-DD")
    parser.add_argument("--output", default="data/baostock", type=Path)
    args = parser.parse_args()
    export(args.start, args.end, args.output)


if __name__ == "__main__":
    main()
