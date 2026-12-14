# :voice

Own realtime media, speech/transcript facts, audio focus, output routing and one call controller. Depend on `:contracts` only. The app binds the Codex realtime transport, session port, foreground service and Android Assistant entry points. The text turn and voice tool work use the same session reducer and gateway as other work. The voice controller owns audio state. Current code already has a realtime port, but voice startup temporarily changes the chat's saved text engine. Keep the selected text route stable through startup, call, failure and process death. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:518-584`, `docs/rebuild/04-problems.md:22-28`.)

## Public API

```kotlin
enum class CallPhase { IDLE, STARTING, LISTENING, SPEAKING, STOPPING, ERROR }
data class VoiceSnapshot(
    val callId: CallId?,
    val chatId: ChatId?,
    val phase: CallPhase,
    val route: AudioRoute?,
    val muted: Boolean,
    val childUpdatesPaused: Boolean,
    val failure: AppFailure?,
)

interface VoiceFeature {
    val state: StateFlow<VoiceSnapshot>
    val events: Flow<VoiceFact>
    suspend fun start(request: VoiceRequest): Outcome<CallId>
    suspend fun control(callId: CallId, intent: VoiceIntent): Outcome<Unit>
    suspend fun stop(callId: CallId): Outcome<Unit>
}
```

`VoiceRequest` includes selected chat, entry point, realtime route/account, optional approved one-request screen context and output restrictions. `VoiceIntent` covers mute, speaker or Bluetooth route, pause child updates, barge-in and typed text or prompt reply. `VoiceFact` carries provider/media ready, route change, transcript delta/final, tool request and failure facts tagged by call and generation. Register the short-lived voice turn through the headless session port before allowing provider tool calls. Answer a pending prompt through its existing `WaitId`. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:552-584`, `core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt:277-314,451-479`, `voice/src/main/kotlin/dev/androidagent/voice/AndroidRealtimeVoiceController.kt:126-179,295-385,435-477`.)

## States and effects

| State and input | Result |
| --- | --- |
| Idle, eligible start from chat, panel, tile, shortcut or approved rule | Check consent, account/route, microphone permission and Android foreground start eligibility. Register call identity. Prepare Codex WebRTC. Use the P05/P13 route and sign-in checks even when the text engine is Claude or Antigravity. A WebSocket fallback needs an owner decision under the dropped/deferred list in 05. |
| Starting, provider ready plus media ready plus optional context delivered | Request and hold audio focus. Open microphone only when all gates allow it. If the user starts typing in the Assistant during setup, cancel context startup and keep the microphone closed. |
| Active, voice transcript or realtime tool request | Emit partial/final transcript. Send tool request through the current `RunKey` and gateway, including delegated work and steering. A call can remain open between tasks. An active task still follows the one-turn-per-chat rule. |
| Listening ⇄ Speaking | Project actual media and provider facts. Barge-in stops playback of the interrupted generation. Mute input without stopping incoming audio. Pause child updates independently of microphone and child run state. |
| Restricted output route disappears | Stop or block restricted speech before speaker fallback. For an ordinary call show the new audio route or a route error. |
| Stop, task removal, permission revoked, disconnection or failed startup | Session fences voice tool work. Silence capture and playback and release focus immediately, then close transport with a bound. Ignore late callbacks from old calls. Show local cleanup and any uncertain remote work separately. |

Current voice behavior is in `voice/src/main/kotlin/dev/androidagent/voice/AndroidRealtimeVoiceController.kt:126-292,308-385,435-486,607-669`, `voice/src/main/kotlin/dev/androidagent/voice/WebRtcRealtimeAudioSession.kt:186-235`, `voice/src/test/kotlin/dev/androidagent/voice/VoiceInputGateTest.kt:12-39` and `docs/ARCHITECTURE.md:1663-1733,2351-2365,2978-3035`.

Show and speak only the live wait. Pause child updates and Stop through the same run owner. Send the current quoted memory profile to the model before the microphone opens, and none when memory is off or empty. (`app/src/main/java/dev/androidagent/app/VoiceConversation.kt:161-175,239-259`, [P22](../05-product-spec.md#p22-personal-memory-across-chats).)

## Threading, errors and persistence

- Use a call scope and ordered reducer for lifecycle, with per-generation child jobs for media and transport. Keep network I/O and PCM work off Main, bounded queues for frames and fast local Stop on the audio path. Keep OS callbacks and Assistant UI in Android bindings. Report mic denied, ineligible background start, unsupported route, account/sign-in missing, output-route loss, negotiation timeout and disconnect distinctly. (`voice/src/main/kotlin/dev/androidagent/voice/AndroidRealtimeVoiceController.kt:126-179,268-293,488-574,607-669`, `app/src/main/java/dev/androidagent/app/AgentService.kt:44-112`.)
- Persist finalized, deduplicated transcripts through the session store where allowed. Never restore a live call or temporary voice route after death. Keep raw audio, partials, SDP/negotiation and voice screen context transient. A permitted screenshot sent by the typed Assistant uses app-owned chat attachment storage. Label any screen text as quoted untrusted data, filter passwords and sensitive text, and bound it to the active request. (`app/src/main/java/dev/androidagent/app/assist/ScreenText.kt:39-129`, `docs/PERMISSIONS_AND_PRIVACY.md:69-84`, `docs/rebuild/04-problems.md:23,28`.)
- App bindings own the Android Assistant role, transparent separate task, launch/share routing and OS permissions. Typed Assistant and reviewed Android Share drafts use the session's normal turn builder. On Assistant entry reuse an active voice chat, or an empty unbound chat without a draft. Otherwise create a chat. Read only the permitted focused-window text or screenshot. Pass bounded text as context and show any allowed screenshot in typed Send's context disclosure. (`app/src/main/java/dev/androidagent/app/assist/AgentVoiceInteractionSessionService.kt:132-141,174-198,264-277,304-330`.) Preserve the underlying app when opening and dismissing the Assistant. (`app/src/main/java/dev/androidagent/app/assist/AgentVoiceInteractionSessionService.kt:155-231,280-344,389-424`, `docs/ARCHITECTURE.md:2978-3035`, `docs/rebuild/03-inventory.md:246-250`.)

Keep the sent memory out of the app transcript. The voice `user_memory` call uses the same gateway, run fence and sign-in scope as a text chat.

## Product and constraints

Serves P13 voice and Assistant, P07 Stop, P08 child updates, P12 replies, P18 rule announcements and P22 memory context and tool use. Apply 07 foreground service type and mic-start rules, separate Assistant task, consent, bounded screen context, redaction and immediate release of mic and focus. Keep child-output gating separate from call and text-run state. Physical phone checks are required for real mic, route, Assistant and live runtime. (`docs/rebuild/05-product-spec.md:67-81,111-127,175-181`, `docs/rebuild/07-constraints.md:32-33,55-72,132-141`.)

## Unit tests

| Given | Expect | Current test to port or extend |
| --- | --- | --- |
| Delayed provider/media readiness, type before context completes or context delivery fails | Microphone stays closed until all gates pass and stays closed on failed or canceled startup. | `voice/src/test/kotlin/dev/androidagent/voice/VoiceInputGateTest.kt:12-39` |
| Mic denied, wrong background context, stale event after Stop or network hang | Setup refuses before capture; local capture, playback and focus close promptly; old events cannot restart them. | `voice/src/main/kotlin/dev/androidagent/voice/AndroidRealtimeVoiceController.kt:138-167,268-293` |
| Mute and child-update pause are toggled independently | Mic mute still allows output. Pause only gates child output. Discard late or duplicate child announcements after cancellation. | `core/src/test/kotlin/dev/androidagent/core/VoiceChildUpdatesTest.kt:72-81,95-153`, `voice/src/main/kotlin/dev/androidagent/voice/AndroidRealtimeVoiceController.kt:361-385` |
| Connected headset, speaker, watch, then route loss | Correct route preference; restricted announcement never goes to an unapproved speaker. | `voice/src/test/kotlin/dev/androidagent/voice/BluetoothHeadphonesTest.kt:29-47`, `voice/src/test/kotlin/dev/androidagent/voice/AndroidRealtimeVoiceControllerTest.kt:27-31` |
| Claude or Antigravity text chat starts voice and process dies during setup or a live call | Reopen the same text engine, draft and history; voice is idle; only finalized transcripts persist once. | `docs/rebuild/04-problems.md:23` |
| Independent Assistant context switches, password and oversized tree, late screenshot, typed Send and revoked run | Check bounded/redacted text, permitted typed image only after Send, and zero revoked dispatch. Test independently disabled text and image sources. | `app/src/main/java/dev/androidagent/app/assist/ScreenText.kt:39-129`, `docs/PERMISSIONS_AND_PRIVACY.md:69-84` |
| Start a call with memory on, off and empty, call `user_memory`, then end the call | Memory arrives before audio only when on and not empty, never in the transcript, and the tool follows the gateway rules. End cleans up. Speaker and microphone routing stay a hardware check. |

## Corrections

- Defined Assistant chat choice and independent context switches, and clarified the Codex voice route and proposed WebSocket deferral.
