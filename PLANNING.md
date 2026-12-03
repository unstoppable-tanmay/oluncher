# Planning: Personal Life-Audit & Activity Sync System

## Goal
Track daily phone activity (app usage duration, calls, and launcher events) and sync to a central personal server for cross-device life auditing and day planning alongside laptop activity.

## Constraints
- **No `AccessibilityService`**: Payment/banking apps block launch if any third-party AccessibilityService is enabled.

## Data Sources on Android (Safe for Payment Apps)
1. **App Usage & Screen Time**
   - API: `UsageStatsManager` (`android.permission.PACKAGE_USAGE_STATS` — *Usage Access* in System Settings).
   - Captures: foreground package name, start timestamp, total foreground duration per session/day.
2. **Calls (Optional)**
   - API: `CallLog.Calls` (`android.permission.READ_CALL_LOG`).
   - Captures: call timestamp, duration, type (incoming / outgoing / missed).
3. **URLs Visited**
   - **Limitation**: Android does not expose browser URLs to launchers without `AccessibilityService` or a local `VpnService` (which only sees DNS/SNI domains and conflicts with other VPNs).
   - **Recommended**: Capture URLs via a browser extension on laptop + mobile browser (e.g., Firefox), keeping the Android launcher free of VPN/Accessibility conflicts.

## Sync Architecture
- **Local Queue**: Store unsynced audit events locally (Room/SQLite or JSON queue).
- **Background Sync**: `WorkManager` `PeriodicWorkRequest` (e.g., every 1–6 hours when connected) posting batched JSON events to a configurable Server URL + Bearer API Key in Settings.
- **Permission Note**: Requires re-adding `android.permission.INTERNET` (behind an explicit user toggle, off by default).
