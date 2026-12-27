# Android icon review · 27 December 2026

This is a source review of the Android app. It covers the Material
references below, local Android drawables and the floating controls.
Screen density, contrast on real launchers and RTL still need a phone pass.

## Decisions

- Remove the picture-in-picture icon from routine run details. Keep a small
  disclosure arrow and show the error symbol for failures.
- Move the Claude desktop and sync actions into status. Keep them near the
  composer only for a problem or work in progress.
- Keep outlines for navigation, file types, settings and secondary actions.
  Use automatic mirroring for back, login, logout and document icons.
- Keep solid symbols on the primary send, voice, playback and stop buttons
  and on panel status markers. Keep rounded device symbols in panel tiles.
- Keep the dotted orb for the chat and the floating Stop control. Replace
  the widget orbs with labelled bars. Keep the launcher foreground,
  monochrome launcher, agent notification and working animation drawables.
- Keep the current icons and text labels in the plus menu for now. The
  owner withdrew approval of both outline sets. The next designs should
  use Mike's own visual language and need a separate review.

## Material references by family

Counts are source references. The same symbol may serve different actions.
Each list uses the keep rule for its family after the changes above.

### AutoMirrored.Filled (1)

- KeyboardArrowLeft ×1

### AutoMirrored.Outlined (8)

- ArrowBack ×7, CallSplit ×2, InsertDriveFile ×1, KeyboardArrowRight ×1, Login ×1
- Logout ×1, OpenInNew ×2, PlaylistAdd ×1

### AutoMirrored.Rounded (2)

- VolumeOff ×1, VolumeUp ×1

### Default (3)

- ArrowUpward ×1, GraphicEq ×1, Stop ×1

### Filled (9)

- ArrowUpward ×1, CheckCircle ×1, Error ×1, Info ×1, KeyboardArrowUp ×1
- Mic ×2, Pause ×2, PlayArrow ×3, Warning ×1

### Outlined (86)

- AccessibilityNew ×1, AccountCircle ×1, AccountTree ×1, Add ×7, ArrowUpward ×1
- Assistant ×2, AttachFile ×2, AudioFile ×1, AutoAwesome ×3, Autorenew ×2
- Bolt ×1, Build ×1, Check ×10, CheckCircle ×4, Checklist ×1
- ChevronRight ×7, Close ×15, CloudDownload ×1, Compress ×1, Computer ×11
- ContentCopy ×7, CreateNewFolder ×1, Delete ×1, DeleteOutline ×4, Description ×2
- DesktopWindows ×1, Download ×4, DriveFileRenameOutline ×1, Edit ×6, EditNote ×2
- ErrorOutline ×11, ExpandLess ×5, ExpandMore ×14, Folder ×9, FolderZip ×1
- Forum ×2, GraphicEq ×1, HourglassTop ×2, Image ×2, Info ×3
- Key ×5, KeyboardArrowDown ×1, KeyboardArrowUp ×2, Language ×1, Layers ×1
- Link ×1, Lock ×4, LockOpen ×3, Menu ×1, Mic ×1
- MicNone ×2, MicOff ×1, MoreHoriz ×2, NotificationsNone ×3, PersonAdd ×1
- PhoneAndroid ×11, PhotoCamera ×1, PictureAsPdf ×1, PictureInPictureAlt ×3, PlayArrow ×3
- Psychology ×2, PushPin ×7, Refresh ×8, Remove ×1, RestartAlt ×1
- Schedule ×7, Search ×3, SearchOff ×3, SelectAll ×1, Settings ×5
- Share ×3, Shield ×4, Star ×1, Stop ×2, SwapHoriz ×1
- Terminal ×2, Timer ×4, TimerOff ×1, Tune ×2, UploadFile ×1
- VerifiedUser ×1, VideoFile ×1, Visibility ×4, VisibilityOff ×2, WarningAmber ×1
- Wifi ×6

### Rounded (33)

- Air ×1, AirplanemodeActive ×1, Alarm ×1, AutoAwesome ×1, BatteryFull ×1
- Bluetooth ×1, Bolt ×1, Check ×1, DarkMode ×1, DirectionsCar ×1
- ErrorOutline ×1, Favorite ×1, FlashlightOff ×1, FlashlightOn ×1, Home ×1
- LightMode ×1, Lightbulb ×1, LocationOn ×1, Lock ×1, MusicNote ×1
- Notifications ×1, Pause ×1, Phone ×1, PhotoCamera ×1, PlayArrow ×1
- PowerSettingsNew ×1, ScreenRotation ×1, SkipNext ×1, Sms ×1, Star ×1
- Timer ×1, Tv ×1, Wifi ×1
