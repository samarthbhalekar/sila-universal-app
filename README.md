# SAM – Central Script

*(formerly Central Project Hub – same app, same package `com.sila.centralhub`, same signing key, so it updates in place and keeps all projects and data.)*

Native Android app (Kotlin · Jetpack Compose · WebView · Room · WorkManager) that opens all your
Google Apps Script dashboards in one place – full screen, with their own logins – plus an offline
data-entry and auto-sync framework.

## Download
Latest APK: **[Releases](../../releases/latest)** → `SAM-Central-Script.apk`
Android 8.0+ (built for Android 14 / Motorola Edge 50 Pro). Every build is compiled, tested and
published automatically by GitHub Actions (`.github/workflows/build-apk.yml`).

## Install
1. Open the APK link on the phone → download → tap the file.
2. Allow "Install unknown apps" for Chrome/WhatsApp when asked → **Install**.
3. If Play Protect warns, choose **Install anyway** (the app is not from the Play Store).
4. Later versions install over the old one and keep your projects (same signing key).

## First use
1. Open **SAM** – the main menu opens directly (no app login).
2. **Add New Project** → name, Apps Script `/exec` URL, optional description, icon, colour → **Save**.
3. Tap the project card → the dashboard opens full screen. Use its own login as usual.
   Toolbar: **Back** (page history) · **Home** (main menu) · **Refresh** · **Full screen**.
4. File upload / camera, and PDF / Excel downloads (saved to *Downloads*) work inside the dashboard.

## Download Management (per project)
Every file downloaded from a dashboard (PDF, Excel, CSV… via blob/data links, direct links or Drive/Docs
export links) is saved in app-managed storage for **that project only** and listed under the dashboard's
⬇ **Downloads** button (also *Download history* in the project card menu): S.No, file name, date, time,
type, size. Actions: Open, **Rename** (renames the stored file; extension kept), **Download again** (fresh
copy into the phone's Downloads folder), Share, **Delete** (with confirmation; removes the stored file and
the entry). History survives app restarts and updates. Google Sheets / Drive are never changed by these
actions – Drive-side history would need an Apps Script change.

## Print View → Print Preview + printer selection
Android WebView has no print dialog of its own, so the app catches a dashboard's `window.print()` and
"Print View" pop-ups (`window.open('')` + `document.write`) and shows an in-app **Print Preview**: full
report with its own styles, charts captured as images, page size (A4/A3/A5/Letter/Legal), portrait /
landscape, zoom, page navigation, Cancel. **Select printer & Print** opens Android's native print framework,
which lists the printers this phone can use: Wi-Fi/network printers (built-in Default Print Service /
Mopria), Bluetooth or USB printers through their maker's print-service app, and Save as PDF. The app does not
invent printer lists. In desktop/mobile Chrome the dashboards keep using the browser's own print dialog.

## Offline data entry – what needs integration
| Project type | Online dashboard | Offline entry + auto sync |
|---|---|---|
| Any Apps Script Web App URL | ✅ works as-is | ❌ not possible – the page lives on Google's servers |
| Script with `apps-script/SilaSync.gs` + `SilaOfflineAdapter.html` | ✅ | ✅ native offline forms, photos, queue, auto sync |

Cards show **Online only** or **Offline-ready**. To make a project offline-ready, add the two files
from `apps-script/`, edit `SILA_CONFIG` (sheet tabs, ID column, fields, photo folder), add the
`doGet`/`doPost` hooks and redeploy (*Execute as: Me*, *Access: Anyone*). Details are in the header
of `SilaSync.gs`.

Sync behaviour: records and photos are stored in Room (survive restarts) with unique transaction IDs;
sync starts immediately when internet returns or after a save, plus WorkManager every 15 min.
Duplicates are prevented server-side by txnId; version conflicts are never overwritten silently –
the user chooses *Keep server* or *Use mine*. Status: Pending / Syncing / Synced / Failed, with Retry.

## Google sign-in note
Google blocks its own account sign-in page inside embedded WebViews on many devices. Dashboards
that use their **own** login (deployed with access *Anyone*) work fully. If a dashboard needs a
Google-account sign-in and Google blocks it, use the **Open in Chrome** button. The app does not
fake a browser to get around Google's rule.

## Tests (run on every build)
- `app/src/test` (Robolectric, JVM): offline queue, coalescing, photo-before-record upload, lost
  acknowledgement without duplicates, conflict handling, soft delete, retry, project isolation,
  restart persistence, Room migration v1→v2, URL validation, main menu without login,
  add / edit / delete project and counter.
- `app/src/androidTest` (Android 14 emulator): installs the APK, opens a dashboard and checks the
  WebView fills the screen, Home returns to the main menu; a page using blob PDF download + Print View
  goes through the real hooks into Download History and Print Preview; Print opens Android's printer dialog.
- JVM: download history per project, unique names, rename/delete, restart persistence, project removal,
  migration v2→v3, print preview page setup.

## Signing
Debug and default release builds use the fixed key in `keystore/debug.keystore` so updates install
over each other. For a private release key add repository secrets `SILA_KEYSTORE_BASE64`,
`SILA_KEYSTORE_PASSWORD`, `SILA_KEY_ALIAS`, `SILA_KEY_PASSWORD` (switching keys requires one uninstall).

## Build locally
Android Studio → Open → wait for Gradle sync → Run. Or `./gradlew testDebugUnitTest assembleDebug`.

## Branding
App name **SAM**, full name **SAM – Central Script**. Icon and in-app logo are made from the supplied SAM logo (red tile, white lettering), and the app theme uses the same red/white colours (light by default, dark optional). Logo files: `app/src/main/res/drawable-nodpi/sam_logo.png` (in-app) and
`ic_launcher_foreground.png` + `ic_launcher_background.png` (adaptive launcher icon, artwork kept inside the centre 66%). Replace both with the official logo and push –
GitHub Actions rebuilds the APK.
