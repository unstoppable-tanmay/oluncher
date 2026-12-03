# Future Enhancements

Planned features and improvements for this Olauncher CF fork, aligned with a minimal, privacy-first, no-network-permission design.

## 1. Mindful App Delay ("Pause Before Opening")
- **Goal**: Reduce impulsive app opens by adding a brief, calm pause before launching selected distracting apps.
- **Details**:
  - Allow users to pick specific apps in Settings that should have a launch delay (e.g., 2s, 3s, 5s).
  - Show a minimal full-screen or dialog prompt with a countdown/breathing indicator and "Open anyway" / "Cancel" actions.
  - Optionally track daily open counts locally in `Prefs` (no network/analytics).

## 2. Fuzzy Search in App Drawer
- **Goal**: Make finding apps faster even with typos, initials, or partial characters.
- **Details**:
  - Support subsequence / initials matching (e.g., `yt` -> `YouTube`, `gm` -> `Gmail`, `gpy` -> `GPay`).
  - Rank search results by match quality:
    1. Exact match
    2. Prefix match
    3. Word-boundary / initials match
    4. Fuzzy / substring match
  - Keep single-character exact matches (e.g., `X`) prioritized at the top.

## 3. Widget Support
- **Goal**: Allow minimal, optional Android home screen widget hosting without cluttering the launcher.
- **Details**:
  - Integrate `AppWidgetHost` / `AppWidgetManager` in `HomeFragment` (or a dedicated swipeable/collapsible widget page so the main home screen stays clean).
  - Support adding, resizing, and removing widgets via Settings or long-press.
  - Handle `BIND_APPWIDGET` permission flow gracefully.
