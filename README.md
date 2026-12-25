# debank

Unofficial, lightweight Android client for T-Bank (Т-Банк) for personal use.
Native Kotlin + Jetpack Compose, no ads, no analytics, no bloat.

> Not affiliated with, endorsed by, or sponsored by T-Bank. Uses an undocumented
> mobile API that can change at any time. See `README.md` for the risk
> model and the roadmap.

- **Target device:** Android 10 (API 29), Huawei EMUI 12, GMS available
- **MVP:** cards, balance, operation history, payment receipts, transfer by phone,
  payment by QR
- **Status:** Phase 1 verified on the target device. Phase 2 (transfer by phone:
  payment journal/state machine, recipient resolution, commission quote, signed
  `/v1/pay`, confirmation, receipt PDF open/share/save) is implemented and covered
  by offline tests, with live PDF receipt/documents checks verified on device; live
  transfer checks are pending. Phase 3 (QR payments: CameraX/ZXing scanner, GOST +
  bank-resolved QR flow, legal requisites/NDS/comment and bill provider forms,
  shared confirm/code/journal pipeline) is implemented and covered by offline
  tests; a live QR payment completed on device (session 020). Phase 4 hardening is
  implemented: R8/resource shrinking, minimal runtime dependencies/permissions,
  backup/data-extraction exclusions, license notices screen, no release debug
  logging, signed release APK (~5 MB), and tag `v0.1.0`; the full manual EMUI 12
  release matrix still needs a connected device.

## Docs

- [`README.md`](README.md) — main technical document and roadmap
- [`.sessions/`](.sessions/) — short progress notes (read `README.md` there)

## Build

```sh
./gradlew --no-daemon :core:test :cli:test :app:testDebugUnitTest :app:assembleDebug
```

Requires JDK 17 and Android SDK at `ANDROID_HOME` (see `README.md` §11 Toolchain).

## Android app (Phase 1–4)

```sh
export JAVA_HOME=~/Tools/jdk
export ANDROID_HOME=~/Tools/android-sdk
./gradlew --no-daemon :core:test :cli:test :app:testDebugUnitTest :app:assembleDebug
./gradlew --no-daemon :app:assembleRelease   # signed via untracked keystore.properties
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The app stores the session encrypted (Android Keystore AES-256-GCM, StrongBox
preferred with TEE/software fallback), caches accounts/cards/operations in Room,
and supports optional biometric/device-PIN app lock (on cold start and after 60 s
in background). Phase 2 adds transfers by phone (recipient resolution + bank
picker, commission quote, confirm sheet, SMS/PIN confirmation, persisted payment
journal with unknown-outcome reconciliation) and cached PDF receipts
(open/share/save). Phase 3 adds "Оплата по QR": CameraX/ZXing scanner with manual
paste fallback, QR resolve-first flow, legal-transfer form (required comment, NDS
322/323, automatic `bank_info` fill) and bill provider forms, using the same
commission/confirm/code/payment-journal pipeline. Phase 4 adds release hardening:
R8 minification + resource shrinking, a License notices screen (Settings → About),
backup/device-transfer exclusion, minimal permissions, `FLAG_SECURE` globally, and
no debug logging in release builds. Reference article extract:
``.

## CLI (Phase 0)

```sh
./gradlew --no-daemon :cli:installDist
cli/build/install/cli/bin/cli --help
cli/build/install/cli/bin/cli login --phone +7XXXXXXXXXX
cli/build/install/cli/bin/cli accounts
```

The session is stored at `~/.config/debank/session.json` (0600); payment attempts
are stored next to it as `<session>.attempts.json`. Payments require `--yes` and
never auto-retry: after an unknown outcome use `pay-retry --key KEY --yes`.
QR commands: `qr-resolve --qr-file FILE` (or `--qr TEXT`) and `pay-qr` follow the
same resolve-first/unsupported rules as the app (`ST0001…` GOST or bank-resolved
bill QR; unknown QR is rejected without a payment request).
