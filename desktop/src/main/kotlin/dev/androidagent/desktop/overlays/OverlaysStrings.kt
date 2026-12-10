/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */


package dev.androidagent.desktop.overlays

import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.text.Bidi

/**
 * The texts of the palette, the key map and the dialogs (task B12), read through `LocalStrings.current.overlays`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 *
 * Hebrew: every sentence starts with a Hebrew word, so it reads right to left; a key chord, a
 * version or a chat title inside one is isolated with `Bidi`. Buttons are action nouns.
 */
interface OverlaysStrings {
    // The palette (DESIGN §4.7, mockup 15-A).
    /** The palette's accessible name. */
    val paletteName: String
    val paletteSearch: String
    val groupChats: String
    val groupFolders: String
    val groupActions: String

    /** The row that opens the rest of a group; [n] is how many are hidden. */
    fun showAll(n: Int): String
    val noMatch: String
    val noMatchNote: String
    val searchingMessages: String

    /** The second line of a folder row. */
    val newChatHere: String
    val hintMove: String
    val hintOpen: String
    val hintNewPane: String
    val hintActionsOnly: String

    // The key map (DESIGN §6, mockup 15-B).
    val keyMapTitle: String
    val keyMapSearch: String
    val keyMapClose: String
    val keyMapGlobal: String
    val keyMapChat: String
    val keyMapCards: String
    val keyMapList: String
    val keyMapNoMatch: String

    /** Said of a key the user rebound. */
    val keyMapChanged: String
    val keyMapNote: String
    val keyMapOpenSettings: String

    // Rows of the key map that hold more than one command.
    val rowNextPreviousChat: String
    val rowOpenNth: String
    val rowSideTabs: String
    val rowRegions: String
    val rowZoom: String
    val rowScroll: String
    val rowOptions: String
    val rowListMove: String
    val rowListEnds: String
    val rowListHelpers: String

    // The dialogs (DESIGN §4.8, §5.4, §7, §8, mockup 14).
    fun stopAllTitle(n: Int): String

    /** [title] is the chat's, as the node gives it; it is isolated in its own direction here. */
    fun deleteTitle(title: String): String
    val deleteText: String
    val quitTitle: String
    fun quitText(n: Int): String
    val stopAllAndQuit: String
    val restartTitle: String

    /** [version] is the node's, isolated left to right. */
    fun restartVersion(version: String): String
    fun restartText(n: Int): String
    val restart: String

    /**
     * The name of [command] in the palette and the key map. Not walked by `StringsTest` (its
     * argument is not a number); `KeyMapSheetTest` checks every command in both languages.
     */
    fun commandName(command: Command): String
}

object OverlaysStringsEn : OverlaysStrings {
    override val paletteName = "Command palette"
    override val paletteSearch = "Search chats and actions"
    override val groupChats = "Chats"
    override val groupFolders = "Folders"
    override val groupActions = "Actions"
    override fun showAll(n: Int) = "Show all ($n)"
    override val noMatch = "Nothing matches"
    override val noMatchNote = "Try other words, or start with > to see actions only."
    override val searchingMessages = "Searching messages…"
    override val newChatHere = "New chat in this folder"
    override val hintMove = "move"
    override val hintOpen = "open"
    override val hintNewPane = "new pane"
    override val hintActionsOnly = "actions only"

    override val keyMapTitle = "Keyboard"
    override val keyMapSearch = "Search keys"
    override val keyMapClose = "Close"
    override val keyMapGlobal = "Global"
    override val keyMapChat = "Chat"
    override val keyMapCards = "Cards"
    override val keyMapList = "List"
    override val keyMapNoMatch = "No key matches"
    override val keyMapChanged = "Changed"
    override val keyMapNote = "Letters are physical keys: on a Hebrew layout Ctrl K is the same key."
    override val keyMapOpenSettings = "Change keys in Settings"

    override val rowNextPreviousChat = "Next / previous chat"
    override val rowOpenNth = "Nth chat in the list"
    override val rowSideTabs = "Activity / Files / Details"
    override val rowRegions = "Next / previous region"
    override val rowZoom = "Zoom in / out / reset"
    override val rowScroll = "Top / latest"
    override val rowOptions = "Pick an option"
    override val rowListMove = "Move up / down"
    override val rowListEnds = "First / last"
    override val rowListHelpers = "Show / hide helpers"

    override fun stopAllTitle(n: Int) = if (n == 1) "Stop 1 working chat?" else "Stop $n working chats?"
    override fun deleteTitle(title: String) = "Delete \"${Bidi.auto(title, false)}\"?"
    override val deleteText = "This removes the chat and its messages from this computer."
    override val quitTitle = "Quit Mike?"
    override fun quitText(n: Int) = when (n) {
        0 -> "No chat is working."
        1 -> "1 chat is working. Quitting stops it."
        else -> "$n chats are working. Quitting stops them."
    }
    override val stopAllAndQuit = "Stop all and quit"
    override val restartTitle = "Restart to update?"
    override fun restartVersion(version: String) = "Mike ${Bidi.ltr(version, false)} is ready to install."
    override fun restartText(n: Int) = when (n) {
        0 -> "No chat is working."
        1 -> "1 chat is working. Restarting stops it."
        else -> "$n chats are working. Restarting stops them."
    }
    override val restart = "Restart"

    override fun commandName(command: Command): String = when (command) {
        Command.PALETTE -> "Command palette"
        Command.NEW_CHAT -> "New chat"
        Command.NEW_CHAT_HERE -> "New chat, same folder"
        Command.NEW_CHAT_IN_FOLDER -> "New chat in a folder"
        Command.GO_TO_WAITING -> "Oldest waiting approval or question"
        Command.NEXT_CHAT -> "Next chat"
        Command.PREVIOUS_CHAT -> "Previous chat"
        Command.RECENT_NEXT -> "Recent chats"
        Command.RECENT_PREVIOUS -> "Recent chats, back"
        Command.OPEN_CHAT_1, Command.OPEN_CHAT_2, Command.OPEN_CHAT_3, Command.OPEN_CHAT_4, Command.OPEN_CHAT_5,
        Command.OPEN_CHAT_6, Command.OPEN_CHAT_7, Command.OPEN_CHAT_8, Command.OPEN_CHAT_9,
        -> "Chat ${Command.openChat.indexOf(command) + 1} in the list"
        Command.TOGGLE_LIST -> "Show or hide the chat list"
        Command.TOGGLE_SIDE -> "Show or hide the side area"
        Command.SIDE_ACTIVITY -> "Side area: Activity"
        Command.SIDE_FILES -> "Side area: Files"
        Command.SIDE_DETAILS -> "Side area: Details"
        Command.OPEN_IN_NEW_PANE -> "Open a chat in a new pane"
        Command.CLOSE_PANE -> "Close pane"
        Command.FOCUS_NEXT_REGION -> "Next region"
        Command.FOCUS_PREVIOUS_REGION -> "Previous region"
        Command.STOP_ALL -> "Stop all working chats"
        Command.SETTINGS -> "Settings"
        Command.KEY_MAP, Command.KEY_MAP_ALT -> "Keyboard map"
        Command.ZOOM_IN -> "Zoom in"
        Command.ZOOM_OUT -> "Zoom out"
        Command.ZOOM_RESET -> "Reset zoom"
        Command.QUIT -> "Quit Mike"
        Command.FOCUS_COMPOSER -> "Focus the composer"
        Command.STOP_CHAT -> "Stop this chat"
        Command.MODEL_MENU -> "Model, effort and engine"
        Command.PLAN_MODE -> "Plan mode on or off"
        Command.ATTACH_FILES -> "Attach files"
        Command.FIND -> "Find in chat"
        Command.FIND_NEXT -> "Next match"
        Command.FIND_PREVIOUS -> "Previous match"
        Command.RENAME_CHAT -> "Rename chat"
        Command.COPY_LAST_REPLY -> "Copy the last reply"
        Command.SEND -> "Send · Steer or Queue"
        Command.SEND_OTHER -> "The other one, once"
        Command.EDIT_LAST_QUEUED -> "Edit the last queued message"
        Command.RECALL_LAST -> "Recall your last message"
        Command.STOP_BY_ESCAPE -> "Stop (empty composer)"
        Command.SLASH_MENU -> "Skills and commands"
        Command.SCROLL_TOP -> "Top of the chat"
        Command.SCROLL_LATEST -> "Latest message"
        Command.TOGGLE_GROUP -> "Expand or collapse a group"
        Command.ALLOW -> "Allow"
        Command.DENY -> "Deny"
        Command.ALLOW_FOR_CHAT -> "Allow for this chat"
        Command.OPTION_1, Command.OPTION_2, Command.OPTION_3, Command.OPTION_4, Command.OPTION_5,
        Command.OPTION_6, Command.OPTION_7, Command.OPTION_8, Command.OPTION_9,
        -> "Option ${Command.options.indexOf(command) + 1}"
        Command.OTHER_ANSWER -> "Other answer"
        Command.SKIP -> "Skip"
        Command.CARD_BACK -> "Back to typing"
        Command.LIST_UP -> "Previous row"
        Command.LIST_DOWN -> "Next row"
        Command.LIST_FIRST -> "First row"
        Command.LIST_LAST -> "Last row"
        Command.LIST_OPEN -> "Open"
        Command.LIST_OPEN_NEW_PANE -> "Open in new pane"
        Command.LIST_RENAME -> "Rename"
        Command.LIST_PIN -> "Pin or unpin"
        Command.LIST_MARK_UNREAD -> "Mark unread"
        Command.LIST_DELETE -> "Delete"
        Command.LIST_MENU, Command.LIST_MENU_KEY -> "Context menu"
        Command.LIST_EXPAND -> "Show helpers"
        Command.LIST_COLLAPSE -> "Hide helpers"
    }
}

object OverlaysStringsHe : OverlaysStrings {
    override val paletteName = "לוח הפקודות"
    override val paletteSearch = "חיפוש צ'אטים ופעולות"
    override val groupChats = "צ'אטים"
    override val groupFolders = "תיקיות"
    override val groupActions = "פעולות"
    override fun showAll(n: Int) = "הצגת הכול ($n)"
    override val noMatch = "אין התאמות"
    override val noMatchNote = "אפשר לנסות מילים אחרות, או להתחיל ב־> כדי לראות רק פעולות."
    override val searchingMessages = "מחפש בהודעות…"
    override val newChatHere = "צ'אט חדש בתיקייה הזאת"
    override val hintMove = "מעבר"
    override val hintOpen = "פתיחה"
    override val hintNewPane = "חלונית חדשה"
    override val hintActionsOnly = "פעולות בלבד"

    override val keyMapTitle = "מקלדת"
    override val keyMapSearch = "חיפוש מקשים"
    override val keyMapClose = "סגירה"
    override val keyMapGlobal = "כללי"
    override val keyMapChat = "צ'אט"
    override val keyMapCards = "כרטיסים"
    override val keyMapList = "רשימה"
    override val keyMapNoMatch = "אין מקש שמתאים"
    override val keyMapChanged = "שונה"
    override val keyMapNote = "האותיות הן מקשים פיזיים: גם בפריסה עברית ${Bidi.ltr("Ctrl K", true)} הוא אותו מקש."
    override val keyMapOpenSettings = "שינוי מקשים בהגדרות"

    override val rowNextPreviousChat = "הצ'אט הבא / הקודם"
    override val rowOpenNth = "צ'אט לפי מקומו ברשימה"
    override val rowSideTabs = "פעילות / קבצים / פרטים"
    override val rowRegions = "האזור הבא / הקודם"
    override val rowZoom = "הגדלה / הקטנה / איפוס"
    override val rowScroll = "תחילת הצ'אט / ההודעה האחרונה"
    override val rowOptions = "בחירת אפשרות"
    override val rowListMove = "שורה למעלה / למטה"
    override val rowListEnds = "השורה הראשונה / האחרונה"
    override val rowListHelpers = "הצגה / הסתרה של העוזרים"

    override fun stopAllTitle(n: Int) = when (n) {
        1 -> "לעצור צ'אט אחד שעובד?"
        2 -> "לעצור שני צ'אטים שעובדים?"
        else -> "לעצור $n צ'אטים שעובדים?"
    }
    override fun deleteTitle(title: String) = "למחוק את \"${Bidi.auto(title, true)}\"?"
    override val deleteText = "הצ'אט וההודעות שלו יימחקו מהמחשב הזה."
    override val quitTitle = "לצאת מ־Mike?"
    override fun quitText(n: Int) = when (n) {
        0 -> "אף צ'אט לא עובד."
        1 -> "צ'אט אחד עובד. היציאה עוצרת אותו."
        2 -> "שני צ'אטים עובדים. היציאה עוצרת אותם."
        else -> "$n צ'אטים עובדים. היציאה עוצרת אותם."
    }
    override val stopAllAndQuit = "עצירת הכול ויציאה"
    override val restartTitle = "להפעיל מחדש כדי לעדכן?"
    override fun restartVersion(version: String) = "הגרסה ${Bidi.ltr(version, true)} של Mike מוכנה להתקנה."
    override fun restartText(n: Int) = when (n) {
        0 -> "אף צ'אט לא עובד."
        1 -> "צ'אט אחד עובד. ההפעלה מחדש עוצרת אותו."
        2 -> "שני צ'אטים עובדים. ההפעלה מחדש עוצרת אותם."
        else -> "$n צ'אטים עובדים. ההפעלה מחדש עוצרת אותם."
    }
    override val restart = "הפעלה מחדש"

    override fun commandName(command: Command): String = when (command) {
        Command.PALETTE -> "לוח הפקודות"
        Command.NEW_CHAT -> "צ'אט חדש"
        Command.NEW_CHAT_HERE -> "צ'אט חדש באותה תיקייה"
        Command.NEW_CHAT_IN_FOLDER -> "צ'אט חדש בתיקייה"
        Command.GO_TO_WAITING -> "האישור או השאלה שממתינים הכי הרבה זמן"
        Command.NEXT_CHAT -> "הצ'אט הבא"
        Command.PREVIOUS_CHAT -> "הצ'אט הקודם"
        Command.RECENT_NEXT -> "צ'אטים אחרונים"
        Command.RECENT_PREVIOUS -> "צ'אטים אחרונים, אחורה"
        Command.OPEN_CHAT_1, Command.OPEN_CHAT_2, Command.OPEN_CHAT_3, Command.OPEN_CHAT_4, Command.OPEN_CHAT_5,
        Command.OPEN_CHAT_6, Command.OPEN_CHAT_7, Command.OPEN_CHAT_8, Command.OPEN_CHAT_9,
        -> "צ'אט ${Command.openChat.indexOf(command) + 1} ברשימה"
        Command.TOGGLE_LIST -> "הצגה או הסתרה של רשימת הצ'אטים"
        Command.TOGGLE_SIDE -> "הצגה או הסתרה של האזור הצדדי"
        Command.SIDE_ACTIVITY -> "אזור צדדי: פעילות"
        Command.SIDE_FILES -> "אזור צדדי: קבצים"
        Command.SIDE_DETAILS -> "אזור צדדי: פרטים"
        Command.OPEN_IN_NEW_PANE -> "פתיחת צ'אט בחלונית חדשה"
        Command.CLOSE_PANE -> "סגירת החלונית"
        Command.FOCUS_NEXT_REGION -> "האזור הבא"
        Command.FOCUS_PREVIOUS_REGION -> "האזור הקודם"
        Command.STOP_ALL -> "עצירת כל הצ'אטים שעובדים"
        Command.SETTINGS -> "הגדרות"
        Command.KEY_MAP, Command.KEY_MAP_ALT -> "מפת המקלדת"
        Command.ZOOM_IN -> "הגדלה"
        Command.ZOOM_OUT -> "הקטנה"
        Command.ZOOM_RESET -> "איפוס הגודל"
        Command.QUIT -> "יציאה מ־Mike"
        Command.FOCUS_COMPOSER -> "מעבר לתיבת הכתיבה"
        Command.STOP_CHAT -> "עצירת הצ'אט הזה"
        Command.MODEL_MENU -> "מודל, מאמץ ומנוע"
        Command.PLAN_MODE -> "הפעלה או כיבוי של מצב תכנון"
        Command.ATTACH_FILES -> "צירוף קבצים"
        Command.FIND -> "חיפוש בצ'אט"
        Command.FIND_NEXT -> "ההתאמה הבאה"
        Command.FIND_PREVIOUS -> "ההתאמה הקודמת"
        Command.RENAME_CHAT -> "שינוי שם הצ'אט"
        Command.COPY_LAST_REPLY -> "העתקת התשובה האחרונה"
        Command.SEND -> "שליחה · הכוונה או תור"
        Command.SEND_OTHER -> "האפשרות השנייה, פעם אחת"
        Command.EDIT_LAST_QUEUED -> "עריכת ההודעה האחרונה בתור"
        Command.RECALL_LAST -> "שליפת ההודעה האחרונה שלך"
        Command.STOP_BY_ESCAPE -> "עצירה (תיבת כתיבה ריקה)"
        Command.SLASH_MENU -> "מיומנויות ופקודות"
        Command.SCROLL_TOP -> "תחילת הצ'אט"
        Command.SCROLL_LATEST -> "ההודעה האחרונה"
        Command.TOGGLE_GROUP -> "פתיחה או סגירה של קבוצה"
        Command.ALLOW -> "אישור"
        Command.DENY -> "דחייה"
        Command.ALLOW_FOR_CHAT -> "אישור לצ'אט הזה"
        Command.OPTION_1, Command.OPTION_2, Command.OPTION_3, Command.OPTION_4, Command.OPTION_5,
        Command.OPTION_6, Command.OPTION_7, Command.OPTION_8, Command.OPTION_9,
        -> "אפשרות ${Command.options.indexOf(command) + 1}"
        Command.OTHER_ANSWER -> "תשובה אחרת"
        Command.SKIP -> "דילוג"
        Command.CARD_BACK -> "חזרה לכתיבה"
        Command.LIST_UP -> "השורה הקודמת"
        Command.LIST_DOWN -> "השורה הבאה"
        Command.LIST_FIRST -> "השורה הראשונה"
        Command.LIST_LAST -> "השורה האחרונה"
        Command.LIST_OPEN -> "פתיחה"
        Command.LIST_OPEN_NEW_PANE -> "פתיחה בחלונית חדשה"
        Command.LIST_RENAME -> "שינוי שם"
        Command.LIST_PIN -> "הצמדה או שחרור"
        Command.LIST_MARK_UNREAD -> "סימון כלא נקרא"
        Command.LIST_DELETE -> "מחיקה"
        Command.LIST_MENU, Command.LIST_MENU_KEY -> "תפריט הקשר"
        Command.LIST_EXPAND -> "הצגת העוזרים"
        Command.LIST_COLLAPSE -> "הסתרת העוזרים"
    }
}
