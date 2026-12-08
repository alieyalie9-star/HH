# Architecture

## Goals

1. Download a single file through two physical networks at the same time.
2. Never corrupt a file: every byte is written at its absolute offset, and every response is validated.
3. Never pretend a network was used: speeds and byte counts come from measured traffic.
4. Survive pause, process death, reboots and network changes.

## Layers

```
UI (Compose)  →  ViewModel  →  Repository  →  WorkManager Worker  →  DownloadEngine
                                    ↓                                    ↓
                                 Room DB                        TransportManager
                                    ↓                          WifiTransport / CellularTransport
                               MediaStore                       OkHttpClient per Network
```

`engine/` and `net/NetworkTransport.kt` contain **no Android types**. That is what makes the engine testable on the JVM with fake transports.

## Network binding

`WifiTransport` finds the current Wi-Fi `Network` from `ConnectivityManager` and builds:

```kotlin
OkHttpClient.Builder()
    .socketFactory(network.socketFactory)          // TCP sockets bound to this network
    .dns(object : Dns {                            // DNS resolved on this network
        override fun lookup(hostname: String) = network.getAllByName(hostname).toList()
    })
    .proxy(Proxy.NO_PROXY)
    .build()
```

`CellularTransport` first looks for an existing cellular network. If none is up (typical while Wi-Fi is the default network), it calls `ConnectivityManager.requestNetwork` for a cellular network with `NET_CAPABILITY_INTERNET`, holds the request for the whole download, and releases it afterwards.

`bindProcessToNetwork` is deliberately not used: it would change routing for the whole process rather than per connection.

Client instances are rebuilt when the underlying `Network` changes.

## Download flow

1. **Probe.** `RangeProber` sends `GET` with `Range: bytes=0-0`, `Accept-Encoding: identity`. Only `206` with a valid `Content-Range` enables segmented mode. `200` means "no ranges"; `416` is handled with `Content-Range: bytes */total`; `405/501` falls back to `HEAD` (and the engine still verifies the first real range request).
2. **Plan.** `SegmentPlanner` creates disjoint segments covering `[0, size)` exactly. Count grows with file size up to `maxSegments` (default 32, minimum chunk 1 MiB).
3. **Work.** Each transport runs worker loops. All workers pull from one shared queue (`SegmentState`). A segment is handed out once, progress is kept in an `AtomicLongArray`, and a released segment goes back to the front of the queue.
4. **Adapt.** Every ~400 ms the engine measures throughput per transport (`SpeedMeter`), computes a connection split (`AdaptiveAllocator`), and starts or retires workers. Retiring happens at segment boundaries, so nothing is lost.
5. **Write.** `SegmentDownloader` validates the status, `Content-Range`, `Content-Length`, `ETag` / `Last-Modified`, then streams into `FileChannel.write(buffer, position)` at the segment offset. Concurrent segments never touch the same bytes.
6. **Verify.** At the end the engine checks that every segment is complete, that the sum equals the probed length, and that the file length matches. Then it syncs the file descriptor.

## Safety rules

| Server behaviour | Engine reaction |
|---|---|
| `206` but wrong `Content-Range` | fail with `INVALID_PARTIAL` (never write) |
| `200` for a range request without `If-Range` | stop multi-segment, restart as one stream (`RANGE_UNSUPPORTED`) |
| `200` for a range request with `If-Range` | `REMOTE_CHANGED`, delete partial data, restart once with fresh metadata |
| `ETag` changes between probe and a segment | `REMOTE_CHANGED`, safe restart |
| `416` | `REMOTE_CHANGED` |
| Body shorter than declared range | `INVALID_PARTIAL` |
| `5xx` / `429` / network error | retry the segment, then re-queue it for the other transport |
| All networks lost | return `NetworkLost`, keep persisted segments, WorkManager retries with backoff |

## Resume and persistence

Each segment's downloaded byte count is written to Room about once per second. On resume the engine validates `SegmentPlanner.coversExactly(...)` for the saved segments, compares `expectedEtag` / `expectedLastModified` / `expectedLength`, and continues each segment with `Range: start+downloaded-end`. A mismatch discards the partial file and restarts once.

WorkManager keeps the job alive across process death. `AppContainer.initialize()` re-enqueues interrupted and queued downloads on startup.

## Background execution

`DownloadWorker` is a `CoroutineWorker`. It calls `setForeground` with a progress notification (pause/cancel actions), so the transfer continues with the screen off, subject to OS limits. On Android 14+, WorkManager's foreground service uses `dataSync` type; the manifest declares `FOREGROUND_SERVICE_DATA_SYNC`.

`DownloadConcurrencyGate` enforces the "max simultaneous downloads" setting; extra workers wait with a "queued" notification instead of consuming bandwidth.

## UI

Compose, Material 3, forced RTL via `LocalLayoutDirection`, Persian text, Vazirmatn font, dark/light palettes. The dashboard shows total speed, per-transport speed, downloaded/remaining bytes, ETA, progress, and a real simultaneity check that issues one request over each transport at the same time.

## Tests

The JVM test suite uses MockWebServer as real HTTP server and fake `NetworkTransport` implementations. No physical two-NIC device is needed to test scheduling, validation, resume or assembly. Real Network binding is Android-specific and must be validated on a device (see the README).
