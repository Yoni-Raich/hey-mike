# Chart: Hey Mike

Written by the unslop-anything review on 2026-12-03. The source for brand and
"keep" decisions is the owner's UI blueprint
(`Hey Mike Design/Rebuild UI Blueprint/HEY-MIKE-UI-BLUEPRINT.md`, §2 Visual DNA)
and the owner's feedback in the rebuild chat.

## Stack

Kotlin, Jetpack Compose, Material 3. One theme: `AgentDarkColors` in
`app/src/main/java/dev/androidagent/app/ui/AndroidAgentScreen.kt`.
`surfaceContainer*` roles are unset, so Material falls back to its own
purple-gray (#1D1B20) wherever a component reads them.

## Platforms

Android phone, dark only (no light theme exists or is planned).
A desktop host for the same chat is planned; not reviewed yet.

## Top tasks

1. Chat with Mike and watch a run (orb, card, stop).
2. Check whether a run can happen: quota, phone control, connection.
3. Change what Mike may do (settings hub, rules, abilities).

## Users

The owner and family members on their own phones. Hebrew and English.
Used one-handed, often in passing (power-button launch).

## Brand

Keep these. They are Mike, not defaults:

- Black #000000 chat canvas.
- The dot AgentOrb (and its states).
- Mint #83D9CA as the one accent.
- The composer geometry and its chips.
- The left device rail beside the chat library.
- Serif headings in New chat and Library.
- Voice mode visuals.

## Accepted

- Drawer and left rail navigation (detector `drawer-nav`). The owner objected
  when the rail was removed.
- Status dots that carry a real state: connection, run, attention, automation.
- `"sparkle"` as an icon name agents may request in panels
  (`PanelActionTiles.kt`). It is agent vocabulary, not decoration.

## Off limits

- No outlined or filled default buttons where a quiet icon hint works.
- No default-looking search fields or pickers.
- Questions go inline in the chat, not in cards.

## Visits

See `visits/`.
