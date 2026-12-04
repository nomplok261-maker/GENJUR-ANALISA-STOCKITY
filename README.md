# GENJUR AI – Stockity ROBOT

## Version baseline
- Restored source baseline: `v1.0.24`.
- The Android Build workflow assigns the next release version from the latest Git tag and publishes the signed APK automatically on pushes to `main`.

Android floating assistant prototype for on-screen chart reading.

## Prototype scope
- Floating, draggable overlay panel with a robot-inspired UI.
- Android screen capture consent flow (MediaProjection) and OCR via ML Kit.
- Market text extraction from the currently visible screen; no market priority list.
- Stale signal reset when market text changes or becomes unrecognized.
- Signal status BUY / SELL / WAIT with score and factor breakdown placeholders.
- This is an experimental visual-reading tool, not financial advice or an auto-trader.

## Build
GitHub Actions builds the debug APK on pushes to main and manual workflow dispatch.

## Release signing
The release workflow creates and stores an encrypted signing keystore in this private repository when the three signing secrets are configured. Public update releases are only published from a signed release APK.

## Update publishing
The public updater repository is `genjur84/GENJUR-STOKITY-UPDATES`; publishing requires the `UPDATE_REPO_TOKEN` Actions secret.


## v0.5.50 screen-source safeguards
- Identify the foreground app using Android Usage Access and the confirmed Stockity package ID: `com.stockity.trading`; do not require Stockity branding inside the chart OCR.
- When Stockity is not the foreground app, or Usage Access is unavailable, clear the market and candle stabilizers and publish WAIT.
- The floating panel clears stale market, payout, score, and factor values for both inactive-Stockity and missing-Usage-Access states.
- RSI/MACD remain unavailable until validated OHLC data exists; pixel-derived estimates are not displayed as indicators.
- Target compatibility reference: Stockity Android 8.8.0. The app/package identity is based on the supplied Google Play link; chart OCR and candle detection still require device testing.
- This is a conservative foreground-app guard, not a guarantee of broker identity or trading readiness. Validate on the target device before relying on any output.
