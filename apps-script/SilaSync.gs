/**
 * ============================================================================
 *  SILA SYNC API  v1.0  –  add this file to EACH existing Apps Script project
 * ============================================================================
 *  Gives the SILA Universal Android app a safe, idempotent sync API:
 *    ping · authenticateUser · getInitialData · getChanges · createRecord
 *    updateRecord · deleteRecord · uploadPhoto · syncPendingRecords
 *    acknowledgeSync · checkConflicts
 *
 *  Your existing UI, Code.gs, Sheets and Drive folders stay as they are.
 *
 *  REQUIRED one-line hooks in your existing Code.gs:
 *
 *    function doGet(e) {
 *      if (e && e.parameter && e.parameter.sila) return silaHandleGet(e);   // <-- add
 *      ... your existing doGet code ...
 *    }
 *
 *    function doPost(e) { return silaHandlePost(e); }                       // <-- add (or route inside your doPost)
 *
 *  Deploy:  Deploy ▸ Manage deployments ▸ Web app
 *           Execute as: Me    ·    Who has access: Anyone
 *  (Background sync from the phone cannot perform an interactive Google sign-in,
 *   so use authMode 'pin' below if the data must be protected.)
 * ============================================================================
 */

/* ----------------------------- PROJECT CONFIG ----------------------------- */
/* Edit ONLY this block per project. Re-use the Sheet/Folder settings you already have. */
var SILA_CONFIG = {
  /** 'none' = anyone with the URL may sync (same as your public Web App).
   *  'pin'  = phone must log in with a username + PIN checked by silaCheckUser_(). */
  authMode: 'none',
  tokenDays: 30,

  /** Return the spreadsheet your app already uses. */
  getSpreadsheet: function () {
    var id = PropertiesService.getScriptProperties().getProperty('SHEET_ID'); // or your existing config
    return id ? SpreadsheetApp.openById(id) : SpreadsheetApp.getActiveSpreadsheet();
  },

  /** Return the Drive folder your app already uses for photos. */
  getPhotoFolder: function (entity, recordId) {
    var id = PropertiesService.getScriptProperties().getProperty('PHOTO_FOLDER_ID'); // or your existing config
    return id ? DriveApp.getFolderById(id) : DriveApp.getRootFolder();
  },

  /** Map each offline-capable form to a sheet tab. Field types:
   *  text, textarea, number, date, select (with options), checkbox, email, tel, photo */
  entities: {
    inspections: {
      label: 'Inspections',
      sheet: 'Inspections',          // existing tab name
      idColumn: 'ID',                // existing unique-ID column (created if missing)
      hardDelete: false,             // false = soft delete (_deleted = TRUE)
      fields: [
        { name: 'Site',     label: 'Site',      type: 'text',   required: true },
        { name: 'Date',     label: 'Date',      type: 'date',   required: true },
        { name: 'Status',   label: 'Status',    type: 'select', options: ['OK', 'Issue', 'Critical'] },
        { name: 'Remarks',  label: 'Remarks',   type: 'textarea' },
        { name: 'Photo',    label: 'Photo',     type: 'photo' }
      ]
    }
  }
};

/** Used only when authMode = 'pin'. Replace with your own user sheet lookup. */
function silaCheckUser_(username, pin) {
  var sh = SILA_CONFIG.getSpreadsheet().getSheetByName('Users'); // columns: Username | PIN | Active
  if (!sh) return null;
  var rows = sh.getDataRange().getValues();
  for (var i = 1; i < rows.length; i++) {
    if (String(rows[i][0]).trim().toLowerCase() === String(username).trim().toLowerCase() &&
        String(rows[i][1]) === String(pin) && rows[i][2] !== false) {
      return { user: String(rows[i][0]) };
    }
  }
  return null;
}
/* --------------------------- END OF PROJECT CONFIG ------------------------ */


var SILA_VERSION = '1.0';
var SILA_META = ['_version', '_updatedAt', '_deleted', '_txn', '_device'];
var SILA_LOG_SHEET = '_SILA_SYNC_LOG';

/* ============================== HTTP ENTRY POINTS ========================= */

function silaHandleGet(e) {
  if (e.parameter.sila === 'ping') {
    return silaJson_({ ok: true, sila: true, version: SILA_VERSION, authMode: SILA_CONFIG.authMode,
                       entities: Object.keys(SILA_CONFIG.entities) });
  }
  return silaJson_({ ok: false, error: 'Unknown request' });
}

function silaHandlePost(e) {
  var req;
  try { req = JSON.parse(e.postData.contents); } catch (err) { return silaJson_({ ok: false, error: 'Invalid JSON' }); }
  if (!req || req.sila !== 1) return silaJson_({ ok: false, error: 'Not a SILA request' });
  try {
    var p = req.payload || {};
    var device = String(req.deviceId || '');
    if (req.action === 'ping') return silaJson_({ ok: true, sila: true, version: SILA_VERSION });
    if (req.action === 'authenticateUser') return silaJson_(authenticateUser(p.username, p.pin));
    var session = silaRequireAuth_(req.token);
    var out;
    switch (req.action) {
      case 'getInitialData':     out = getInitialData(); break;
      case 'getChanges':         out = getChanges(Number(p.since) || 0); break;
      case 'syncPendingRecords': out = syncPendingRecords(p.ops || [], device, session); break;
      case 'uploadPhoto':        out = uploadPhoto(p, device); break;
      case 'acknowledgeSync':    out = acknowledgeSync(p.txnIds || []); break;
      case 'checkConflicts':     out = checkConflicts(p.items || []); break;
      default: return silaJson_({ ok: false, error: 'Unknown action ' + req.action });
    }
    out.ok = true;
    return silaJson_(out);
  } catch (err) {
    return silaJson_({ ok: false, error: String(err && err.message || err), code: err && err.code || '' });
  }
}

function silaJson_(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

function silaError_(msg, code) { var e = new Error(msg); e.code = code || ''; return e; }

/* ================================== AUTH =================================== */

function authenticateUser(username, pin) {
  if (SILA_CONFIG.authMode === 'none') return { ok: true, token: 'open', user: username || '' };
  var u = silaCheckUser_(username, pin);
  if (!u) return { ok: false, error: 'Invalid username or PIN', code: 'AUTH' };
  var token = Utilities.getUuid() + Utilities.getUuid().replace(/-/g, '');
  var exp = Date.now() + SILA_CONFIG.tokenDays * 86400000;
  PropertiesService.getScriptProperties().setProperty('silatok_' + token, JSON.stringify({ user: u.user, exp: exp }));
  return { ok: true, token: token, user: u.user, expiresAt: exp };
}

function silaRequireAuth_(token) {
  if (SILA_CONFIG.authMode === 'none') return { user: '' };
  if (!token) throw silaError_('Login required', 'AUTH');
  var raw = PropertiesService.getScriptProperties().getProperty('silatok_' + token);
  if (!raw) throw silaError_('Session expired – login again', 'AUTH');
  var s = JSON.parse(raw);
  if (s.exp < Date.now()) {
    PropertiesService.getScriptProperties().deleteProperty('silatok_' + token);
    throw silaError_('Session expired – login again', 'AUTH');
  }
  return s;
}

/** Sign out a token (call from your web app's logout if you use pin mode). */
function silaLogout(token) {
  if (token) PropertiesService.getScriptProperties().deleteProperty('silatok_' + token);
  return { ok: true };
}

/* ================================== READ ================================== */

function getInitialData() {
  var entities = [], records = {};
  Object.keys(SILA_CONFIG.entities).forEach(function (name) {
    var cfg = SILA_CONFIG.entities[name];
    entities.push({ name: name, label: cfg.label || name, idField: cfg.idColumn, fields: cfg.fields });
    var t = silaTable_(name);
    records[name] = t.rows.filter(function (r) { return !r.deleted; }).slice(-500);
  });
  return { entities: entities, records: records, serverTime: Date.now() };
}

function getChanges(since) {
  var records = {};
  Object.keys(SILA_CONFIG.entities).forEach(function (name) {
    records[name] = silaTable_(name).rows.filter(function (r) { return r.updatedAt > since; });
  });
  return { records: records, serverTime: Date.now() };
}

/* ================================== WRITE ================================= */

function syncPendingRecords(ops, device, session) {
  var lock = LockService.getScriptLock();
  if (!lock.tryLock(25000)) throw silaError_('Server busy, retry', 'BUSY');
  try {
    var results = ops.map(function (op) {
      try { return silaApplyOp_(op, device, session); }
      catch (err) { return { txnId: op.txnId, status: 'error', message: String(err.message || err) }; }
    });
    SpreadsheetApp.flush();
    return { results: results, serverTime: Date.now() };
  } finally {
    lock.releaseLock();
  }
}

function createRecord(entity, data, txnId, device) {
  return syncPendingRecords([{ txnId: txnId || Utilities.getUuid(), op: 'create', entity: entity,
    recordId: data && data.id || ('R-' + Utilities.getUuid()), data: data, baseVersion: 0 }], device || 'web', {}).results[0];
}
function updateRecord(entity, recordId, data, baseVersion, txnId, device) {
  return syncPendingRecords([{ txnId: txnId || Utilities.getUuid(), op: 'update', entity: entity,
    recordId: recordId, data: data, baseVersion: baseVersion }], device || 'web', {}).results[0];
}
function deleteRecord(entity, recordId, baseVersion, txnId, device) {
  return syncPendingRecords([{ txnId: txnId || Utilities.getUuid(), op: 'delete', entity: entity,
    recordId: recordId, baseVersion: baseVersion }], device || 'web', {}).results[0];
}

function silaApplyOp_(op, device, session) {
  if (!op.txnId) throw new Error('txnId missing');
  var prev = silaFindTxn_(op.txnId);
  if (prev) { prev.status = 'duplicate'; return prev; }                       // idempotency

  var cfg = SILA_CONFIG.entities[op.entity];
  if (!cfg) throw new Error('Unknown form/entity: ' + op.entity);
  var t = silaTable_(op.entity);
  var row = silaFindRow_(t, op.recordId);
  var now = Date.now();
  var result;

  if (op.op === 'create') {
    if (row) {
      if (row.txn === op.txnId) result = silaOk_(op, row);
      else return { txnId: op.txnId, status: 'conflict', recordId: op.recordId, record: row, message: 'ID already exists on server' };
    } else {
      var values = t.headers.map(function (h) {
        if (h === cfg.idColumn) return op.recordId;
        if (h === '_version') return 1;
        if (h === '_updatedAt') return now;
        if (h === '_deleted') return false;
        if (h === '_txn') return op.txnId;
        if (h === '_device') return device;
        return op.data && op.data.hasOwnProperty(h) ? op.data[h] : '';
      });
      t.sheet.appendRow(values);
      result = silaOk_(op, silaFindRow_(silaTable_(op.entity), op.recordId));
    }
  } else if (op.op === 'update' || op.op === 'delete') {
    if (!row) {
      if (op.op === 'delete') result = { txnId: op.txnId, status: 'applied', recordId: op.recordId, version: 0 };
      else return { txnId: op.txnId, status: 'error', recordId: op.recordId, message: 'Record not found on server' };
    } else if (!op.force && Number(op.baseVersion) !== row.version) {
      // Never silently overwrite newer server data.
      return { txnId: op.txnId, status: 'conflict', recordId: op.recordId, record: row,
               message: 'Changed on server (server v' + row.version + ', yours based on v' + op.baseVersion + ')' };
    } else if (op.op === 'delete' && cfg.hardDelete) {
      t.sheet.deleteRow(row.rowIndex);
      result = { txnId: op.txnId, status: 'applied', recordId: op.recordId, version: row.version + 1 };
    } else {
      var rowVals = t.sheet.getRange(row.rowIndex, 1, 1, t.headers.length).getValues()[0];
      t.headers.forEach(function (h, i) {
        if (h === '_version') rowVals[i] = row.version + 1;
        else if (h === '_updatedAt') rowVals[i] = now;
        else if (h === '_txn') rowVals[i] = op.txnId;
        else if (h === '_device') rowVals[i] = device;
        else if (h === '_deleted') rowVals[i] = op.op === 'delete' ? true : rowVals[i];
        else if (h !== cfg.idColumn && op.op === 'update' && op.data && op.data.hasOwnProperty(h)) rowVals[i] = op.data[h];
      });
      t.sheet.getRange(row.rowIndex, 1, 1, t.headers.length).setValues([rowVals]);
      result = silaOk_(op, silaFindRow_(silaTable_(op.entity), op.recordId));
    }
  } else {
    throw new Error('Unknown op ' + op.op);
  }
  silaLogTxn_(op, device, result, session);
  return result;
}

function silaOk_(op, row) {
  return { txnId: op.txnId, status: 'applied', recordId: op.recordId, version: row ? row.version : 0, record: row };
}

/* ================================= PHOTOS ================================= */

function uploadPhoto(p, device) {
  if (!p.txnId || !p.base64) throw new Error('Photo payload incomplete');
  var lock = LockService.getScriptLock();
  if (!lock.tryLock(25000)) throw silaError_('Server busy, retry', 'BUSY');
  try {
    var prev = silaFindTxn_(p.txnId);
    if (prev) return prev;                                                    // already uploaded
    var folder = SILA_CONFIG.getPhotoFolder(p.entity, p.recordId);
    var blob = Utilities.newBlob(Utilities.base64Decode(p.base64), p.mimeType || 'image/jpeg',
                                 String(p.fileName || (p.txnId + '.jpg')).replace(/[^\w.\-]/g, '_'));
    var file = folder.createFile(blob);
    var res = { txnId: p.txnId, status: 'applied', fileId: file.getId(), url: file.getUrl() };
    silaLogTxn_({ txnId: p.txnId, op: 'photo', entity: p.entity, recordId: p.recordId }, device, res, {});
    return res;
  } finally {
    lock.releaseLock();
  }
}

/* ============================== ACK / CONFLICTS =========================== */

/** Lets the client confirm which txnIds the server has (used after a lost response). */
function acknowledgeSync(txnIds) {
  var acked = {};
  txnIds.forEach(function (id) { var r = silaFindTxn_(id); if (r) acked[id] = r; });
  return { acknowledged: acked };
}

/** items: [{entity, recordId, baseVersion}] → which ones changed on the server. */
function checkConflicts(items) {
  return {
    conflicts: items.map(function (it) {
      var row = silaFindRow_(silaTable_(it.entity), it.recordId);
      return { recordId: it.recordId, conflict: !!row && row.version !== Number(it.baseVersion), record: row };
    }).filter(function (c) { return c.conflict; })
  };
}

/* =========================== google.script.run API ======================== */
/* Called by SilaOfflineAdapter.html when the page is online.                 */

function silaGetFormSchema() {
  return Object.keys(SILA_CONFIG.entities).map(function (n) {
    var c = SILA_CONFIG.entities[n];
    return { name: n, label: c.label || n, idField: c.idColumn, fields: c.fields };
  });
}
function silaGetRecords(entity) { return silaTable_(entity).rows.filter(function (r) { return !r.deleted; }); }
function silaSaveRecord(entity, recordId, data, baseVersion, txnId) {
  return recordId && Number(baseVersion) > 0
    ? updateRecord(entity, recordId, data, baseVersion, txnId, 'web')
    : createRecord(entity, Object.assign({}, data, { id: recordId || undefined }), txnId, 'web');
}
function silaDeleteRecord(entity, recordId, baseVersion, txnId) { return deleteRecord(entity, recordId, baseVersion, txnId, 'web'); }
function silaAuthenticate(username, pin) { return authenticateUser(username, pin); }

/**
 * If your EXISTING save functions write rows directly, call this after each write so the
 * app sees the change and conflict detection stays correct:  silaTouchRow('inspections', id)
 */
function silaTouchRow(entity, recordId) {
  var t = silaTable_(entity), row = silaFindRow_(t, recordId);
  if (!row) return;
  var vi = t.headers.indexOf('_version'), ui = t.headers.indexOf('_updatedAt');
  t.sheet.getRange(row.rowIndex, vi + 1).setValue(row.version + 1);
  t.sheet.getRange(row.rowIndex, ui + 1).setValue(Date.now());
}

/** Optional installable onEdit trigger: bumps the version when someone edits the sheet by hand. */
function silaOnEdit(e) {
  var sh = e.range.getSheet();
  var name = Object.keys(SILA_CONFIG.entities).filter(function (n) { return SILA_CONFIG.entities[n].sheet === sh.getName(); })[0];
  if (!name || e.range.getRow() < 2) return;
  var headers = sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0];
  var vi = headers.indexOf('_version'), ui = headers.indexOf('_updatedAt');
  if (vi < 0 || ui < 0) return;
  for (var r = e.range.getRow(); r < e.range.getRow() + e.range.getNumRows(); r++) {
    var v = Number(sh.getRange(r, vi + 1).getValue()) || 0;
    sh.getRange(r, vi + 1).setValue(v + 1);
    sh.getRange(r, ui + 1).setValue(Date.now());
  }
}

/* ================================ HELPERS ================================= */

/** Reads a tab, adding the ID + meta columns if they are missing. */
function silaTable_(entity) {
  var cfg = SILA_CONFIG.entities[entity];
  if (!cfg) throw new Error('Unknown form/entity: ' + entity);
  var ss = SILA_CONFIG.getSpreadsheet();
  var sh = ss.getSheetByName(cfg.sheet) || ss.insertSheet(cfg.sheet);
  var lastCol = Math.max(sh.getLastColumn(), 1);
  var headers = sh.getLastRow() > 0 ? sh.getRange(1, 1, 1, lastCol).getValues()[0].map(String) : [];
  var needed = [cfg.idColumn].concat(cfg.fields.map(function (f) { return f.name; })).concat(SILA_META);
  var added = false;
  needed.forEach(function (h) { if (headers.indexOf(h) < 0) { headers.push(h); added = true; } });
  if (added) sh.getRange(1, 1, 1, headers.length).setValues([headers]);

  var idIdx = headers.indexOf(cfg.idColumn);
  var values = sh.getLastRow() > 1 ? sh.getRange(2, 1, sh.getLastRow() - 1, headers.length).getValues() : [];
  var tz = Session.getScriptTimeZone();
  var rows = [];
  values.forEach(function (v, i) {
    var id = String(v[idIdx] || '');
    if (!id) return;
    var data = {};
    headers.forEach(function (h, j) {
      if (SILA_META.indexOf(h) >= 0 || h === '') return;
      var x = v[j];
      data[h] = x instanceof Date ? Utilities.formatDate(x, tz, "yyyy-MM-dd") : x;
    });
    rows.push({
      id: id, rowIndex: i + 2, data: data,
      version: Number(v[headers.indexOf('_version')]) || 1,
      updatedAt: Number(v[headers.indexOf('_updatedAt')]) || 0,
      deleted: v[headers.indexOf('_deleted')] === true || v[headers.indexOf('_deleted')] === 'TRUE',
      txn: String(v[headers.indexOf('_txn')] || '')
    });
  });
  return { sheet: sh, headers: headers, rows: rows };
}

function silaFindRow_(t, id) {
  for (var i = 0; i < t.rows.length; i++) if (t.rows[i].id === String(id)) return t.rows[i];
  return null;
}

function silaLogSheet_() {
  var ss = SILA_CONFIG.getSpreadsheet();
  var sh = ss.getSheetByName(SILA_LOG_SHEET);
  if (!sh) {
    sh = ss.insertSheet(SILA_LOG_SHEET);
    sh.appendRow(['txnId', 'at', 'op', 'entity', 'recordId', 'status', 'device', 'user', 'result']);
    sh.hideSheet();
  }
  return sh;
}

function silaFindTxn_(txnId) {
  var cache = CacheService.getScriptCache();
  var c = cache.get('silatx_' + txnId);
  if (c) return JSON.parse(c);
  var sh = silaLogSheet_();
  var hit = sh.getRange('A:A').createTextFinder(txnId).matchEntireCell(true).findNext();
  if (!hit) return null;
  var res = sh.getRange(hit.getRow(), 9).getValue();
  try { return JSON.parse(res); } catch (e) { return { txnId: txnId, status: 'applied' }; }
}

function silaLogTxn_(op, device, result, session) {
  var slim = JSON.parse(JSON.stringify(result));
  delete slim.record; // keep the log small; the record is re-read on demand
  silaLogSheet_().appendRow([op.txnId, new Date(), op.op, op.entity, op.recordId, result.status, device,
                             (session && session.user) || '', JSON.stringify(slim)]);
  try { CacheService.getScriptCache().put('silatx_' + op.txnId, JSON.stringify(slim), 21600); } catch (e) {}
}

/** HTML include helper:  <?!= silaInclude('SilaOfflineAdapter'); ?> */
function silaInclude(name) { return HtmlService.createHtmlOutputFromFile(name).getContent(); }
