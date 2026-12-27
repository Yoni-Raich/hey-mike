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

## Phone, after stage 2 (25 December 2026)

Old and new debug builds were installed in turn on the same warm phone, so
heat acts on both. Old = the code before stage 2
(1324, 1326). New = the end of stage 2 (1325, 1327). Each cell is p50 / p95 of
the longest frame per action, 20 actions (stream: 5).

| Part | Old, 1st | New, 1st | Old, 2nd | New, 2nd | Result |
| --- | --- | --- | --- | --- | --- |
| Open the 500 message chat | 128 / 166 | 71 / 108 | 134 / 159 | 77 / 97 | about 43% shorter |
| Fling | 19 / 30 | 19 / 27 | 19 / 35 | 19 / 30 | no change |
| Drawer | 36 / 53 | 33 / 61 | 33 / 53 | 38 / 54 | no change |
| Streamed reply | 56 / 63 | 53 / 80 | 58 / 63 | 59 / 63 | longest frame no change |

- Late frames in a streamed reply: 132 of 594 and 141 of 595 before, 64 of 592
  and 77 of 592 after: about half.
- The two "old" columns differ from the baseline table above, which was taken
  on a cooler phone with other work running. Compare only within one table.
- Memory (total PSS) before and after 50 chat switches: 326 and 371 MB at the
  baseline, 216 and 233 MB on 1328. One run each.
- Running task, 3 runs of 15 s each, percent of one core: main thread 78 to 16,
  render thread 32 to 13, whole app 115 to 34, frames a second 112 to 29. An
  idle chat draws nothing.
- Cold start, debug: 2,054 / 2,210 ms at the baseline, 1,655 / 1,708 on 1319,
  1,690 / 1,807 on 1321. That is 18 to 19%. **The goal of 25% was not reached.**
  What is left is one Compose pass of uncompiled debug code.
- Cold start, release build of the same source: median 545 ms, worst 561, 8
  samples (996 ms for the first start after the install). There is no release
  baseline to compare it with.
- Starting a turn: the longest main-thread step was 156 ms on 1329 and 38 ms on
  1330. One sampled trace each.
- Database on the main thread: a trace with a sample every 0.2 ms shows none in
  a fling of the 500 message chat and none in a streamed reply (1329, 1330). A
  shorter call can be missed.

Not measured: the library at the real size (1,200 chats).

## Phone, after stage 3 (25 December 2026)

Old = the end of stage 2, new = the end of the design stage. Both are debug
builds with version code 1338, installed in turn on the same phone: old, new,
old, new, new, old. Each cell is p50 / p95 of the longest frame per action, 20
actions (stream: 5), in milliseconds.

| Part | Old | New | Reading |
| --- | --- | --- | --- |
| Open the 500 message chat | 70/106, 83/104, 81/123 | 80/106, 96/140, 92/113 | new is about 10 ms slower in each pair |
| Fling | 18/27, 17/31, 18/36 | 19/38, 20/40, 21/38 | 1 to 3 ms, under two frames at 120 Hz |
| Drawer | 31/61, 36/46, 39/63 | 37/53, 43/62, 40/53 | mixed |
| Streamed reply | 54/79, 61/66, 57/64 | 57/71, 56/57, 59/64 | no change |

- Late frames, old against new: streamed reply 72, 82, 86 against 62, 72, 69 of
  about 594, fewer in each pair. Opening 94, 102, 99 against 89, 102, 96 of
  about 145. Fling 19, 18, 21 against 19, 32, 22 of about 2,370.
- Opening a long chat lost about 10 of the 57 ms that stage 2 won. It is still
  about a third shorter than at the baseline. The cause was not traced. The new
  code frame and list layout are the likely ones, because opening composes them
  all at once.

## Phone, final build (26 December 2026)

Before = `f8b596cc`, the code before stage 2, as version code 1354. Final =
1.0.0-rc.1 (1354). Same phone, same test data, USB power. The phone was hot: 44 to
45 °C for the debug builds, 37 to 41 °C for the release builds. An installed Mike
that is not part of this run kept a web page drawing the whole time. Compare only
within one table. Each cell is p50 / p95.

**Release builds**, what a person installs. Order: before, final, final, before.
20 actions each, 9 cold starts.

| Part | Before | Final | Reading |
| --- | --- | --- | --- |
| Warm start | 159/183, 148/166 ms | 62/75, 69/80 ms | about 58% shorter |
| Memory (total PSS) after 50 chat switches | 331, 257 MB | 160, 165 MB | about 45% less |
| Open the 500 message chat, longest frame | 55/67, 60/74 ms | 53/57, 52/64 ms | a little shorter |
| Cold start, median | 573, 621 ms | 530, 616 ms | no clear change |
| Fling, longest frame | 13/15, 14/15 ms | 13/17, 13/16 ms | no change |
| Drawer, longest frame | 25/37, 25/37 ms | 29/40, 28/39 ms | 3 to 4 ms longer, under one frame at 120 Hz |

- Late frames in a fling: 11 and 7 before, 6 and 12 after, of about 2,367.
- The first start of each cold series is left out. Android's own "keeps stopping"
  window, which the way of ending the app brings up, held the process.
- A streamed reply and the load of a running task need the scripted engine, which
  a release build does not hold. Both are in the debug part below.

**Debug builds.** Order: before, final, stage 3, final, stage 3, before.

| Part | Before | After stage 3 | Final |
| --- | --- | --- | --- |
| Cold start | 2,168/2,285, 2,137/2,268 ms | 1,814/2,002, 1,838/1,987 ms | 1,729/1,818, 1,764/1,912 ms |
| Open the 500 message chat | 148/173, 158/178 ms | 109/137, 109/138 ms | 121/140, 114/150 ms |
| Fling | 18/40, 19/38 ms | 21/46, 20/45 ms | 19/54, 22/53 ms |
| Late frames in a fling, of about 2,370 | 20, 24 | 47, 50 | 69, 60 |
| Drawer | 39/48, 38/54 ms | 37/68, 38/49 ms | 37/48, 41/62 ms |
| Streamed reply | 64/66, 64/72 ms | 59/66, 64/67 ms | 61/72, 62/66 ms |
| Late frames in a streamed reply, of about 595 | 136, 143 | 76, 79 | 75, 76 |
| Processor while a task runs, % of one core | 115, 115 | not repeated | 39, 47 |

- Processor: median of four samples of 8 s, order before, final, final, before, at
  41 °C. The first sample after an install is higher in every series (101 to 175%).
- The debug cold start is 19% shorter. The goal of 25% was not reached, and the
  release build shows no clear gain.
- A fling in the debug build has more late frames than before. The release build
  does not, so the frozen code was left as it is. The cause was not traced.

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

## Desktop, after stage 5 (26 December 2026)

Same command, same computer, packaged `Mike.exe` from `594d73c9`, no build running.

| Part | Samples | p50 | p95 | Worst |
| --- | --- | --- | --- | --- |
| Process start to window | 20 | 1,254 ms | 1,377 ms | 1,391 ms |

- No real change in the start to the window. Idle for 15 seconds: 0.1% of one
  core, 654 MB private memory, 371 MB working set (one run). App folder 197 MB.
- Start to a ready node, data folder on the second drive (D:): before, not ready
  within 14 s in three of three starts. After, 14 s for the first start on the
  folder, then 2.1, 1.5, 1.5 and 1.6 s. Windows held the first load of each newly
  unpacked SQLite library for 2 to 6 s (7 loads timed alone). Mike now unpacks it
  once. On C: the same load took about 0.15 s, so a data folder there gains only
  about 0.04 s.

## Desktop, final build (26 December 2026)

Same command, same computer, packaged `Mike.exe` 1.0.0-rc.1 (1354). No build was
running. The phone was being measured over USB at the same time.

| Part | Samples | p50 | p95 | Worst |
| --- | --- | --- | --- | --- |
| Process start to window | 20 | 1,264 ms | 1,312 ms | 1,350 ms |

- No real change from before (1,288 and 1,339 ms). Idle for 15 seconds: 0.5% of
  one core, 487 MB private memory, 367 MB working set (one run). App folder 197 MB.
- The lower private memory is one run and has no known cause, so it is not claimed
  as a gain.
