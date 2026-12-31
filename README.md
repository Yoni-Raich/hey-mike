# Hey Mike

**One open-source AI across your Android phone and computers, synced through your phone, with direct screen control on Android.**

Talk or type to Mike anywhere. On Android it reads the screen, taps, types,
scrolls and opens apps while you watch every step and can stop it at any
moment. Pair it with Mike Desktop on Windows (or remote computers over SSH) to
run work on your machines and follow or steer it live from your phone, using
your own Codex or Claude accounts.

<p>
  <a href="https://yoni-raich.github.io/hey-mike/"><img alt="Interactive demo and website" src="https://img.shields.io/badge/Website-interactive%20demo-0F766E?style=for-the-badge"></a>
  <a href="https://github.com/Yoni-Raich/hey-mike/releases/latest"><img alt="Download latest release" src="https://img.shields.io/badge/Download-Android%20%26%20Windows-3DDC84?style=for-the-badge&logo=android&logoColor=white"></a>
</p>

[![Latest release](https://img.shields.io/github/v/release/Yoni-Raich/hey-mike?label=release)](https://github.com/Yoni-Raich/hey-mike/releases/latest)
![Android 11+](https://img.shields.io/badge/Android-11%2B-3DDC84?logo=android&logoColor=white)
![Windows](https://img.shields.io/badge/Windows-Mike%20Desktop-0078D6?logo=windows&logoColor=white)
![Status](https://img.shields.io/badge/status-developer%20preview-orange)
[![License](https://img.shields.io/badge/license-AGPL--3.0-blue)](LICENSE)
[![Commercial license](https://img.shields.io/badge/commercial%20license-available-green)](LICENSE-COMMERCIAL.md)

<p align="center">
  <img src="docs/images/demo-youtube.gif" width="280" alt="Mike receives the task &quot;Open YouTube, search for Android 16 features and play the first video&quot;, opens YouTube, types the search and opens the first result, with its floating status pill and Stop button on screen">
  <br>
  <em>“Open YouTube, search for Android 16 features and play the first video.”<br>A real screen recording of the agent on a phone, at 2× speed.</em>
</p>

- [1. Download and install](#1-download-and-install)
- [2. Set up the app](#2-set-up-the-app)
- [3. Use it](#3-use-it)
- [Good to know](#good-to-know)
- [For developers](#for-developers)

---

## 1. Download and install

See the **[Hey Mike website](https://yoni-raich.github.io/hey-mike/)** for an
interactive demo, the 45-second film, and direct downloads, or get the files
from the **[latest release](https://github.com/Yoni-Raich/hey-mike/releases/latest)**.

### On Android

**You need:** an Android phone with Android 11 or newer (ARM64, which is almost
every phone today), and a ChatGPT account with Codex access or a Claude account.

1. On your phone, open the
   **[latest release](https://github.com/Yoni-Raich/hey-mike/releases/latest)**
   (or the [website](https://yoni-raich.github.io/hey-mike/#get)).
2. Download the `.apk` file (`hey-mike-X.Y.Z.apk`).
3. Open the downloaded file and tap **Install**. If Android asks, allow your
   browser or file manager to install unknown apps.

### On Windows (Mike Desktop)

Installs per user with no administrator privileges required.

1. Download `hey-mike-desktop-X.Y.Z.msi` and its `.sha256` checksum from the
   **[latest release](https://github.com/Yoni-Raich/hey-mike/releases/latest)**.
2. Verify the SHA-256 checksum, then run the installer. The MSI is not code
   signed yet, so Windows SmartScreen may warn you: choose **More info**, then
   **Run anyway**.
3. Pick **Codex** (Mike downloads and manages its own copy after consent) or
   **Claude** (uses your installed `claude` CLI), sign in, and pick a folder.
4. Optionally pair with your phone to sync projects and follow PC runs live.

> [!IMPORTANT]
> Check the release source, package, signer and published checksum before
> installing. Keep Play Protect enabled. If Android blocks installation,
> stop and review the warning. Accessibility can read and act on your screen.
> See [permissions and privacy](docs/PERMISSIONS_AND_PRIVACY.md).

## 2. Set up the app

1. **Open Hey Mike and sign in.** Confirm with your ChatGPT (Codex) or Claude
   account. No API key is needed.
2. **Turn on Accessibility.** With the app open, go to *Settings →
   Accessibility → Hey Mike* and turn it on. This lets the agent see and
   control the screen.
   - **Greyed out?** Android 13+ restricts this for apps installed outside
     Google Play. Go to *Settings → Apps → Hey Mike*, tap **⋮** (top right)
     → **Allow restricted settings**, then try again.
3. **Allow "Display over other apps"** so the floating status pill with the
   **Stop** button can stay on screen while the agent works (recommended).
4. **Optional:** the microphone for voice mode, notifications, and Wireless
   Debugging pairing for extra tools (shell, files, APK install).

The app's setup screen shows what is ready and what is missing.

## 3. Use it

**Give it a task.** Type what you want and tap send, or tap the voice button
when the field is empty to talk. For example:

- *"Open Settings and tell me which Android version I have."*
- *"Get Danny's address from WhatsApp and start navigation to it in Maps."*
- *"Find the latest video from my favourite channel on YouTube and play it."*

Start with something small to see how it works.

**Watch it work.** The agent looks at the screen, does one thing, looks again
and continues. A floating pill at the top of the screen shows what it is doing
right now ("Reading the screen", "Tapping"). In the chat, its steps fold into
one row, such as "5 actions on your phone", that you can open.

**Stay in control:**

- **Stop:** tap **Stop** on the floating pill or in the app. The agent stops
  right away.
- **Steer:** send a message while it works, or tap the pill and type, to
  correct it mid-task ("not that one, the second contact").
- **Approve:** for some actions, like sending a message with prefilled text,
  the agent waits for you to approve in the app.

**More features:**

- **Phone and computers together:** pair with Mike Desktop on Windows (or
  connect computers over SSH) to watch and steer PC runs live from your phone,
  share pinned projects and chats, and keep your devices synced through one app.
- **Voice messages and live calls:** hold the voice button to record (slide up
  to lock), or tap for a live voice call in any chat, including Claude and
  Antigravity. Live calls use ChatGPT's voice or Gemini Live with your own
  Google API key.
- **Go back in a chat:** edit a message and run again from that point, or
  continue from any message in a new chat.
- **Skills and commands:** type `/` or tap the **Skills** chip to pick a skill
  or a command: *New chat*, *Compact*, *Plan mode*, *Model*, *Rename*, *Status*.
  In Plan mode the agent proposes a plan before it acts.
- **Model and reasoning:** tap the chip under the text field.
- **Hebrew and Arabic** lines show right to left.
- **Updates:** the app can check for a newer release and download it. Android
  still asks you to confirm the install, and Play Protect may block it again
  (see above).

## Good to know

> [!WARNING]
> **This is a Developer Preview.** Expect rough edges. The APK is signed with a
> test key, the Windows MSI is unsigned, and not every feature has been tested
> on every phone.

- **Check where a task runs.** Your provider can receive messages, screen text,
  tool results and screenshots. Remote runs also involve the selected computer.
  A paired desktop can receive chat text and titles in the background.
  Review [permissions and privacy](docs/PERMISSIONS_AND_PRIVACY.md).
- **Keep secrets off the screen** while the agent works, and don't let it
  handle passwords or payments.
- **Screens can lie.** A web page or message can contain text that tries to
  steer the agent. Watch what it does and use Stop if something looks wrong.
- **Stop can't undo.** It prevents further actions, but a message that was
  already sent stays sent.
- **One screen task at a time:** chats can run in parallel, and only one task
  holds the phone screen at a time.
- **Emulators don't work yet.** Use a real ARM64 phone.
- **From 2027, Google plans to require verified developers** for apps installed
  outside Google Play, starting with some countries on September 30, 2026.
  Installing apps from unverified developers will then need Android's one-time
  [advanced flow](https://android-developers.googleblog.com/2026/03/android-developer-verification.html).

More: [Permissions and privacy](docs/PERMISSIONS_AND_PRIVACY.md) ·
[Device limits](docs/TESTING.md#local-setup-and-installation) · [Changelog](CHANGELOG.md)

Found a bug? [Open an issue](https://github.com/Yoni-Raich/hey-mike/issues).
Please don't include passwords, pairing codes, tokens or screenshots with
private information. To report a security problem, see [SECURITY.md](SECURITY.md).

---

## For developers

### How it works

Start with the [development plan](docs/PLAN.md) and [module map](docs/MODULES.md).
Check your branch for Desktop and sync support before testing.

```mermaid
flowchart LR
    App[Android app] --> Core[Run coordinator]
    Core --> Engines[Codex and Claude adapters]
    Core --> SSH[Remote computer over SSH]
    Core --> Gateway[Phone device tools]
    Gateway --> A11y[Accessibility]
    Gateway --> ADB[Optional ADB]
    App <-->|Paired history sync| Windows[Windows app]
    Windows --> Node[Local node]
    Node --> Engines
```

Chats can run in parallel. Only one run holds the screen lease at a time.
Stop blocks new tool calls before interrupting the run. Completed actions
remain in effect. The [architecture notes](docs/ARCHITECTURE.md) cover
engine switching, storage and recovery.

### Connect your app to Mike

The [Mike Connect SDK](connect-sdk/README.md) lets Android apps expose named
functions through a local authenticated service. Its public libraries use
Apache-2.0 and do not depend on Mike's app modules.

The [developer kit](connect-sdk/developer-kit/README.md) includes a standalone
example and two portable coding-agent skills: inspect your app and choose useful
capabilities, then implement the selected provider. It is currently a local
developer preview. See [SDK publishing](docs/MIKE_CONNECT_PUBLISHING.md) for
package contents, release versions and the remaining production gates.

### Build from source

Use the development branch for a new checkout. Check the requested base
before working on an existing branch.

```bash
git clone --branch dev https://github.com/Yoni-Raich/hey-mike.git
cd hey-mike
./gradlew :app:assembleDevDebug --no-daemon
```

On Windows, run `.\gradlew.bat :app:assembleDevDebug --no-daemon`.
The first build downloads and verifies the pinned runtime files.

See [setup and tests](docs/TESTING.md), [architecture](docs/ARCHITECTURE.md),
[Release process](docs/RELEASES.md) and [PROGRESS.md](PROGRESS.md).

### Contributing

Pull requests and device reports are welcome. Read
[CONTRIBUTING.md](CONTRIBUTING.md) and the
[Code of Conduct](CODE_OF_CONDUCT.md) first.

### License

Hey Mike is dual-licensed.

- **[GNU AGPL v3.0](LICENSE)** — free for personal use, study, research, and any
  project willing to release its own complete source under the same license. If
  you distribute a modified build, or offer it over a network, you must publish
  your corresponding source (AGPL section 13).
- **[Commercial license](LICENSE-COMMERCIAL.md)** — required to ship Hey Mike or
  a derivative inside a closed-source or proprietary product, or to obtain
  support, a warranty, or an indemnity. Contact yoniraich@gmail.com.

Contributions are accepted under the [CLA](CLA.md).

The public `connect-protocol`, `connect-sdk` and `connect-sdk-testing` modules,
including the SDK developer kit and its standalone example, are separately
licensed under [Apache-2.0](connect-sdk/LICENSE). Mike's app and host modules
retain the repository's licensing above.

Bundled and downloaded third-party components keep their own licenses and are
not covered by either option; see [NOTICE](NOTICE) and the
[Codex app-server license](third_party/licenses/openai-codex-app-server-0.159.2-Apache-2.0.txt).

Hey Mike is an independent project and is not affiliated with or endorsed
by OpenAI or Google.

## Developer reference

| Need | Open |
| --- | --- |
| Decide what to build | [Plan](docs/PLAN.md) |
| Find the owner and understand the flow | [Modules](docs/MODULES.md) and [architecture](docs/ARCHITECTURE.md) |
| Follow the repository rules | [Agent instructions](AGENTS.md) |
| Validate a change or ship it | [Testing](docs/TESTING.md) and [releases](docs/RELEASES.md) |

[Progress](PROGRESS.md) records results for specific commits.
See [privacy](docs/PERMISSIONS_AND_PRIVACY.md) and [SDK testing](docs/MIKE_CONNECT_TESTING.md)
for the separate permission and integration checks.
