# Mike Desktop 2B-1: The JVM Session Store Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A `SessionStore` for the desktop node: SQLite on the JVM, with the same tables and the same behaviour as the phone's `LocalSessionStore`, plus the new per-chat data the node needs.

**Architecture:** The behaviour of a session store is written once as a test class in a new module `:store-testkit`. It runs against the phone's `LocalSessionStore` (under Robolectric, as that store's tests run today) and against the new `JvmSessionStore` in `:store-jvm`. `:core` gains a small `ChatMetaStore` interface for per-chat data that is not in `ChatSession`; `JvmSessionStore` implements both.

**Tech Stack:** Kotlin 2.1.0 on JVM 17, `org.xerial:sqlite-jdbc` (the newest stable release on Maven Central; look it up, do not guess), kotlinx.serialization-json 1.7.3, kotlinx-coroutines 1.9.0, JUnit 4.13.2, kotlinx-coroutines-test 1.9.0.

**Spec:** `docs/superpowers/specs/2026-12-07-mike-desktop-design.md` (section 1, the session store row) and `docs/superpowers/plans/2026-12-07-desktop-stage2-roadmap.md` (rulings 2, 3 and 4). The behaviour to match is `workspace/src/main/java/dev/androidagent/workspace/LocalSessionStore.kt`.

## Global Constraints

- No change to how the phone app behaves. `LocalSessionStore.kt` is not edited. In `:workspace` this plan adds one test class and one test dependency.
- `:store-jvm` and `:store-testkit` are plain JVM modules: no `android.*`, no `androidx.*`. `:store-jvm` depends on `:core` and nothing else of this repository.
- Tables `sessions`, `messages`, `run_queue`, `composer_drafts` and `agent_tasks` have exactly the columns, types, defaults, keys and index that `LocalSessionStore.Database.onCreate` creates (schema version 9). The new table is `chat_meta(session TEXT PRIMARY KEY REFERENCES sessions(id) ON DELETE CASCADE, payload TEXT NOT NULL)`.
- The store never writes into a chat's project folder, and never deletes anything in it.
- The store takes its root folder as a constructor argument. Nothing in it reads an environment variable or a user folder.
- Every source file starts with the repository's licence header (copy it from `core/src/main/kotlin/dev/androidagent/core/Contracts.kt`).
- Build with `JAVA_HOME=C:\Program Files\Android\Android Studio\jbr`, `gradlew.bat`, `--no-daemon`.
- Do not edit `.github/workflows/android.yml`, `docs/ARCHITECTURE.md` or `PROGRESS.md`: other work is changing them. Put what belongs there in your report; the architect adds it at merge.
- In `settings.gradle.kts` add one new line, `include(":store-jvm", ":store-testkit")`, as the last line of the file. Change no other line of it.
- Commits: conventional messages, no `git commit -s`, ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and `Signed-off-by: Claude Opus 5.5 <noreply@anthropic.com>`. No push, no pull request.

## Review Focus

1. Deleting a chat that works in a project folder: the project folder and everything in it must still be there afterwards.
2. A chat id that is not a UUID (`..`, a path, an empty string) given to any function that builds a folder path: it must be refused, as the phone refuses it.
3. A process that died while a reply was streaming: on the next open that message reads `interrupted`, not `streaming`.
4. A database written by a newer build with extra columns or an unknown engine name: it opens, and the chat reads as Codex.
5. Many writers at once (a streaming reply, a draft save and a queue save together): no `SQLITE_BUSY` error reaches a caller and no write is lost.

---

### Task 1: The store's behaviour as shared tests, and `JvmSessionStore`

**Files:**
- Modify: `settings.gradle.kts` (one line, see Global Constraints)
- Create: `core/src/main/kotlin/dev/androidagent/core/ChatMeta.kt`
- Create: `store-testkit/build.gradle.kts`, `store-testkit/src/main/kotlin/dev/androidagent/store/testkit/SessionStoreContract.kt`
- Modify: `workspace/build.gradle.kts` (add `testImplementation(project(":store-testkit"))`)
- Create: `workspace/src/test/kotlin/dev/androidagent/workspace/LocalSessionStoreContractTest.kt`
- Create: `store-jvm/build.gradle.kts`, `store-jvm/src/main/kotlin/dev/androidagent/store/JvmSessionStore.kt`
- Test: `store-jvm/src/test/kotlin/dev/androidagent/store/JvmSessionStoreContractTest.kt`, `JvmSessionStoreTest.kt`

**Interfaces:**
- Consumes: `SessionStore`, `ChatSession`, `ChatMessage`, `QueuedTurn`, `SessionAgentTask`, `EngineSwitch`, `ChatTitles` of `:core`.
- Produces:

```kotlin
// :core, ChatMeta.kt
/** What the node keeps about a chat beside its [ChatSession]. Every field has a default, so an old or empty payload reads. */
@Serializable
data class ChatMeta(
    val pinned: Boolean = false,
    /** Order among pinned chats, lowest first. */
    val pinOrder: Long = 0,
    val planMode: Boolean = false,
    /** Absolute path of the project folder the chat works in, on this node. Null for a general chat. */
    val folder: String? = null,
    /** A model picked for another engine, waiting until the chat is free. */
    val pendingPick: PendingPick? = null,
    /** The user has seen this chat up to this time, epoch millis. */
    val seenUntil: Long = 0,
    /** The chat's permission level with its signature. The node owns the format; the store only keeps it. */
    val permission: String? = null,
)

@Serializable
data class PendingPick(val engine: EngineKind, val model: String? = null, val effort: String? = null)

interface ChatMetaStore {
    /** Every chat that has data, by chat id. A chat with none is absent and reads as `ChatMeta()`. */
    val meta: StateFlow<Map<String, ChatMeta>>
    /** Change one chat's data and answer the new value. Fails when the chat does not exist. */
    suspend fun update(sessionId: String, change: (ChatMeta) -> ChatMeta): ChatMeta
}

// :store-testkit
abstract class SessionStoreContract {
    /** A store over [root]. Called again with the same folder to reopen it. */
    protected abstract fun open(root: File): SessionStore
    /** Release [store] so that [open] can be called again on the same folder. */
    protected abstract fun close(store: SessionStore)
}

// :store-jvm
class JvmSessionStore(root: File) : SessionStore, ChatMetaStore, AutoCloseable {
    /** The chat's own folder, which Mike owns: attachments, the trace, files of a general chat. Never the project folder. */
    fun privateFolder(sessionId: String): File
}
```

Folders under `root`: the database is `root/mike.db`; a chat's private folder is `root/chats/<id>/workspace`, the same shape as the phone's `sessions/<id>/workspace`.

`JvmSessionStore.workspace(sessionId)` answers the folder the engine works in: `File(meta.folder)` when the chat has a project folder, the private folder otherwise. `appendTrace` writes `session-trace.jsonl` into the private folder in both cases. `deleteSession` deletes `root/chats/<id>` and nothing else.

- [ ] **Step 1: Baseline**

Run: `gradlew.bat :core:test :workspace:testDebugUnitTest --no-daemon`. Write the test counts in your report. If `:workspace:testDebugUnitTest` cannot run on this machine for a reason that is not yours (the delta fixture, the NDK), record the exact error, say so in the report with status DONE_WITH_CONCERNS at the end, and go on: the contract class must still compile in `:workspace`.

- [ ] **Step 2: Add `ChatMeta.kt` to `:core`**

The code above, with the licence header. Run `gradlew.bat :core:test --no-daemon`: the same count as the baseline, all passing.

- [ ] **Step 3: Write `SessionStoreContract`**

`store-testkit/build.gradle.kts`: a JVM module like `:core`; `api(project(":core"))`, `api("junit:junit:4.13.2")`, `api("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")`. The class is in the main source set, because two other modules' tests extend it. Each test makes its own temporary folder and deletes it afterwards.

The tests, one `@Test` each. Take the cases from `LocalSessionStoreTest.kt` that do not build an old schema by hand, and add the ones that file does not have:

- `aNewChatRunsOnCodexByDefaultAndIsBlank`: `createSession()` gives engine CODEX, `hasMessages == false`, `titlePending == true`, title `New chat`, and it is in `sessions`.
- `sessionsAreListedByLatestActivity`: appending a message to the older of two chats moves it first.
- `aMessageIsAppendedUpdatedAndReadBackInOrder`: `append` twice with the same `createdAt` keeps insertion order; `updateMessage` changes text and state; `messages(id)` emits the new list.
- `updateMessageDoesNotReorderChats`.
- `attachmentPathsSurviveAReopen`.
- `aStreamingMessageReadsInterruptedAfterAReopen`: append a message with state `streaming`, close, open: its state is `interrupted`.
- `theEngineOfAChatSurvivesAReopen`.
- `aChatKeepsOneThreadPerEngineAcrossSwitchesAndReopens` and `anEmptyChatChangesEngineWithNothingToCatchUp`: as in `LocalSessionStoreTest`.
- `setEngineClearsTheModelChoice` and `markCaughtUpClearsCatchUpFrom`.
- `provisionalAndChosenTitlesSurviveAReopenAndManualNamesAreProtected`: as in `LocalSessionStoreTest`.
- `renameNormalizesAndNeverStoresABlankTitle`: `rename(id, "   ")` stores `New chat`; a title longer than `ChatTitles.MAX_LENGTH` is cut to it.
- `childLinksAndTaskReceiptsSurviveAReopen`, `aChildOfAMissingParentIsRefused`, `aParentLinkThatWouldFormACycleIsRefused`, `aChildKeepsItsFirstParent`.
- `deletingAParentKeepsTheChildWithoutAParent`.
- `modelChoiceSurvivesAReopen`.
- `draftsSurviveAReopenKeepExactWhitespaceAndAnEmptyDraftIsRemoved`.
- `queuedTurnsSurviveAReopenInOrderAndAreReplacedAsAWhole`.
- `deletingAChatRemovesItsMessagesDraftAndFolder`.
- `aChatIdThatIsNotAUuidIsRefused`: `workspace("..")`, `workspace("")` and `workspace("a/b")` each throw `IllegalArgumentException`.
- `theTraceIsOneJsonLinePerEvent`: two `appendTrace` calls give a file of two lines in the chat's folder.
- `getSessionOfAnUnknownIdIsNull`.

`LocalSessionStoreContractTest` in `:workspace`: a Robolectric test (`@RunWith(RobolectricTestRunner::class)`, `@Config(sdk = [35])`, as `LocalSessionStoreTest`) that extends the contract. `LocalSessionStore` takes a `Context`, not a folder: `open` ignores `root` and uses the Robolectric application context; `close` closes what `LocalSessionStoreTest` closes between reopen steps. If a contract test cannot be satisfied by `LocalSessionStore` as it is, do not change `LocalSessionStore` and do not weaken the test silently: mark that one test `@Ignore("<reason>")` in the `:workspace` subclass only, and list each one in your report with what the phone store does instead. Such a difference is a finding the architect must see.

Run: `gradlew.bat :workspace:testDebugUnitTest --tests "*LocalSessionStoreContractTest*" --no-daemon`. Expected: every test not ignored passes.

- [ ] **Step 4: Write the failing JVM tests**

`store-jvm/build.gradle.kts`: a JVM module like `:core` with `kotlin("plugin.serialization")`; `api(project(":core"))`, `implementation("org.xerial:sqlite-jdbc:<version>")`, `testImplementation(project(":store-testkit"))`.

`JvmSessionStoreContractTest`: extends the contract; `open` is `JvmSessionStore(root)`, `close` is `close()`.

`JvmSessionStoreTest`:
- `theSchemaMatchesThePhonesVersionNine`: for each of `sessions`, `messages`, `run_queue`, `composer_drafts`, `agent_tasks`, the rows of `PRAGMA table_info(<table>)` (name, type, notnull, default, pk) equal a list written in the test from `LocalSessionStore.Database.onCreate`; the index `message_session` exists on `messages(session, created)`; `PRAGMA user_version` is 9; `PRAGMA foreign_keys` is 1; `PRAGMA journal_mode` is `wal`.
- `aChatWithAProjectFolderWorksThere`: after `update(id) { it.copy(folder = project.path) }`, `workspace(id)` is the project folder and `privateFolder(id)` is under `root/chats/<id>`.
- `deletingAProjectChatLeavesTheProjectFolderAlone`: a project folder with a file in it; delete the chat; the folder and the file exist, the private folder does not.
- `theTraceOfAProjectChatIsNotWrittenIntoTheProject`.
- `aProjectFolderThatNoLongerExistsDoesNotBreakTheChat`: `workspace(id)` still answers that path and creates nothing; `getSession(id)` and `messages(id)` still work.
- `metaSurvivesAReopenAndIsRemovedWithItsChat`.
- `metaOfAChatWithNoneIsAbsent`, and `update` on an unknown chat throws `IllegalStateException`.
- `anUnreadableMetaPayloadReadsAsDefaults`: write `not json` into `chat_meta.payload` with JDBC, open: the chat opens and its meta is `ChatMeta()`.
- `aMetaPayloadWithUnknownFieldsKeepsTheKnownOnes`.
- `anUnknownStoredEngineFallsBackToCodex`: as in `LocalSessionStoreTest`.
- `aDatabaseWithExtraColumnsFromANewerBuildOpens`: add a column `future TEXT` to `sessions` and set `user_version` to 12 with JDBC; the store opens and lists the chats.
- `writersAtTheSameTimeLoseNothing`: 8 coroutines on `Dispatchers.IO`, each doing 200 `updateMessage` calls on its own message while two others loop `saveComposerDraft` and `saveQueuedTurns`; no call throws, and every message's final text is its last write.
- `aSecondStoreOnTheSameFolderIsRefused`: opening `JvmSessionStore(root)` while one is open throws `IllegalStateException` whose message says the database is in use. Hold an exclusive `FileLock` on `root/mike.lock` for the life of the store.
- `closeReleasesTheFolder`: after `close()`, a new store opens on the same root, and the root can be deleted.

Run: `gradlew.bat :store-jvm:test --no-daemon`. Expected: compilation fails, `JvmSessionStore` does not exist.

- [ ] **Step 5: Implement `JvmSessionStore`**

Keep the SQL statements of `LocalSessionStore` (the same queries, the same order of writes, the same transaction boundaries). One JDBC connection, used only inside one `Mutex` on `Dispatchers.IO`, as `LocalSessionStore.mutate` does. On open: `PRAGMA foreign_keys=ON`, `PRAGMA journal_mode=WAL`, `PRAGMA busy_timeout=5000`; create the tables when `user_version` is 0 and set it to 9; `CREATE TABLE IF NOT EXISTS chat_meta(...)`; then `UPDATE messages SET state='interrupted' WHERE state='streaming'`. A `user_version` above 9 is left as it is. There is no upgrade code from versions below 9: no desktop release ever wrote one.

`workspace(sessionId)` does not seed anything: `WorkspaceSeeder` is phone material.

- [ ] **Step 6: Run everything this task touched**

Run: `gradlew.bat :core:test :store-testkit:build :store-jvm:test :workspace:testDebugUnitTest --no-daemon`
Expected: all pass (or the recorded Step 1 limitation for `:workspace`, unchanged).

Then: `gradlew.bat :app:assembleDevDebug --no-daemon`. Expected: BUILD SUCCESSFUL. The first Android build downloads pinned binaries in `tools/prepare_runtime.py` and normally takes about five minutes; if that step shows no progress for ten minutes, stop it, run `python -u tools/prepare_runtime.py` by hand to see where it stops, then build again.

- [ ] **Step 7: Commit**

Two commits:

```bash
git add settings.gradle.kts core store-testkit workspace
git commit -m "test(store): write the session store's behaviour as shared tests"
git add store-jvm
git commit -m "feat(store): add a session store on SQLite for the JVM"
```

---

## Gate of this plan

1. A task review, by an agent that did not write the code.
2. `gradlew.bat :core:test :store-jvm:test :workspace:testDebugUnitTest :app:assembleDevDebug :app:lintDevDebug --no-daemon`.
3. The architect reads every `@Ignore` in `LocalSessionStoreContractTest` and rules on each difference.
