# DualNet Downloader

An Android download manager that can download one file through **Wi-Fi and mobile data at the same time**.
Each connection is a real HTTP byte-range request, bound to a specific `android.net.Network`.
Completed pieces are written at their absolute file offset and then verified.

The UI is Persian, RTL, Material 3, with dark and light themes.

| | |
|---|---|
| Min Android | 8.0 (API 26) |
| Target / compile SDK | 34 |
| Language | Kotlin 2.0.21 |
| UI | Jetpack Compose + Material 3 |
| Networking | OkHttp 4.12 with network-bound `SocketFactory` and DNS |
| Storage | Room 2.6 + MediaStore |
| Background | WorkManager 2.9 (`dataSync` foreground service) |

## What it does

- Probes the server with `Range: bytes=0-0` and only enables multi-segment mode on a valid `206` + `Content-Range`.
- Splits the file into disjoint segments, downloads them over several connections, and writes each segment at its own offset in one `.part` file.
- Binds Wi-Fi requests to the Wi-Fi `Network` and cellular requests to a cellular `Network` requested with `ConnectivityManager.requestNetwork`. It does **not** call `bindProcessToNetwork`.
- Re-balances connections every ~400 ms from measured throughput per transport (8 MB/s + 2 MB/s ⇒ about 5 + 1 connections out of 6).
- Falls back safely to a single connection when the server ignores ranges, the length is unknown, or only one network is usable.
- Retries temporary failures, resumes from saved segments after a pause, process death or reboot, and detects changed files via `ETag` / `Last-Modified` / length (`If-Range` on every segment request).
- Pauses when all networks disappear and resumes automatically when a permitted network returns.
- Saves finished files to `Downloads/DualNet` through MediaStore (Android 10+) or the legacy Downloads directory (Android 8–9).

## Build

Requirements: JDK 17 and Android SDK 34.

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug
```

The debug APK is written to:

```
app/build/outputs/apk/debug/app-debug.apk
```

Install it:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Tests:

```bash
./gradlew :app:testDebugUnitTest
```

## How to test real simultaneous Wi-Fi + cellular downloading

1. Connect Wi-Fi. Keep mobile data **on** (a SIM with data is required).
2. Open **تنظیمات**, choose **وای‌فای + داده همراه**, and accept the mobile-data warning.
3. Add a direct file URL whose server supports range requests (for example a static file on a CDN or your own server; you can check with `curl -r 0-0 -I <url>` and look for `206` and `Content-Range`).
4. Start the download. Open **داشبورد**:
   - both transport cards must show non-zero speed;
   - the dual-network banner can be verified with **بررسی همزمانی شبکه**, which sends one small request through each network at the same moment and shows latency or the exact failure;
   - `wifiBytes` and `cellularBytes` in the download record come from actual downloaded bytes, not from capability flags.
5. Compare against the same URL downloaded with Wi-Fi only to see whether the device and carrier allow a throughput gain.

If Android refuses a second network, the app shows the reason and continues on one network. It never claims dual-network use when bytes only came from one interface.

## Project layout

```
app/src/main/java/com/dualnet/downloader/
├── engine/      multi-segment engine, probe, planner, per-transport downloader, scheduler, speed meter
├── net/         transport interfaces + Android Wi-Fi/cellular implementations
├── data/        Room database, repository, DataStore settings, live stats
├── service/     WorkManager worker, notifications, scheduler, concurrency gate
├── storage/     MediaStore saving, opening/deleting files
└── ui/          Compose theme, screens, components, view models
```

Details: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). Known limits: [docs/LIMITATIONS.md](docs/LIMITATIONS.md).

## Test coverage

`./gradlew :app:testDebugUnitTest` runs 47 JVM tests against MockWebServer:

- range probe: `206`, `200` (range ignored), `416` with and without a total size, `HEAD` fallback, malformed `Content-Range`;
- segment downloader: exact offset writes, wrong range, short body, `ETag` change, `416`, retryable `5xx`;
- engine: single transport, two transports at the same time with a connection-budget check, single-stream fallback, fallback after a server that lies about ranges, invalid partial rejection, retry, resume after interruption, remote-file change without mixing bytes, total network loss + resume, Wi-Fi-only fallback, cellular-only download;
- unit logic: planner coverage, resume validation, Persian-safe file names, allocator shares, speed meter decay.

## License

MIT. Vazirmatn font is included under the SIL Open Font License.
