# Android icon review · 27 December 2026

This is a source review of the Android app. It covers the Pulse vector icon
system, local Android drawables and the floating controls. Screen density,
contrast on real launchers and RTL still need a phone pass.

## Decisions

- Replace every Material icon reference across `app/src/main/java` with the
  custom **D · Pulse** vector family (`PulseIcons`, 118 distinct 24 dp icons
  with `OnLight` variants for primary light pills).
- Remove the picture-in-picture icon from routine run details. Keep a small
  disclosure arrow and show the error symbol for failures.
- Move the Claude desktop and sync actions into status. Keep them near the
  composer only for a problem or work in progress.
- Preserve automatic RTL mirroring (`autoMirror = true`) for directional icons:
  `ArrowBack`, `ChevronRight`, `ChevronLeft`, `OpenInNew`, `CallSplit`,
  `PlaylistAdd`, `Play`, `SkipNext`, `VolumeUp`, `VolumeOff`, `Document`,
  `Login`, and `Logout`.
- Use solid EvenOdd Pulse status badges (`InfoSolid`, `CheckCircleSolid`,
  `WarningSolid`, `ErrorSolid`) for compact 16 dp panel status markers.
- Keep the dotted orb for the chat and the floating Stop control. Replace
  the widget orbs with labelled bars. Keep the launcher foreground,
  monochrome launcher, agent notification and working animation drawables.
- Keep semantic monochrome tints on stateful, error, muted and tonal-tile
  controls; use `Color.Unspecified` on neutral dark surfaces so Pulse's ink
  and mint orb dots stay crisp.
- Keep the mint dots on every Pulse icon. The user compared a clean set
  without them side by side on 27 December 2026 and prefers the dotted one.

## Pulse catalog

- **Core (16 + 2 OnLight):** `Menu`, `NewChat`, `NewChatOnLight`, `Add`,
  `Voice`, `Camera`, `Media`, `Files`, `Search`, `Pin`, `Share`, `Laptop`,
  `Phone`, `Settings`, `History`, `Mic`, `Send`, `SendOnLight`
- **Navigation, actions & editing (29):** `ArrowBack`, `ArrowUp`,
  `ChevronRight`, `ChevronLeft`, `ExpandMore`, `ExpandLess`, `Close`, `Check`,
  `Remove`, `MoreHoriz`, `OpenInNew`, `Edit`, `Rename`, `Copy`, `Delete`,
  `Refresh`, `Autorenew`, `Reset`, `Download`, `CloudDownload`, `Attach`,
  `CallSplit`, `SelectAll`, `SwapHoriz`, `Compress`, `PlaylistAdd`,
  `Checklist`, `Sparkle`, `Tune`
- **Media, status, visibility & security (22):** `Play`, `Pause`, `Stop`,
  `SkipNext`, `MicOff`, `VolumeUp`, `VolumeOff`, `Info`, `CheckCircle`,
  `Warning`, `Error`, `InfoSolid`, `CheckCircleSolid`, `WarningSolid`,
  `ErrorSolid`, `Visibility`, `VisibilityOff`, `Lock`, `LockOpen`, `Key`,
  `Shield`, `VerifiedShield`
- **Files, library, accounts & system (28):** `Document`, `TextFile`,
  `ImageFile`, `PdfFile`, `AudioFile`, `VideoFile`, `ArchiveFile`,
  `NewFolder`, `Forum`, `Layers`, `SearchOff`, `Schedule`, `Timer`,
  `TimerOff`, `Hourglass`, `Account`, `PersonAdd`, `Login`, `Logout`,
  `Terminal`, `Brain`, `Wrench`, `Subagents`, `Accessibility`, `Assistant`,
  `FloatingWindow`, `Link`, `Globe`
- **Connectivity, device & action tiles (23):** `Wifi`, `Bluetooth`,
  `Notifications`, `Bolt`, `Star`, `Heart`, `Alarm`, `FlashlightOn`,
  `FlashlightOff`, `Sun`, `Moon`, `Music`, `Message`, `Location`, `Home`,
  `Power`, `Lightbulb`, `Fan`, `Tv`, `Car`, `Rotate`, `Airplane`, `Battery`
- **Material references remaining in `app/src/main/java`:** 0 (enforced by
  `PulseIconsTest.noMaterialIconsRemainInAppSources`).
