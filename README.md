# debank

Unofficial, lightweight Android client for T-Bank (Т-Банк) for personal use.
Native Kotlin + Jetpack Compose, no ads, no analytics, no telemetry, no bloat.

> **Disclaimer.** This project is not affiliated with, endorsed by, or sponsored
> by T-Bank (АО «Т-Банк»). It speaks to an undocumented mobile API that can change
> or break at any time. Using an unofficial client carries a non-zero risk of
> account restrictions or extra verification requests. Use it only with your own
> account, at your own risk, and under the terms of the MIT license (no warranty).
> No T-Bank trademarks, logos, or app assets are included.

## Screenshots

<table>
  <tr>
    <td align="center"><img src="screenshots/home-light.png" width="240" alt="Home screen, light theme" /><br /><sub>Home · light</sub></td>
    <td align="center"><img src="screenshots/operations-light.png" width="240" alt="Operations history" /><br /><sub>Operations</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="screenshots/payments-light.png" width="240" alt="Payments, transfers and receipts" /><br /><sub>Payments and receipts</sub></td>
    <td align="center"><img src="screenshots/home-dark.png" width="240" alt="Home screen, dark theme" /><br /><sub>Home · dark</sub></td>
  </tr>
</table>

<sub>All screenshots use synthetic demo data.</sub>

## Features

- **Cards and accounts** — total balance, accounts, attached cards, offline cache
- **Operations** — history for 7/30/90 days, search, day groups, operation detail
- **Receipts** — PDF payment receipts: open, share, save
- **Transfers by phone** — T-Bank / SBP recipient resolution, bank picker when
  ambiguous, commission quote, confirmation sheet, SMS/PIN confirmation, persisted
  payment journal with unknown-outcome reconciliation
- **QR payments** — CameraX + ZXing scanner with manual paste fallback, GOST
  `ST0001…` legal-transfer form and bill provider forms (resolve-first; unknown QR
  is rejected without a payment request)
- **Security** — Android Keystore-encrypted session (AES-256-GCM, StrongBox
  preferred with TEE/software fallback), optional biometric/device-PIN app lock,
  `FLAG_SECURE`, backups/device transfer disabled, strict TLS with pinned RU CA
  certificates scoped to T-Bank hosts, no debug logging in release builds
- **Interface** — Russian Material 3 UI, light/dark/system theme, interface
  customization (tabs, sections, quick actions, account order/visibility, large
  balance focus, card/account styles), privacy masking
- **CLI** — JVM protocol tool for login, accounts, operations, receipts,
  phone transfers, QR payments and `pay-retry`

## Status

MVP is implemented: cards/balance, operations, PDF receipts, transfer by phone, and
GOST QR payments. Phase 4 release hardening and the UI/UX design pass (D1–D3) are
implemented and covered by unit/build verification. The final manual device
checklist (D4) remains pending.

## Project files

- [`SECURITY.md`](SECURITY.md) — vulnerability reporting and secret-handling rules
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — build/test rules and contribution guidelines
- [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) — reference projects and dependency licenses

## Build

Requirements: JDK 17 and an Android SDK with platform `android-37.2`, build-tools
`37.0.0`, and platform-tools. Set `JAVA_HOME` and `ANDROID_HOME` (or create an
untracked `local.properties` with `sdk.dir=...`).

```sh
./gradlew --no-daemon :core:test :cli:test :app:testDebugUnitTest :app:assembleDebug
```

Install the debug APK on a device:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release builds use R8 minification and resource shrinking. Signing is configured
through an untracked `keystore.properties` at the repo root with `storeFile`,
`storePassword`, `keyAlias`, and `keyPassword` — never commit a keystore or these
credentials.

## CLI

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

## Security

Never share session files, cookies, tokens, SMS/TOTP/PIN codes, phone numbers, or
real card/account data in issues, logs, commits, or screenshots. Logout is
local-only; server-side token revocation is not verified. See [`SECURITY.md`](SECURITY.md).

## License

[MIT](LICENSE) © 2026 Lkaoof
