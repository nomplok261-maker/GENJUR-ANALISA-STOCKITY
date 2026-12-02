# GENJUR ANALISA STOCKITY

Android analysis assistant for Stockity.

## Scope
- Supported markets only: Crypto IDX and EUR/USD.
- Analysis timeframe: M1.
- Signal evaluation: final 60 seconds of each M5 candle.
- Intended entry: opening of the next M5 candle.
- Intended expiry: 1 minute.
- Exactly eight scoring categories: Trend, Momentum, RSI, MACD, Candlestick, Support / Resistance, Price Action, Volatility.

## Factor weights
- Price Action: 15%.
- The other seven approved categories share the remaining 85% equally (approximately 12.1429% each).
- No additional scoring categories are allowed. EMA calculations belong inside Trend; do not create an EMA category.

## Price Action factor
- Native implementation: `PriceActionAnalyzer` in Kotlin; this Android project has no JavaScript analysis runtime.
- Input is restricted to OHLC candles currently visible on the chart. The scorer does not fetch history or scroll/pan the chart.
- Actual candle count is used. Fewer than 15 usable candles returns BUY 50 / SELL 50, label `Data candle kurang`, and marks the factor unreliable.
- `PriceActionOptions` can omit a clipped first candle, an unwanted last edge candle, and/or the currently forming last candle.
- Swing pivot uses two candles on each side. Default swing lookback is 10; breakout compares the last closed candle with the previous 5 candles.
- Sub-signals: swing structure, close breakout, close position in candle range, and body/wick momentum/rejection.
- BUY and SELL sum to 100; directional score is gradual and capped to 15–85.
- This is currently a pure scoring module. It must be connected to the screen OCR pipeline before it can affect live app scores. Do not fabricate OHLC from uncertain pixels.

## How to validate
- GitHub Actions runs `gradle testReleaseUnitTest` before building the APK.
- For live diagnostics, record one row per Price Action evaluation: timestamp, visible candle count, BUY, SELL, label, and `isReliable`.
- Neutral percentage = evaluations with `abs(BUY - 50) < 1` divided by all reliable evaluations, multiplied by 100.
- Track `Data candle kurang` separately; it indicates insufficient visible data, not a neutral market.
- Compare the score and label against the chart screenshot captured at the same moment. This is a diagnostic, not a guarantee of predictive accuracy.

## Safety and data integrity
- Never fabricate OHLC from uncertain pixels.
- Missing or unreliable factor inputs block a signal.
- Unknown market identity or candle timing means WAIT.
- Analysis assistant only; no automatic trading and no financial advice.

## Build
GitHub Actions builds a signed release APK on push to main and manual dispatch.
