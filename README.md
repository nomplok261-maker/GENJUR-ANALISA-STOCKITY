# GENJUR AI – ANALISA STOCKITY

A separate copy of the original **GENJUR AI Stockity NEW Build 320** Android application.

## Copy source
- Source repository: https://github.com/nomplok261-maker/GENJUR-AI-STOCKITY
- Source branch: main
- Source commit: 0cccacd0cd7141ee0d6f006dd1548bd8bf258d7a
- The original application source, floating panel, screen reader, OCR, signal engines, UI resources and unit tests are copied without strategy rewrites.

## Separate installation
- Application label: GENJUR AI – Analisa Stockity
- Application ID: `com.genjur.analisa.stockity.v100`
- Source application ID: `com.genjur.stokityrobot.next`
- Different application IDs allow both APKs to be installed side by side.
- Initial copied version: 1.0.0 (versionCode 1).

## Build
Pushes to `develop/v1.0.1` run the original unit tests and build a debug APK. The APK is published as a GitHub Actions artifact.

## Important
The original source updater checks the package name in its update manifest. This copied app uses a different package name, so it will not install updates intended for the original app. A separate update manifest/release channel should be configured for this copy before enabling automatic updates.
