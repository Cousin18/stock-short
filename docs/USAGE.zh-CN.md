# A股盘后筛选系统使用手册

## 1. 一次性初始化历史数据

BaoStock 只用于首次历史初始化。建议准备至少 500 个自然日，系统策略默认读取最近 300 根交易日 K 线。

```powershell
py -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r tools\requirements-baostock.txt
.\.venv\Scripts\python.exe tools\baostock_bootstrap.py --start 2024-01-01 --end 2026-07-10 --output data\baostock
```

脚本每完成一只股票就更新 `completed.txt`。网络中断后重复执行相同命令即可续传。导出完成后启动爬虫导入 CSV：

```powershell
$env:DB_USER='root'
$env:DB_PASSWORD='你的密码'
$env:BAOSTOCK_BOOTSTRAP_DIR=(Resolve-Path 'data\baostock')
java -jar crawler-app\target\crawler-app-0.1.0-SNAPSHOT.jar
Invoke-RestMethod -Method Post 'http://localhost:8081/api/crawler/jobs?tradeDate=2026-07-10&historyDays=600'
```

导入完成后停止爬虫，清除 `$env:BAOSTOCK_BOOTSTRAP_DIR`，再以东方财富日常模式启动。不要删除 CSV，必要时可重新导入。

## 2. 日常使用

启动爬虫服务和筛选服务：

```powershell
$env:DB_USER='root'
$env:DB_PASSWORD='你的密码'
$env:CRAWLER_SCHEDULE_ENABLED='true'
java -jar crawler-app\target\crawler-app-0.1.0-SNAPSHOT.jar

# 另开一个终端
$env:DB_USER='root'
$env:DB_PASSWORD='你的密码'
java -jar screening-app\target\screening-app-0.1.0-SNAPSHOT.jar
```

打开 `http://localhost:8080`。正常操作顺序：

1. 交易日收盘后点击“启动采集”。页面只采当天增量。
2. 数据质量显示 `PUBLISHED` 且覆盖率不低于 98% 后，点击“运行盘后分析”。
3. 查看按评分降序排列的次日观察池。
4. 回测用于评估策略，不代表次日必须买入；系统不执行实盘交易。

启用定时任务后，工作日 16:30 自动采集。如果系统停机数日，下次任务会从数据库最后一个 `PUBLISHED` 日期的下一天自动补到当天，默认最多补 30 天。超过 30 天建议重新运行 BaoStock 初始化，避免东方财富限频。

## 3. 当前过滤条件

股票必须依次满足：

1. 沪深主板：上交所 `600/601/603/605`，深交所 `000/001/002/003`。
2. 当前上市，排除 ST、`*ST` 和退市风险股票。
3. 上市至少 120 天。
4. 至少有 20 根有效日 K；分析默认最多使用最近 300 根。
5. 最近样本平均每日成交额不低于 5000 万元。
6. 收盘价高于 20 日均线。
7. 5 日均线高于 20 日均线。
8. 当日成交量高于 20 日平均成交量。

若全市场至少 98% 的目标股票没有达到 20 根历史数据，分析会拒绝执行，不会用残缺数据生成观察池。

## 4. 评分和排序

只有通过全部过滤条件的股票才参与评分：

```text
趋势因子   = (收盘价 - SMA20) / SMA20
动量因子   = (SMA5 - SMA20) / SMA20
量能因子   = 当日成交量 / 20日平均成交量 - 1

总分 = clamp(50 + 趋势因子×500 + 动量因子×300 + 量能因子×20, 0, 100)
```

结果按总分从高到低排序，默认返回前 50 只。分数表示趋势、短期动量和放量强度的组合排序，不是上涨概率。

例如：收盘价高于 SMA20 4%，SMA5 高于 SMA20 2%，成交量为均量 1.5 倍，则约为 `50 + 20 + 6 + 10 = 86` 分。

## 5. 可配置参数

| 环境变量 | 默认值 | 含义 |
|---|---:|---|
| `ANALYSIS_HISTORY_BARS` | 300 | 每只股票最多使用的历史 K 线数 |
| `ANALYSIS_TOP_N` | 50 | 观察池最大数量 |
| `ANALYSIS_PARALLELISM` | 8 | TA4J 并行分析数 |
| `ANALYSIS_MINIMUM_AVERAGE_AMOUNT` | 50000000 | 最低平均每日成交额 |
| `CRAWLER_MAXIMUM_BACKFILL_DAYS` | 30 | 自动追补最大自然日数 |
| `EASTMONEY_HISTORY_CONCURRENCY` | 4 | 东方财富历史请求并发数 |
| `EASTMONEY_REQUEST_INTERVAL_MS` | 250 | 请求启动间隔；频繁限流时应调大 |

策略参数应先进行样本外回测再修改。观察池适合次日进一步观察，不应直接等同于买入指令。

## 6. 当前未纳入的过滤项

当前版本尚未过滤行业集中度、大盘趋势、涨停无法成交、公告事件和基本面风险。停牌股票通常因当日无 K 线而影响数据覆盖率。上述条件应在有明确回测证据后再增加，避免堆叠未经验证的规则。
