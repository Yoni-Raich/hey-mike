# Permissions and privacy

Mike can act on a phone and send task context to a model or a computer.
Review the engine, computer and permissions before sharing sensitive data.
The table groups common permissions. Check the merged manifest for your build.
Android grants and Mike's action approvals are separate.

## Optional Jev requests

In Settings > Connections > Jev, save your own TypeSafe API key and switch Jev on.
Saving or replacing a key leaves Jev off. Test key sends one sample equation
after confirmation, even when off. TypeSafe may charge for each request.

While on, Mike can send task data and questions to TypeSafe without asking
again for each question. Screen and browser loops ask before starting and
send text from the screen or page. Turning Jev off stops further steps.
It cannot recall a request already sent.

Remove key clears the saved copy on this phone. It does not revoke the key
at TypeSafe. Older plain text `typesafe.key` files are ignored and remain
where you put them. Remove old copies separately and rotate exposed keys.

## Declared permissions

| Permission | Why it is declared | User impact |
|---|---|---|
| `INTERNET` | Codex sign-in, app-server traffic, and update checks | Network traffic can leave the phone. |
| `ACCESS_NETWORK_STATE` | Report network state and diagnose connectivity | Reads connection state. |
| Contacts and calendar read/write | Search and create entries | Can expose names, numbers and events or change records. |
| SMS, phone and call log | Read messages or recent calls, send a text or make a call | Can expose private exchanges and cause charges. |
| Media and legacy storage read access | Find and open photos, audio or videos | Scope depends on Android version and selection. |
| Location, including background access | Location requests and place rules | A saved rule may observe location outside the app. |
| Bluetooth and nearby device access | Check connections | Can expose device names and connection state. |
| Usage access, notification policy and system settings | Usage queries and device controls | Special access can expose app usage or change device behavior. |
| `ACCESS_WIFI_STATE` | Wireless Debugging discovery support | Reads Wi-Fi state. |
| `CHANGE_WIFI_MULTICAST_STATE` | Support Android NSD discovery for Wireless ADB | Controls multicast-lock state for discovery. |
| `SYSTEM_ALERT_WINDOW` | Floating control card during device control | Lets the card appear above other apps. |
| `POST_NOTIFICATIONS` | Foreground-service and app notifications | Allows visible notifications when granted. |
| `FOREGROUND_SERVICE` and special-use/microphone types | Keep a user-started agent or voice run alive | Shows a foreground-service notification and uses system service rules. |
| `WAKE_LOCK` | Keep the screen awake during an active typed or voice run | May keep the display on longer and use more battery. |
| `RECORD_AUDIO` | Optional realtime voice input and voice messages | Microphone audio is captured only for an active voice session or while you record a voice message. |
| `MODIFY_AUDIO_SETTINGS` | Select the voice audio route | Changes audio routing during a voice session. |
| `REQUEST_INSTALL_PACKAGES` | User-started installation of a downloaded update APK | Opens the Android package installer; it does not silently install. |
| `QUERY_ALL_PACKAGES` | Resolve installed apps for approved intent actions | Lets the app see more installed-package metadata. |
| `SCHEDULE_EXACT_ALARM` | Fire a standing rule at the minute it names | One alarm is held, for whichever rule is next due. Without it a rule may run up to an hour late. |
| `RECEIVE_BOOT_COMPLETED` | Re-arm that alarm after a restart | The app is started briefly at boot to reschedule; it does not begin a run. |

The Accessibility service is a separate user-enabled Android capability. It is
used for screen observation, taps, typing, scrolling, and screenshots when
available. The input method is another user-selected Android service used for
Unicode input and is restored after the operation.

**Notification access** is enabled in Android settings. Standing rules can
match notifications. Communications tools can also list active notifications,
reply, use an available button, open a notification or dismiss it. A notification
may expose private text even when no rule matches it. Review notification access
separately from permission to post notifications.

## What can leave the phone

While a task is active, the agent may send the model:

- the user's chat text and session context;
- semantic screen nodes, visible text, and tool results;
- screenshots when the observation path needs vision;
- finalized voice transcripts when realtime voice is used;
- a voice message you send. If the chat's model can listen, it gets the
  recording; in a chat on a computer the recording goes to that computer first.
  Otherwise OpenAI gets the recording to write it down, through your ChatGPT
  sign-in, and the chat's own model gets the text.

A standing rule sends on **only the fields its own actions write into**. A rule
that matches on the body of a message but whose prompt uses only the sender's
name never transmits that body; the reply when the rule is saved lists exactly
which fields it will send. Matching itself happens on the phone.

The selected provider can receive task data. Remote runs can also send
instructions, files and tool results to the selected computer. A paired
desktop can receive completed text messages and titles across the chat library.
Background sync can continue after you leave the app. Stop sync to remove
the pairing. Copies already transferred may remain on the other device.

The app's local CONNECT proxy resolves and tunnels allowlisted OpenAI HTTPS
destinations. It does not terminate TLS or record request bodies. Diagnostics
keep only short redacted error tails. No API key is shipped in the APK.

### Projects and pinned chats

In **Computers**, you can share project names and chat pins with each
paired desktop. This is off by default. The phone sends chat IDs, names
of project folders, group IDs and pin status. No folder path or file
access is included. Turning this off clears the view on the next sync.
If you stop sync while offline, the last view may remain until the desktop
forgets the phone. Local desktop folders and pins are unchanged.

### Temporary Codex access

With live control on, choose **Use phone account** in desktop Settings
and approve **Allow once** on the unlocked phone within one minute.
Only approve a computer you trust. It receives the current access token,
account ID and plan over the encrypted link and can use your quota.
Mike keeps this access in memory and sends no refresh token.

Keep Mike open on the phone. Use **Stop sharing Codex** there or sign out
on the desktop to end access. Mike checks for changes every few seconds
and limits sharing to 15 minutes. This limit does not revoke the provider's
token. A copy could still work until the provider expires it.

## What is stored locally

Sessions, messages, generated images, screenshots, configuration, runtime files,
and artifacts are kept in app-private storage. The manifest disables Android
backup for the app. Raw microphone audio of a call and realtime SDP are not
saved or logged; finalized transcripts can be stored in the session. The
recording of a voice message is kept in its chat's files so that you can play
it, until you delete the chat, or the message before it was sent.

When you hold the power button with Mike as the digital assistant, Android
gives Mike the text of the app on screen, if "Use text from screen" is on in
the assistant settings. Mike sends that text to the voice model as context for
that one conversation, without password fields and cut to 4,000 characters. It
is not saved in the chat. To stop it, turn that setting off.

The app-managed on-device skills are copied into app-private storage at
startup. A session workspace is organization, not an OS-level security
sandbox. Treat files and model output as sensitive if the phone is shared.

## Device-control safety

Screen text is untrusted input to the agent. The app routes device actions
through a gateway, shows visible control state for mutating runs, and supports
local Stop. Stop revokes new tool calls before interrupting active work. It
cannot undo a side effect that already completed.

Do not enable Accessibility or overlay access for a phone or user profile where
you cannot accept those risks. Do not use the app with secrets visible on
screen unless you understand that a running task may transmit observations.
