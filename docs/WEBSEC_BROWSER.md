# WebSec Browser

WebSec Browser is an Android System WebView-based browser module inside KaliDroid Ops.

## Current scope

- Opens HTTP and HTTPS pages in the Android System WebView runtime.
- Supports normal browser navigation, JavaScript and DOM storage for compatibility.
- Disables file/content access, third-party cookies, mixed content and popup windows.
- Rejects non-HTTP(S) navigation.
- Cancels TLS certificate errors. Install/trust the correct CA certificate in Android system settings for a private test CA; never bypass certificate validation.
- Optional passive audit target: records request method + URL path and main-frame HTTP/network/TLS errors for the selected host.
- Keeps at most 100 in-memory events. Events are not persisted or uploaded.

## Privacy boundary

The observer does **not** collect request bodies, form values, passwords, Cookie, Set-Cookie, Authorization headers, response bodies, or full query strings. It does not replay requests, inject SQLi/XSS payloads, brute-force credentials, or attempt authentication bypass.

Passive browser observations cannot prove that SQL injection is present or absent. A defensible SQLi assessment requires source review, server-side logs, or a deliberately isolated test environment with a controlled test account and database snapshot.

## Use

1. Build and install the debug APK.
2. On the first-run Kali setup screen, choose **仅进入 WebSec 浏览器**; a Kali/proot download is not required.
3. Open the **浏览器** tab (or use the browser-only entry).
3. Enter the authorized test URL, e.g. `https://192.168.2.250/login.php`.
4. If a private CA is used, install its CA certificate in Android Settings first. The browser intentionally blocks certificate errors.
5. After the page loads, select **设为审计目标**.
6. Use the page normally. Open **查看事件** to inspect passive metadata and main-document errors.
7. Use **分享报告** to export a sanitized text report for review; it excludes credentials, cookies, request bodies and query strings.

## Known limitations

- Uses the Android System WebView provider; Chromium/WebView version depends on the device's installed provider.
- No independent Chromium binary is bundled.
- The module does not expose request bodies or response bodies.
- A browser HTTP error or a generic login failure is not evidence of SQL injection.
- The audit event list is session-local and is cleared when the screen is disposed or the user clears it.

## Build

```bash
./gradlew :app:assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`
