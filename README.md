# 任意碼 (anyqr)

Personal Android QR / barcode scanner. One app handles many daily scan
contexts — dining log, transit ticket, paper voucher, e-invoice, URL,
WiFi, contact card.

## Stack

Kotlin · Jetpack Compose · Material 3 · Hilt · CameraX · ML Kit
(Barcode + Chinese Text) · Room · DataStore.

`min SDK 33`, `target 35`, package `tw.aidaris.anyqr`.

## Build

```bash
export ANDROID_HOME=$HOME/Library/Android/sdk
./gradlew :app:assembleDebug :app:testDebugUnitTest
$ANDROID_HOME/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Documentation

- [docs/features.md](docs/features.md) — user-facing features
- [docs/architecture.md](docs/architecture.md) — module / data-flow map
- [docs/design-decisions.md](docs/design-decisions.md) — non-obvious design choices and the why
- [docs/einvoice.md](docs/einvoice.md) — Taiwan e-invoice format + lottery rules
- [docs/development.md](docs/development.md) — build / test / common pitfalls

## License

MIT (see [LICENSE](LICENSE)).
