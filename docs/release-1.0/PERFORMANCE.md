# Mike 1.0: measurements

Raw files are in the ignored folder `artifacts/release-1.0/`. The phone is a
Nothing A059 with Android 17, on USB power. Every chat is synthetic.

## Phone, before (25 December 2026)

Debug build 0.19.0-dev.1301 as `dev.androidagent.app.v1`, APK SHA-256
`ed0c73eb…6e1a`, 300 chats, one of 500 messages. A debug build is slower than a
release build, so compare these numbers only with the same kind of build.

Command: `python tools/e2e_validation/perf_phone.py --serial <serial> --out <folder> <part>`

| Part | Samples | p50 | p95 | Worst |
| --- | --- | --- | --- | --- |
| Cold start to first frame (`cold`) | 20 | 2,054 ms | 2,210 ms | 2,368 ms |
| Warm start (`hot`) | 20 | 287 ms | 363 ms | 395 ms |
| Longest frame while opening the 500 message chat (`open`) | 20 | 154 ms | 194 ms | 198 ms |
| Longest frame in a fling (`scroll`) | 20 | 47 ms | 60 ms | 62 ms |
| Longest frame while the drawer opens (`drawer --at 75,211`) | 20 | 40 ms | 49 ms | 71 ms |
| Longest frame in a 6 second streamed reply (`stream`) | 5 | 63 ms | 64 ms | 64 ms |

- Late frames: open 112 of 122, scroll 656 of 2,324, drawer 36 of 542, stream
  155 of 597 (frames with a deadline).
- Memory (total PSS): 326 MB before and 371 MB after 50 chat switches, one run.
- APK: 354 MB (debug).

Not measured: `stream` has 5 samples, not 20. The library at the real size
(1,200 chats, one of 1,322 messages) and a release build have not been measured.

While a scripted child worked, the app used about 85% of a core on the main
thread and 22 to 28% on the render thread. At rest it used 0 to 4%.

## Desktop, before (25 December 2026)

Packaged `Mike.exe` from this branch on an empty root, no build running.
Command: `pwsh tools/e2e_validation/perf_desktop.ps1 -Exe <Mike.exe> -Root <folder under desktop-app\build\qa>`

| Part | Samples | p50 | p95 | Worst |
| --- | --- | --- | --- | --- |
| Process start to window | 20 | 1,288 ms | 1,339 ms | 1,403 ms |

- Idle for 15 seconds: 0.6% of one core, 658 MB private memory, 369 MB working
  set (two processes, one run).
- App folder: 198 MB.
- The time ends at the window, not at a loaded chat list. A library with many
  chats has not been measured.
