#!/usr/bin/env python3
"""Incrementally load free BaoStock main-board history directly into MySQL."""

import argparse
import os
import re
import socket
import time
from datetime import date, timedelta
from decimal import Decimal, InvalidOperation


FIELDS = "date,code,open,high,low,close,volume,amount,turn,tradestatus,isST"


def is_main_board(code: str) -> bool:
    return bool(re.fullmatch(r"sh\.60[0135]\d{3}|sz\.00[0123]\d{3}", code))


def rows(result):
    while result.error_code == "0" and result.next():
        yield dict(zip(result.fields, result.get_row_data()))


def valid_bar(row) -> bool:
    try:
        open_price, high, low, close = (Decimal(row[key]) for key in ("open", "high", "low", "close"))
        volume, amount = Decimal(row["volume"] or "0"), Decimal(row["amount"] or "0")
        turnover = Decimal(row["turn"]) if row.get("turn") else Decimal("0")
        return (min(open_price, high, low, close) > 0 and high >= max(open_price, low, close)
                and low <= min(open_price, high, close) and volume >= 0 and amount >= 0 and turnover >= 0)
    except (InvalidOperation, KeyError, TypeError):
        return False


def query_with_retry(bs, code: str, start: str, end: str):
    for attempt in range(3):
        result = bs.query_history_k_data_plus(
            code, FIELDS, start_date=start, end_date=end, frequency="d", adjustflag="3"
        )
        data = [row for row in rows(result) if row["tradestatus"] == "1" and row["close"]]
        if result.error_code == "0":
            invalid = [row["date"] for row in data if not valid_bar(row)]
            if invalid:
                raise ValueError(f"{code}: invalid bars on {','.join(invalid[:5])}")
            return data
        if attempt < 2:
            time.sleep(5 * (attempt + 1))
    raise RuntimeError(f"{code}: {result.error_msg}")


def next_start(connection, security_id: int, requested_start: str) -> str:
    with connection.cursor() as cursor:
        cursor.execute(
            "SELECT MAX(trade_date) FROM market_daily_bar WHERE security_id=%s AND source_code='BAOSTOCK'",
            (security_id,),
        )
        latest = cursor.fetchone()[0]
    return max(date.fromisoformat(requested_start), latest + timedelta(days=1) if latest else date.min).isoformat()


def save_stock(connection, stock, history):
    code = stock["code"]
    symbol = code.split(".")[1]
    security_id = int(symbol)
    market = "SSE" if code.startswith("sh.") else "SZSE"
    with connection.cursor() as cursor:
        cursor.execute(
            """
            INSERT INTO security(id,symbol,name,market,board,risk_warning,listed,listed_on)
            VALUES(%s,%s,%s,%s,'MAIN',%s,TRUE,%s)
            ON DUPLICATE KEY UPDATE name=VALUES(name),risk_warning=VALUES(risk_warning),listed=TRUE
            """,
            (security_id, symbol, stock["code_name"], market, history[-1]["isST"] == "1", history[0]["date"]),
        )
        cursor.executemany(
            """
            INSERT INTO market_daily_bar(
              security_id,trade_date,open_price,high_price,low_price,close_price,volume,amount,
              source_code,revision,turnover_rate)
            VALUES(%s,%s,%s,%s,%s,%s,%s,%s,'BAOSTOCK',1,%s)
            ON DUPLICATE KEY UPDATE open_price=VALUES(open_price),high_price=VALUES(high_price),
              low_price=VALUES(low_price),close_price=VALUES(close_price),volume=VALUES(volume),
              amount=VALUES(amount),turnover_rate=VALUES(turnover_rate)
            """,
            [
                (
                    security_id, row["date"], row["open"], row["high"], row["low"], row["close"],
                    int(float(row["volume"] or 0)), row["amount"] or 0, row["turn"] or None,
                )
                for row in history
            ],
        )
        cursor.executemany(
            """
            INSERT INTO security_status_daily(security_id,trade_date,suspended,risk_warning,limit_up)
            VALUES(%s,%s,FALSE,%s,FALSE)
            ON DUPLICATE KEY UPDATE suspended=FALSE,risk_warning=VALUES(risk_warning)
            """,
            [(security_id, row["date"], row["isST"] == "1") for row in history],
        )
    connection.commit()


def publish_batches(connection, start: str, end: str):
    with connection.cursor() as cursor:
        cursor.execute(
            "SELECT COUNT(*) FROM security WHERE board='MAIN' AND market IN ('SSE','SZSE') AND listed=TRUE AND risk_warning=FALSE"
        )
        expected = cursor.fetchone()[0]
        cursor.execute(
            """
            SELECT trade_date,COUNT(DISTINCT security_id) FROM market_daily_bar
            WHERE source_code='BAOSTOCK' AND trade_date BETWEEN %s AND %s GROUP BY trade_date
            """,
            (start, end),
        )
        for trade_date, actual in cursor.fetchall():
            status = "PUBLISHED" if expected and actual / expected >= 0.98 else "REJECTED"
            cursor.execute(
                """
                INSERT INTO dataset_batch(dataset_version,trade_date,status,expected_count,actual_count,created_at)
                VALUES(%s,%s,%s,%s,%s,NOW(6))
                ON DUPLICATE KEY UPDATE status=VALUES(status),expected_count=VALUES(expected_count),
                  actual_count=VALUES(actual_count)
                """,
                (f"{trade_date}-BAOSTOCK-R1", trade_date, status, expected, actual),
            )
    connection.commit()


def load(start: str, end: str, connection, only_symbol=None):
    socket.setdefaulttimeout(30)
    import baostock as bs

    login = bs.login()
    if login.error_code != "0":
        raise RuntimeError(login.error_msg)
    failures = []
    try:
        universe = [row for row in rows(bs.query_all_stock(end)) if is_main_board(row["code"])]
        if only_symbol:
            universe = [stock for stock in universe if stock["code"] == only_symbol]
        for index, stock in enumerate(universe, 1):
            code = stock["code"]
            security_id = int(code.split(".")[1])
            effective_start = next_start(connection, security_id, start)
            if effective_start > end:
                print(f"[{index}/{len(universe)}] {code} already complete", flush=True)
                continue
            try:
                history = query_with_retry(bs, code, effective_start, end)
                if not history:
                    print(f"[{index}/{len(universe)}] {code} no trading data", flush=True)
                    continue
                save_stock(connection, stock, history)
                print(f"[{index}/{len(universe)}] {code} saved {len(history)} bars", flush=True)
            except Exception as error:
                connection.rollback()
                failures.append(f"{code}: {error}")
                print(f"[{index}/{len(universe)}] {code} failed: {error}", flush=True)
    finally:
        bs.logout()
    publish_batches(connection, start, end)
    if failures:
        raise RuntimeError(f"{len(failures)} symbols failed; rerun the same command to resume")


def main():
    parser = argparse.ArgumentParser(description="Load free BaoStock history directly into MySQL")
    parser.add_argument("--start", required=True, help="YYYY-MM-DD")
    parser.add_argument("--end", required=True, help="YYYY-MM-DD")
    parser.add_argument("--symbol", help="optional BaoStock code such as sh.600519")
    parser.add_argument("--host", default=os.getenv("DB_HOST", "localhost"))
    parser.add_argument("--port", default=int(os.getenv("MYSQL_PORT", "3306")), type=int)
    parser.add_argument("--user", default=os.getenv("DB_USER", "root"))
    parser.add_argument("--password", default=os.getenv("DB_PASSWORD", ""))
    parser.add_argument("--database", default=os.getenv("DB_NAME", "stock_screening"))
    args = parser.parse_args()

    import pymysql

    connection = pymysql.connect(
        host=args.host, port=args.port, user=args.user, password=args.password,
        database=args.database, charset="utf8mb4", autocommit=False,
    )
    try:
        load(args.start, args.end, connection, args.symbol)
    finally:
        connection.close()


if __name__ == "__main__":
    main()
