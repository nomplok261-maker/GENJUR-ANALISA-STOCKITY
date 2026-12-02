# GENJUR ANALISA STOCKITY

Android analysis assistant for Stockity.

## Scope
- Supported markets only: Crypto IDX and EUR/USD.
- Analysis timeframe: M1.
- Signal evaluation: final 60 seconds of each M5 candle.
- Intended entry: opening of the next M5 candle.
- Intended expiry: 1 minute.
- Exactly eight scoring categories: Trend, Momentum, RSI, MACD, Candlestick, Support / Resistance, Price Action, Volatility.

No additional scoring categories are allowed. EMA calculations belong inside Trend; do not create an EMA category.

## Safety and data integrity
- Never fabricate OHLC from uncertain pixels.
- Missing or unreliable factor inputs block a signal.
- Unknown market identity or candle timing means WAIT.
- Analysis assistant only; no automatic trading and no financial advice.

## Build
GitHub Actions builds a debug APK on push to main and manual dispatch.
