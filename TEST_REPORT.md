# SILA Universal – Test Report & Test Plan

## Status of this delivery (be aware)
| Item | Status |
|---|---|
| Source code complete for phases 1–8 | ✅ Written |
| Compiled into APK | ⏳ **Not yet** – the environment that wrote this code had no access to Google's Android SDK/Maven servers. The APK is built by the included GitHub Actions workflow (or Android Studio). |
| On-device tests below | ⏳ Pending – run them after installing the APK and fill the Result column. |
| Server logic test | ✅ `SilaSync.gs` run against an in-memory Sheets/Drive mock: ping, initial data, create, duplicate txn rejected (1 row only), update, conflict without overwrite, forced overwrite, photo upload + photo dedupe, soft delete, getChanges incl. deletes – 12/12 passed. |
| Static review | ✅ Done: API contract between `SyncEngine.kt` and `SilaSync.gs` cross-checked (action names, payload keys, result statuses), Room queries checked against entities, navigation routes checked. |

If the first GitHub build shows a compile error, copy the red error lines and send them back – they are usually one-line fixes.

## Setup for the test
- Project A: an Apps Script with `SilaSync.gs` + adapter, entity `inspections`, Sheet A, Folder A.
- Project B: a different Apps Script (different Sheet B / Folder B), same integration.
- Optional Project C: a plain Apps Script without integration (online-only check).

## Mandatory test cases
| # | Step | Expected | Result |
|---|---|---|---|
| 1 | Add URLs of A and B (Test URL each) | Both "SILA Sync API found"; two cards | |
| 2 | RUN A, back, RUN B | Each live dashboard opens inside the app | |
| 3 | Use dashboards (charts, tables, navigation, file upload) | Same as mobile Chrome | |
| 4 | Log in to each project (PIN mode, offline hub ▸ Login) | "Sync login: <user>" shown | |
| 5 | Enter a record online via the web form | Row appears in correct Sheet | |
| 6 | Turn on airplane mode | Chips show Offline; RUN opens offline hub | |
| 7 | Add 2 new records offline in A, 1 in B | "Pending" counts 2 and 1 | |
| 8 | Edit a cached record offline | Pending item "UPDATE" | |
| 9 | Capture photos in a photo field | "Photos n" chip | |
| 10 | Force-close and restart app | Pending records and photos still listed | |
| 11 | (same) | Data intact | |
| 12 | Turn internet on | Sync starts automatically (Syncing → Synced) | |
| 13 | Wait / open card | Pending becomes 0 | |
| 14 | Check Sheets | A's records only in Sheet A, B's only in Sheet B | |
| 15 | Check Drive | Photos in Folder A / Folder B, URLs in the photo column | |
| 16 | Toggle network during sync, re-sync | No duplicate rows (see `_SILA_SYNC_LOG` "duplicate") | |
| 17 | Menu ▸ Logout | Main menu; warning if pending; projects remain | |
| 18 | RUN A again | Opens; Google/PIN login asked again if used | |
| 19 | Remove B, re-add same URL | Sheet B/Drive B untouched; B works again | |
| 20 | Compare local lists of A and B | No mixing | |
| 21 | Conflict: edit record X offline; edit X on server; reconnect | Conflict shown with both versions; no overwrite until choice | |
| 22 | Delete offline record never synced | Removed locally, nothing sent | |
| 23 | Delete synced record offline | `_deleted = TRUE` in Sheet after sync | |
| 24 | Project C (no integration) | Works online; offline hub explains integration needed | |
