package dev.androidagent.uilogic

fun folderName(path: String): String =
    path.trimEnd('\\', '/').substringAfterLast('\\').substringAfterLast('/').ifBlank { path }
