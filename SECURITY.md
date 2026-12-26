# Security Policy

debank is an unofficial client for a personal bank account. Treat it as
experimental software that handles sensitive financial session data.

## Reporting a vulnerability

Please report security issues **privately** using GitHub's private vulnerability
reporting (Security → Report a vulnerability) instead of opening a public issue.
Do not include real secrets, session files, tokens, cookies, SMS/TOTP/PIN or
confirmation codes, phone numbers, or card/account data in reports. Use synthetic
placeholders or a minimal description.

Good-faith research against your own account and data is welcome. Do not test
against other people's accounts, do not spam the bank API (stay well under
1 request/second), and do not attempt to bypass TLS verification.

## What is in scope

- Leakage of session data, tokens, codes, or logs
- Payment safety bugs (double-charge risk, unsafe retries, wrong payee)
- TLS/certificate validation mistakes or trust-all behavior
- Backup/data-extraction, screenshot/recents, or app-lock bypasses
- Path traversal or unsafe file handling in receipt/PDF caching
- Dependency or build issues that expose secrets

## Important notes

- **Logout is local-only:** it deletes the local session and keeps payment
  attempts. Server-side token revocation is not verified — do not assume tokens
  are revoked remotely.
- The app speaks to an undocumented private API that can change at any time.
  Protocol drift and account-side restrictions are risks of using an unofficial
  client, not vulnerabilities to be reported to the bank.
- The APK and session files are intended for personal side-loading. Never commit
  `keystore.properties`, `*.keystore`/`*.jks`, `~/.config/debank/session.json`,
  `*.attempts.json`, captures, or logs containing user data.
- This project is not affiliated with or endorsed by T-Bank (АО «Т-Банк»). Please
  do not contact T-Bank support about this app.
