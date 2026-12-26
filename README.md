# Badass

Ultra-light native Kotlin Android WebView wrapper for `https://venice.ai/chat/agent` (`com.akhm.badass`).

- Zero third-party SDKs and zero `implementation` dependencies.
- Single permission: `android.permission.INTERNET`.
- Strict main-frame URL lock to `https://venice.ai` and `https://*.venice.ai`.
- Tracker denylist applied to both `WebViewClient.shouldInterceptRequest` and `ServiceWorkerController`.
- Automatic cold-start data wipe, best-effort swipe-away wipe (`WipeService`), and one-tap **NUKE** button.

## Release Signing Secrets

GitHub Actions builds a release APK on every push and manual dispatch. To sign with your own release keystore, configure these four repository secrets:

- `KEYSTORE_BASE64`: Base64-encoded `.jks` or `.keystore` file.
- `KEYSTORE_PASSWORD`: Keystore password.
- `KEY_ALIAS`: Signing key alias.
- `KEY_PASSWORD`: Signing key password.

When these secrets are absent, the release build falls back to the Android debug key. **Note:** Debug-signed builds use a per-runner ephemeral debug keystore in CI, so you must uninstall the existing app before installing an updated debug-signed APK.

## Accepted Limits

- Off-domain sign-in flows (Google, Apple, external wallets) are blocked by the main-frame URL lock.
- No microphone or camera capture (all web permission requests are denied).
- No `FLAG_SECURE`, file downloads, or custom clipboard features.
- Every cold start wipes app storage and re-downloads the site.
