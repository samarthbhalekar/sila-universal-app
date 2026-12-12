# SILA Universal App

One Android APK that opens **any number of existing Google Apps Script Web Apps**, shows their real live dashboard in a WebView, and adds **offline data entry + automatic sync** for projects that include the SILA Sync API.

---

## 📱 APK kashi milvaychi (mobile varun, PC shivay)

1. **github.com** var free account banva (mobile browser madhe).
2. **New repository** → naav `sila-universal-app` → *Create*.
3. *Add file → Upload files* → ha ZIP extract karun **sagle files/folders** upload kara (`.github` folder sakat) → *Commit*.
4. Repository madhe **Actions** tab → "Build SILA Universal APK" → build complete hoil (~8–12 min, hirva ✔).
   - Build suru nasel tar *Run workflow* dabaa.
5. Build var click → khali **Artifacts** → `SILA-Universal-APK` download → ZIP ughda → `SILA-Universal-release.apk`.
6. Mobile var APK ughda → "Install unknown apps" parvangi dya → **Install**.

> Tip: ZIP upload karnyasathi mobile var "ZArchiver" sarkha app vaprun aadhi extract kara. `.github` folder disat nasel tar hidden files dakhva.

### Android Studio madhun (PC asel tar)
```
Open → SilaUniversalApp folder → wait for Gradle sync
Build ▸ Build App Bundle(s)/APK(s) ▸ Build APK(s)
```
Or command line: `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`

### Release signing (Play Store / permanent key)
Create a keystore once: `keytool -genkey -v -keystore sila.jks -keyalg RSA -keysize 2048 -validity 10000 -alias sila`
Add GitHub secrets: `SILA_KEYSTORE_BASE64` (`base64 -w0 sila.jks`), `SILA_KEYSTORE_PASSWORD`, `SILA_KEY_ALIAS`, `SILA_KEY_PASSWORD`.
Without them the release APK is signed with the CI debug key (installs fine, but updates need the same key — keep one key from the start).

---

## How it works

| Situation | What the app does |
|---|---|
| Online, RUN | Opens the real `/exec` URL in a secure WebView. Your HTML/CSS/JS, charts, forms, uploads and Sheets/Drive integration work as in Chrome. |
| Online, page saves via `SilaOffline.save()` | Calls your server directly (google.script.run). If the call fails with a network error, the record is queued on the phone instead. |
| Offline, RUN | Opens the project's **offline hub**: native forms generated from your schema, locally cached records, camera capture, pending queue. |
| Internet returns | `ConnectivityManager` callback → WorkManager job → photos uploaded to Drive → records pushed one by one with unique txnIds → server changes pulled → local DB updated. Also runs every 15 min and after restarts. |
| Same record edited offline and on server | Server rejects with **conflict** (version check). The app shows both versions; user chooses *Keep server* or *Use mine*. Nothing is silently overwritten. |
| Logout | Clears session tokens + WebView cookies/storage. Projects, pending records and photos are kept. |
| Remove project | Removes it from the launcher only. Your Apps Script, Sheets and Drive are untouched. |

### Important limits (honest)
- **WebView alone cannot make an Apps Script page work offline** – Google serves the page from its servers. Offline entry works only for forms declared in `SILA_CONFIG.entities` of a project that includes `SilaSync.gs`.
- **Google sign-in inside WebViews is often blocked by Google** ("This browser or app may not be secure"). Recommended: deploy Web Apps with *Execute as: Me* + *Access: Anyone*, and use `authMode: 'pin'` when data must be protected. The app shows an "Open in browser" option when a Google sign-in page appears. The app does **not** fake its user-agent to bypass this.
- Android may delay background sync (Doze/battery saver); it always runs when the app is opened.

---

## Integrating an existing Apps Script project (one-time, ~10 minutes)

1. Add **`apps-script/SilaSync.gs`** as a new script file.
2. Edit only the `SILA_CONFIG` block: point `getSpreadsheet()` / `getPhotoFolder()` at the Sheet/Folder config you already have, and list the forms (`entities`) with their tab name, ID column and fields.
3. Add the two hooks to `Code.gs`:
   ```js
   function doGet(e) {
     if (e && e.parameter && e.parameter.sila) return silaHandleGet(e);
     // ...existing code...
   }
   function doPost(e) { return silaHandlePost(e); }
   ```
4. Add **`apps-script/SilaOfflineAdapter.html`** as an HTML file and include it in your main page:
   `<?!= silaInclude('SilaOfflineAdapter'); ?>` (page must be served with `createTemplateFromFile(...).evaluate()`).
5. In forms that should work offline, call `SilaOffline.save(entity, data, {recordId, baseVersion})` instead of your direct `google.script.run.save...()`.
6. If other existing code writes rows directly, call `silaTouchRow(entity, id)` after the write (or install `silaOnEdit` as an *On edit* trigger) so version/conflict tracking stays correct.
7. **Deploy ▸ Manage deployments ▸ Edit ▸ New version** (Execute as Me, Access Anyone).
8. In the app: *Add Google Script* → *Test URL* should say "SILA Sync API found – offline mode available".

The script adds hidden meta columns (`_version, _updatedAt, _deleted, _txn, _device`) to each mapped tab and a hidden `_SILA_SYNC_LOG` tab used for duplicate prevention.

### Sync API contract
`POST <exec URL>` body `{"sila":1,"action":...,"token":...,"deviceId":...,"payload":{...}}`

| action | payload | returns |
|---|---|---|
| `authenticateUser` | `{username,pin}` | `{token,user,expiresAt}` |
| `getInitialData` | – | `{entities:[schema], records:{entity:[row]}, serverTime}` |
| `getChanges` | `{since}` | `{records, serverTime}` |
| `syncPendingRecords` | `{ops:[{txnId,op,entity,recordId,baseVersion,force,data}]}` | `{results:[{txnId,status:applied/duplicate/conflict/error,version,record}]}` |
| `uploadPhoto` | `{txnId,entity,recordId,field,mimeType,fileName,base64}` | `{fileId,url}` |
| `acknowledgeSync` | `{txnIds}` | `{acknowledged}` |
| `checkConflicts` | `{items:[{entity,recordId,baseVersion}]}` | `{conflicts}` |
`GET <exec URL>?sila=ping` → `{sila:true,version}`. `createRecord/updateRecord/deleteRecord` are also callable from `google.script.run`.

---

## Source layout
```
app/src/main/java/com/sila/universal/
  SilaApp.kt              DI container, connectivity monitor, periodic sync
  MainActivity.kt         Navigation, logout/session helpers
  data/                   Room entities/DAOs, repositories, encrypted SecureStore
  net/                    ConnectivityMonitor, SilaApiClient (OkHttp, HTTPS only)
  sync/                   SyncEngine (push/pull, photos, conflicts, retry), SyncWorker (WorkManager)
  web/                    ProjectWebScreen (WebView), NativeBridge (origin-restricted JS bridge)
  ui/                     Home, Add/Edit, Offline hub, Entity list, Dynamic form, CameraX, Settings
apps-script/              SilaSync.gs + SilaOfflineAdapter.html
.github/workflows/        Cloud APK build
```

## Security summary
HTTPS-only (network security config + URL validation) · WebView: no file/content access, no mixed content, no popups, navigation limited to Google Apps Script hosts (others open outside) · JS bridge via `addWebMessageListener` restricted to `script.google.com` / `*.googleusercontent.com`, scoped to one project, never returns tokens · Session tokens in `EncryptedSharedPreferences` (Android Keystore) · Backups disabled · Project data separated by `projectId` in every query.
