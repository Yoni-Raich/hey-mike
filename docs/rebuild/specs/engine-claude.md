# Claude Code engine module

**Depends on** `:contracts`. Own stream-json, CLI control frames, Claude login and usage protocol, native transcript mapping and the Claude projection of phone MCP tools. Share one adapter between phone and computer. Inject process, transcript, account and tool ports from `:app`. Wire the existing bridge logic to the central tool gateway. Evidence `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt:589-627,931-1023,1221-1282`, `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeProtocol.kt:96-113,309-364`.

## Public API

`EngineAdapter.open(EngineOpen)` consumes the selected `ExecutionLink` and returns the shared `EngineLink`. The descriptor uses the stable Claude ID with phone and computer targets, Plan prompt, compact, supported steer, model/effort/context and skill capabilities. It reports live-catalog availability and runtime requirements per route. The optional route ports receive validated working-directory references and versioned helper requests. The process environment has only the route's own account and permissions. Evidence `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeProtocol.kt:96-113,402-421,495-576`, `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt:489-571,931-1003`.

```kotlin
interface ClaudeAdapter : EngineAdapter, EngineAccountAccess

interface ClaudeTranscriptPort {
    suspend fun read(thread: NativeThreadRef): Outcome<ClaudeTranscriptSnapshot>
    suspend fun append(request: ClaudeTranscriptAppend): Outcome<NativeTranscriptCursor>
}
```

Expose the transcript port through `:contracts` if transport implements it. The normalized snapshot carries native record ID, parent ID, role, content reference, branch head and compaction boundary. The append contains versioned records and expected head, and returns the confirmed cursor. Raw transcript JSON remains at the engine/host boundary. All shared `EngineLink` operations use the same outcomes and correlations as other engines.

## States, events and errors

| Input | Output and effect |
| --- | --- |
| Open/start | Prepare or connect with a verified CLI and scope. Initialize the stream; report login required, native session missing, external writer busy or launch failed separately. On phone, open official login and support code completion, cancellation and sign-out via the account port. On computer use the host's sign-in and login flow. |
| Stream or result | Map native activity, item deltas and final text to stable item IDs. Filter internal reminders and synthetic `No response requested.` messages. Report model, slash command, context, compaction and usage facts. Normal usage reads use live replies or cached readings, with unknown before a useful reply. |
| Steer or background wake | Report steer acceptance or that it was too late. Report an idle background wake as a distinct fact. Accept tools only after `:session` claims a fresh scoped run. Interrupt refused callbacks from parked, superseded or deleted threads. Stop cancels outstanding native background tasks even when the last visible cycle has ended. |
| Phone tool or provider approval | Authenticate the loopback or remote bridge. Correlate the native event with the claimed run and the central broker's one-use ID. Cancel waiters on Stop, native end or lost transport. Keep MCP deadline longer than tool/question deadlines. |
| OAuth refresh failure | Coalesce refresh per account. Retry once only when there has been no visible output, native write or phone tool work and the original dispatch is still valid. After work starts, report failure or unknown outcome and let the session decide recovery. |
| Stop or stream close | Mark the old process detached before accepting another start. Send CLI interrupt and stop active native tasks where supported. Publish terminal facts before waking waiters, close streams and release the bridge. Treat expected interrupted I/O as teardown. |

Sources `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt:243-271,412-477,606-627,725-816,1024-1105,1221-1282`, `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeStreamMapper.kt:159-204,286-310,423-439`, `mcp-loopback/src/main/kotlin/dev/androidagent/mcp/LoopbackMcpServer.kt:141-159`, `docs/ARCHITECTURE.md:4140-4208`.

Add the current quoted memory profile when a phone process starts or resumes, and in the host instructions on a computer. When a write fails, report the delivery as uncertain and recover only on the next explicit message. (`engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt:939-953,978-994,1199-1220`.)

## Threading and persistence

- Use I/O for streams and transcripts, serialized writes per process and a bounded per-run buffer. Emit callbacks outside process locks. Use per-account refresh coalescing and independent login control. Make late callbacks observe the current generation before they can send anything. Evidence `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt:744-816,1009-1105,1179-1197`, `938622e0`, `5b5884aa`.
- Keep auth files with the route's account store. `:session` persists chat links and handoff cursor. Parse versioned native records preserving author, active branch, compact summary and ancestry. Seed only under an eligible writer claim, after detaching an idle Mike process and checking the expected branch head. Advance only on confirmation. Remote hydration deduplicates by native message ID and approved local matches. Preserve external writers and sign-in files. Evidence `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeProtocol.kt:319-345`, `remote/src/main/kotlin/dev/androidagent/remote/ClaudeHistorySync.kt:9-65`, `docs/ARCHITECTURE.md:4067-4112,4180-4208`.
- Use short-lived MCP credentials scoped to the current link and live run. Keep tool registration and native CLI tool search separate from authority to act. Permit eligible native phone account reads only when the account grant allows them. Disable connector discovery for ordinary phone chats without connectors. Computer-native reads follow host setup. Evidence `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeProtocol.kt:96-113`, `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt:896-928`, `docs/ARCHITECTURE.md:668-709`.

Drop a broken writer without flushing or replaying its frame, and resume the native session ID only through a new send. Run background text work as a separate one-shot with no tools, no MCP servers, no settings and no session persistence, on the Haiku model by default, with the ordinary sign-in and a 180-second limit. (`engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt:331-335,903-908,1428-1429`, `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeProtocol.kt:215,228-235`.)

## Features and constraints

Serves P01 phone Claude setup, P03 native history, P04 streaming, commands and skills, P05 both routes, P06 usage and optional window start, P07 queue/steer/Stop, P08 follow-ups, P12 approvals, P13 supported voice delegation, P14 host continuity, P20 eligible account reads and P22 memory context and one-shot learning. `:accounts` owns long-context setting storage and passes the effective value with each turn, with the Claude adapter owning its definition and capability mapping. See `docs/rebuild/06-settings-and-ux.md:37-48`.

Apply [07 engine protocol and runtime](../07-constraints.md#engine-protocol-and-runtime) for OAuth retry, background cycles, stream close, transcripts, connector scope, tool search and compaction. Use the pinned loader on phone through the runtime port. On computer, preserve tool search, versioned helpers and the writer lock checks from [07 computers over SSH](../07-constraints.md#computers-over-ssh). Set MCP timeouts above interactive deadlines, including the 10-minute MCP versus 8-minute question case. Evidence `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeProtocol.kt:96-113`, `engine-claude/src/test/kotlin/dev/androidagent/engineclaude/ClaudeComputerTest.kt:128-129`, `ac70cdda`, `b9ea1510`, `0d51166b`.

## Unit tests

| Fixture or fake | Expected result |
| --- | --- |
| Phone and computer initialize, login, catalog and resume fixtures | Both use the same parser. Catalog invalidates on runtime revision; stale readings stay marked. No empty usage probe turn. Missing imported native thread stays blocked. Port `engine-claude/src/test/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngineTest.kt:616-651,735-795` and fixtures under `engine-claude/src/test/resources/claude/`. |
| Concurrent auth refresh; failure before work, after output or after either tool path | Coalesce refresh; retry only the eligible attempt once. Stop or newer steer invalidates it. Port `engine-claude/src/test/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngineTest.kt:114-206`, `engine-claude/src/test/kotlin/dev/androidagent/engineclaude/ClaudeStreamMapperTest.kt:58`. |
| Background completion while idle, late steer and Stop during blocked read | Claim one new cycle through session, filter native reminders, refuse stale tools and verify the next turn gets a fresh process. Port `engine-claude/src/test/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngineTest.kt:448`, cover `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeStreamMapper.kt:286-310`. |
| Branched transcript, compaction boundary, partial import and stale writer | Read active branch only, preserve original roles, dedup across sync and only append to the verified head. Port `remote/src/test/kotlin/dev/androidagent/remote/ClaudeHistorySyncTest.kt:17-38,71-103`, cover `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeProtocol.kt:319-345`. |
| Valid and invalid MCP credentials, Stop during question and allowed/revoked connector | Unauthorized requests never reach the gateway. Tool deadlines fit inside the bridge timeout. Revocation and Stop reject late replies. Port `mcp-loopback/src/test/kotlin/dev/androidagent/mcp/LoopbackMcpServerTest.kt:45-74,189-204`, `engine-claude/src/test/kotlin/dev/androidagent/engineclaude/ClaudeAccountConnectionsTest.kt:26`. |
| Fail a write, reuse a stale peer, start with memory on and off, and run a one-shot past its deadline | The broken writer is dropped and not replayed. The profile arrives as quoted context only when on. The one-shot has no tool or persistence options and its process is cleaned up on timeout. Port `engine-claude/src/test/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngineTest.kt:689-715`, `engine-claude/src/test/kotlin/dev/androidagent/engineclaude/ClaudeUserMemoryTest.kt:30-55`. |
