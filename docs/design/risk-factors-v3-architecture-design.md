# 风险因子 V3 详细架构设计

## 0. 概述

本设计在现有 `Source Adapter -> CrawlerPipeline -> MarketDataRepository -> AfterCloseAnalysisService` 链路上增加风险数据，不另建爬虫服务。覆盖共享数据模型、采集契约、分析流程、部署迁移和验收闭环。

关键约束：

- 东方财富快照追加 `f8` 换手率、`f20` 总市值、`f21` 流通市值。
- 东方财富历史K线现有 `fields2=f51...f61`，解析末列换手率；历史市值不使用当前股本回算，缺失时保持 `NULL`。
- 腾讯历史数据继续可用；没有换手率/市值时相关因子为中性分，不阻断筛选。
- 不伪造大盘、行业数据；指数行情和行业映射未入库前，不启用市场/行业同步因子。
- 单库项目，仅提供 MySQL 迁移。

## 1. 共享数据模型

新增 Flyway 文件 `market-storage-mysql/src/main/resources/db/migration/V2__daily_risk_metrics.sql`：

```sql
ALTER TABLE market_daily_bar
    ADD COLUMN turnover_rate DECIMAL(12,6) NULL COMMENT '换手率，百分数，如2.35表示2.35%',
    ADD COLUMN total_market_cap DECIMAL(24,2) NULL COMMENT '总市值，元',
    ADD COLUMN circulating_market_cap DECIMAL(24,2) NULL COMMENT '流通市值，元';

CREATE INDEX idx_daily_bar_risk_snapshot
    ON market_daily_bar (trade_date, security_id, turnover_rate, circulating_market_cap);
```

Java 模型 `DailyBar` 同步增加三个可空 `BigDecimal` 字段。所有非东方财富数据源写 `NULL`，避免错误推导。

## 2. 采集与标准化契约

`EastMoneyMarketDataSource` 快照字段调整为：

```text
f2,f5,f6,f8,f12,f14,f15,f16,f17,f20,f21
```

`EastMoneyResponseParser`：

- 快照：`f8 -> turnoverRate`、`f20 -> totalMarketCap`、`f21 -> circulatingMarketCap`。
- 历史K线：`f61 -> turnoverRate`；总市值和流通市值为 `NULL`。
- `-`、空值、非数字统一转 `NULL`，不丢弃有效K线。
- 市值必须大于0；换手率合法范围 `[0, 100]`，越界作为缺失值。

`CrawlerPipeline` 和现有批次发布规则不变，风险字段不作为发布硬门槛，避免东方财富限频导致主行情不可用。

## 3. 仓储契约

`MarketDataRepository.findDailyBars` 继续作为唯一分析读取接口，不增加单独查询，避免N+1。

`MySqlMarketRepository.saveDailyBars` 的幂等更新增加：

```sql
turnover_rate = COALESCE(VALUES(turnover_rate), turnover_rate),
total_market_cap = COALESCE(VALUES(total_market_cap), total_market_cap),
circulating_market_cap = COALESCE(VALUES(circulating_market_cap), circulating_market_cap)
```

这样腾讯先写K线、东方财富后补快照时可以增量补齐，东方财富临时缺字段时不会覆盖已有值。

## 4. 风险因子与权重

新增/完善以下因子，所有因子统一为“值越大越好”，再做候选池百分位：

| 因子 | 计算 | 风险处理 |
|---|---|---|
| `ma20BiasRisk` | `-abs(close / MA20 - 1)` | 远离MA20扣分 |
| `upStreakRisk` | `-连续上涨天数` | 连涨越久扣分 |
| `pullbackRisk` | `-过去20日最小回撤不足度` | 一路不回调扣分 |
| `stagnationRisk` | 放量且3日价格停滞时为负 | 高位放量滞涨扣分 |
| `macdDecayRisk` | MACD柱当前值减前一日值，并按价格归一 | 红柱缩短扣分 |
| `tailRisk` | `-(ATR/close + 下行波动率 + 最大跳空)` | 补跌/尾部风险扣分 |
| `turnoverPulse` | `当日换手率 / 20日换手率中位数` | 衡量短期换手脉冲，避免市值天然偏差 |
| `turnoverPersistence` | `5日平均换手率 / 20日平均换手率` | 区分持续活跃与单日异常 |
| `turnoverAcceleration` | `3日均换手率 / 10日均换手率` | 识别资金参与加速或快速退潮 |
| `turnoverPriceQuality` | 近3日换手增量与收益、振幅组合 | 放量上涨加分，放量滞涨/下跌扣分 |
| `capitalParticipation` | `amount / circulating_market_cap` | 资金参与强度 |
| `smallCapVolatilityRisk` | 小流通市值分位与高ATR联合惩罚 | 小盘高波动组合扣分 |

数据缺失规则：某因子全市场缺失则不参与当日权重；个股缺失取该因子候选池中位数。剩余权重按比例归一到100分。

硬过滤新增：

- 主板单日涨幅 `>= 9.5%` 继续排除。
- `MA20` 正乖离超过 `15%` 排除，默认值可配置为 `ANALYSIS_MAX_MA20_BIAS=0.15`；主板盘后短线不追逐远离成本区的加速段。
- 连续上涨超过8个交易日不硬排除，只进行风险扣分，避免错杀强趋势。

## 5. 关键流程

```mermaid
sequenceDiagram
    participant EM as 东方财富
    participant C as Crawler Core
    participant DB as MySQL
    participant A as Analysis Service
    EM->>C: 行情+换手率+市值
    C->>C: 标准化/范围校验
    C->>DB: 幂等补齐 market_daily_bar
    A->>DB: 一次读取300日K线和风险字段
    A->>A: TA4J指标+风险因子+缺失值中性化
    A->>A: 横截面百分位和动态权重
    A->>DB: 保存评分、价格和高分/风险原因
```

异常分支：东方财富失败时使用腾讯K线继续分析，换手率与市值因子自动降级为中性，不影响批次完成。

## 6. 配置与部署

新增配置：

```yaml
analysis:
  max-ma20-bias: ${ANALYSIS_MAX_MA20_BIAS:0.15}
  max-turnover-pulse: ${ANALYSIS_MAX_TURNOVER_PULSE:3.0}
  min-turnover-persistence: ${ANALYSIS_MIN_TURNOVER_PERSISTENCE:1.05}
```

部署顺序：停止8080/8081 -> 执行V2迁移 -> 启动爬虫 -> 对最新交易日补采东方财富快照 -> 启动筛选服务 -> 新批次验证。V2仅新增可空列和索引，回滚可删除索引及三列；历史K线不需迁移。

## 7. 闭环与验收对账

| 流程 | 字段支撑 | 索引/持久化 | 异常分支 |
|---|---|---|---|
| 快照采集 | f8/f20/f21 | V2三列+索引 | 非数字转NULL |
| 多源补齐 | 可空风险字段 | COALESCE幂等更新 | 腾讯数据不被覆盖 |
| 风险评分 | 9项新增/完善因子 | factors_json | 缺失中性化、权重归一 |
| 页面解释 | closePrice+动态原因 | screening_result | 缺失项不展示 |

验收标准：

1. 解析器测试覆盖正常值、`-`、越界换手率。
2. 仓储测试证明后补东方财富字段且NULL不覆盖旧值。
3. 单元测试证明一路上涨、远离MA20、放量滞涨、MACD柱缩短会降低评分。
4. 单元测试证明小市值高ATR低于同趋势的大市值低ATR股票。
5. 东方财富不可用时全量分析仍成功。
6. 真实交易日批次中换手率/市值覆盖率、分数分布和动态原因可查询验证。

## 8. 短线周期统一规约

系统目标是T日收盘筛选、T+1观察，因此全部信号按以下周期分工：

| 周期 | 用途 |
|---|---|
| 1日 | 当日换手脉冲、涨停接近度、跳空和K线异常 |
| 3日 | 资金加速、放量滞涨、MACD柱变化、短线收益质量 |
| 5日 | 短线动量、换手持续性、连续上涨与回调充分度 |
| 10日 | 短线趋势确认、波动和下行风险基线 |
| 20日 | 个股自身常态基线、MA20成本区、ATR和换手中位数 |
| 60日 | 仅作为中期位置/高位背景，不作为买入触发 |

现有技术指标同步短线化：

| 指标组 | V3短线定义 |
|---|---|
| 趋势 | MA5/MA10/MA20排列、MA5与MA10斜率；MA60仅判断是否处于中期高位 |
| 动量 | ROC3、ROC5、ROC10加权；5日涨幅过大时反向惩罚 |
| MACD | 标准12/26/9保留，但重点使用最近3日柱体斜率和是否连续缩短 |
| RSI | RSI6作为短线强弱、RSI12确认；RSI6超过85不再加分并触发过热惩罚 |
| 量能 | 当日/20日量比、3日/20日量比、5日量能持续性 |
| 波动 | ATR10/收盘价、10日下行波动率、近5日最大跳空 |
| 价格位置 | 距20日高点与MA20距离；距60日高点只作高位风险背景 |
| 回撤 | 近10日和20日回撤；完全无回调与突然深跌都扣分 |
| 流动性 | 5日平均成交额只作成交能力门槛，评分使用换手脉冲和资金参与率 |

最终分数仍做当日横截面百分位，避免不同股票价格、市值和波动尺度直接相加。短线因子合计权重80%，20/60日背景及尾部风险合计权重20%。

换手率不采用全市场固定最佳区间。先对每只股票用自身20日中位数标准化，再对当日候选池做横截面百分位。规则为：

- `turnoverPulse < 1`：资金参与降温，扣分。
- `1.2 <= turnoverPulse <= 2.2` 且近3日价格温和上涨：短线量价配合，加分。
- `turnoverPulse > 3`：异常分歧，默认扣分。
- 换手激增但近3日涨幅小于1%：放量滞涨，明显扣分。
- 换手激增且收盘下跌：疑似派发，强扣分。
- 5日换手持续高于20日基线但当日未极端放量：持续活跃，加分。
- 缺失换手率时相关因子中性化，绝不使用成交额假冒换手率。

## 9. 暂不实施

市场环境和行业相对强弱本期不实施：当前 `security` 无行业映射，数据库无上证指数/深证成指日线。后续应先增加指数证券和行业分类快照，再加入相对强弱，不能用个股横截面替代。
