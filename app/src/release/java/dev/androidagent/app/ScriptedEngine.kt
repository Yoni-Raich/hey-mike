package dev.androidagent.app

import android.content.Context
import dev.androidagent.core.AgentEngine
import kotlinx.coroutines.CoroutineScope

/** Release builds have no scripted engine: chats always talk to the real one. */
@Suppress("UNUSED_PARAMETER")
internal fun scriptedEngine(context: Context, scope: CoroutineScope): AgentEngine? = null
