# Known limitations

These are real platform and network limits. The app detects them and falls back safely; it does not simulate dual-network traffic.

## Two networks at the same time

- Many devices, OEM ROMs and carriers do not allow a second internet connection while Wi-Fi is the default. `requestNetwork(TRANSPORT_CELLULAR)` may fail, return nothing, or keep a network that cannot carry traffic.
- Some carriers disable mobile data when Wi-Fi is connected, or charge "always-on" data even when idle.
- Dual-network throughput can be lower than Wi-Fi alone if the cellular link is very slow, has high latency, or the server limits connections per client.
- The app asks for a cellular network only when the user turns on dual mode and accepts the data-charge warning. If the network cannot be obtained, `CellularTransport.lastRequestError` explains why and the download continues on Wi-Fi.
- Actual use is shown from measured bytes. The dashboard's "بررسی همزمانی شبکه" sends one small request through each transport at the same moment and reports reachability and latency. That is evidence, not a guarantee: the OS may still throttle or drop one path later.

## No VPN, no system-wide aggregation

This version aggregates downloads that it starts itself. It does not combine traffic from other apps and does not install a VPN. Per-app or system-wide bonding needs root, VPNService, or carrier-level support (LTE/Wi-Fi aggregation, MP-TCP) and is out of scope.

## Server requirements

- The file server must support HTTP byte ranges (`206` + `Content-Range`) for segmented downloading. Without it the app downloads over a single connection and says so.
- Servers that return `200` for a range request are handled by restarting as a single stream; a complete `200` body is never appended to a partial file.
- Signed or expiring URLs can stop working mid-download; the download then fails with the server's HTTP error.
- Content-island or dynamically generated files with no `Content-Length` cannot be split.
- Some CDNs answer `Accept-Ranges: bytes` but ignore `Range`; the app verifies the actual response.

## Android background restrictions

- WorkManager's foreground service uses the `dataSync` type on Android 14+. Android 14 limits `dataSync` foreground services to about 6 hours per 24 hours and can stop long downloads. The persisted segment state means a later run resumes instead of restarting.
- Battery optimisation, "restrict background data" and OEM killers can stop work. The app resumes on the next run.
- Notifications need `POST_NOTIFICATIONS` on Android 13+. Downloads still run if permission is denied, but alerts and progress notifications may not appear.
- Android 8–9 saving needs `WRITE_EXTERNAL_STORAGE` at runtime. On Android 10+ MediaStore is used and the file appears only after it is complete (`IS_PENDING`).

## Storage

- The app needs free space equal to the file size for the temporary `.part` file. It checks free space before starting and fails with a clear message.
- Saving duplicates the data once (from the app's private part file into Downloads), so peak usage is about 2× the file size.
- Very large files (multi-GB) work because everything is streamed, but FAT32 storage limits single files to 4 GiB.

## Testing

- JVM tests use MockWebServer and fake transports; they validate engine logic but cannot prove that a real device routes two sockets through two different interfaces.
- Simultaneous Wi-Fi + cellular must be verified on a real device, with mobile data on and a SIM that allows data. The README explains the steps.
