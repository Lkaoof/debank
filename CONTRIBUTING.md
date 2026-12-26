# Contributing

Thanks for your interest in debank. This is an unofficial, personal-use client for
an undocumented API, so correctness and safety matter more than feature count.

## Before you start

- Review the protocol, payment-journal, and security code plus their tests before
  changing behavior; the hard rules below are non-negotiable.
- Use GitHub issues for bugs and ideas; report security problems privately per
  [`SECURITY.md`](SECURITY.md). Do not paste session files, tokens, cookies,
  SMS/TOTP/PIN codes, phone numbers, or real card/account data.

## Build and test

Requirements: JDK 17 and Android SDK with platform `android-37.2`, build-tools
`37.0.0`, and platform-tools (`JAVA_HOME` + `ANDROID_HOME`, or `local.properties`).

```sh
./gradlew --no-daemon :core:test :cli:test :app:testDebugUnitTest :app:assembleDebug --console=plain
```

Run the full command before opening a pull request. Tests must stay offline and
must never call the real bank API or execute a real payment.

## Hard rules

- **No secrets anywhere:** never commit/log/print tokens, cookies, passwords,
  SMS/TOTP/PIN or confirmation codes, phone numbers, or real card/account/device
  data. Tests and fixtures must use synthetic placeholders (`+7XXXXXXXXXX`,
  `40702810000000000001`, etc.). Never share the session file or attempts file.
- **Never auto-retry `POST /v1/pay`:** `userPaymentId` is the idempotency key.
  HTTP ≥ 500 or transport error must surface as an unknown outcome; keep the
  persisted attempt and reconcile with the same key and identical parameters.
  Confirmation codes get 3 attempts. Payments require explicit user confirmation
  (`--yes` in CLI, confirm sheet in the app). Do not execute live payments in
  tests or without the account owner's approval.
- **Protocol fidelity:** do not "improve" encodings, field names, or constants.
  `PayProtocol`, `PyUrl`, and `PyJson` must stay byte-compatible with the Python
  reference; `APP_VERSION=7.31.6` is part of the signed `/v1/pay` body.
  `paymentType` belongs only in `payment_commission`. `paidByPhoto="QR"` only for
  legal QR. Unknown/SBP merchant QR must stay "unsupported" rather than guessing.
- **Network limits:** only the hardcoded `*.t-bank-app.ru` hosts; normal TLS
  validation with the pinned RU CAs scoped to T-Bank domains; never trust-all;
  no proxies/VPN, no polling, ≤ 1 rps per host, no analytics/telemetry/cloud.
- **Strict JSON guard:** preserve `Envelope.unwrap`'s strict RFC 8259 validation
  before parsing.
- **Logout is local-only:** delete the session and keep payment attempts; do not
  claim server-side token revocation.
- **Dependencies:** keep the version catalog audited and minimal. Explain any new
  dependency; avoid GMS-only libraries and heavyweight frameworks.
- **Formatting:** Kotlin, 4-space indent, explicit file names matching types,
  manual DI via constructors/`AppContainer`, suspend functions for IO, typed
  exceptions in `core/errors` mapped to UI messages. Prefer small surgical changes
  and comment only non-obvious protocol reasons.
- **UI:** no copy buttons for secrets; amounts/phones are fine. Keep `FLAG_SECURE`,
  backups off, and no release debug logging.

## Pull requests

- Keep changes focused; update code comments, README, and tests when behavior or
  protocol facts change.
- Add or update tests for pure logic and protocol fixtures (scrub all personal
  data from captures).
- Describe verification performed (`:core:test`, `:cli:test`,
  `:app:testDebugUnitTest`, `:app:assembleDebug`) and any manual device checks.
- By contributing you agree that your contribution is licensed under MIT.
