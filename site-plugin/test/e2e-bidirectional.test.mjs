import assert from 'node:assert/strict';
import { trainingRoot } from '../scripts/training-root.mjs';
import { readFileSync } from 'node:fs';
import { runNative } from './native/run.mjs';
import { join, resolve } from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { test } from 'node:test';
import { fileURLToPath, pathToFileURL } from 'node:url';
import vm from 'node:vm';

const here = fileURLToPath(new URL('.', import.meta.url));
const distUnified = resolve(here, '..', 'dist-unified');
const gangjiHealthHubJs = join(trainingRoot(), 'android/src/main/assets/health-hub.js');

function createMockD1(sqlFiles) {
  const sqlite = new DatabaseSync(':memory:');
  for (const sqlPath of sqlFiles) {
    const raw = readFileSync(sqlPath, 'utf8');
    for (const stmt of raw.split('--> statement-breakpoint')) {
      const trimmed = stmt.trim();
      if (trimmed) sqlite.exec(trimmed);
    }
  }
  const wrapStmt = (sql, params = []) => ({
    bind(...args) {
      return wrapStmt(sql, args.map(v => (v instanceof ArrayBuffer ? new Uint8Array(v) : v)));
    },
    async first() {
      const row = sqlite.prepare(sql).get(...params);
      return row ?? null;
    },
    async all() {
      return { results: sqlite.prepare(sql).all(...params) };
    },
    async run() {
      const res = sqlite.prepare(sql).run(...params);
      return { meta: { changes: Number(res.changes || 0) } };
    },
  });
  return {
    prepare(sql) {
      return wrapStmt(sql);
    },
    async batch(stmts) {
      sqlite.exec('BEGIN');
      try {
        const out = [];
        for (const s of stmts) out.push(await s.all());
        sqlite.exec('COMMIT');
        return out;
      } catch (e) {
        sqlite.exec('ROLLBACK');
        throw e;
      }
    },
  };
}

async function gzipJson(obj) {
  const stream = new Blob([JSON.stringify(obj)]).stream().pipeThrough(new CompressionStream('gzip'));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

/**
 * Mirrors `com.laiyingde.training.HealthHub.Query.extract` from LaiYingDe Android
 * byte-for-byte so we verify the live wire response from `/hub/v1/health/export`.
 */
function simulateGangjiJavaExtract(response, from, to, start, end) {
  const days = Array.isArray(response?.days) ? response.days : null;
  if (!days) return {};
  const samples = new Map();
  const rates = new Map();
  const out = {};
  for (const day of days) {
    if (!day) continue;
    const date = String(day.date || '');
    if (date < from || date > to) continue;
    if (end > 0) {
      const rows = day.heartRate?.samples;
      if (!Array.isArray(rows)) continue;
      for (const row of rows) {
        if (!Array.isArray(row)) continue;
        const ts = Number(row[0]);
        const bpm = Number(row[1]);
        if (ts >= start && ts <= end && bpm >= 25 && bpm <= 240) samples.set(ts, bpm);
      }
    } else {
      const rate = Number(day.restingHeartRateBpm || 0);
      if (rate >= 25 && rate <= 240) rates.set(date, rate);
      if (date !== to) continue;
      out.day = date;
      const minutes = Number(day.sleep?.totalMinutes || 0);
      if (minutes > 0 && minutes <= 1440) out.minutes = minutes;
      const kg = Number(day.weightKg || 0);
      if (kg >= 15 && kg <= 500) out.kg = Math.round(kg * 10) / 10;
    }
  }
  if (end > 0) {
    out.samples = [...samples.entries()].sort((a, b) => a[0] - b[0]);
    out.sport = false;
  } else if (rates.has(to)) {
    const today = rates.get(to);
    out.rhr = today;
    if (rates.size > 1) {
      const avg = [...rates.values()].reduce((a, b) => a + b, 0) / rates.size;
      out.delta = Math.round(today - avg);
    }
  }
  return out;
}

test('3-End Bidirectional E2E: Health Hub <-> Super Unified Site <-> Laiyingde v2 <-> ChatGPT MCP', async () => {
  const db = createMockD1([
    join(distUnified, 'drizzle', '0000_sync.sql'),
    join(distUnified, 'drizzle', '0001_changes.sql'),
    join(distUnified, 'drizzle', '0002_delivery.sql'),
    join(distUnified, 'drizzle', '0003_health_hub.sql'),
  ]);
  const worker = (await import(pathToFileURL(join(distUnified, 'server', 'index.js')).href)).default;
  const env = { DB: db };
  const ownerHeaders = {
    'oai-authenticated-user-id': 'owner-e2e-1',
    Origin: 'https://hub.example.com',
  };

  // --- 0. Key rotation & strict auth boundary verification ---
  const keyResp = await worker.fetch(new Request('https://hub.example.com/manage/sync', {
    method: 'POST',
    headers: { ...ownerHeaders, 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({ action: 'rotate' }).toString(),
  }), env);
  assert.equal(keyResp.status, 200);
  const uploadKey = (await keyResp.text()).match(/value="([A-Za-z0-9_-]{32,128})"/)?.[1];
  assert.ok(uploadKey, 'Expected server-generated upload key');

  // Upload key MUST NOT work on /mcp
  const mcpWithKey = await worker.fetch(new Request('https://hub.example.com/mcp', {
    method: 'POST',
    headers: { Authorization: `Bearer ${uploadKey}`, 'Content-Type': 'application/json' },
    body: JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'tools/list', params: {} }),
  }), env);
  assert.equal(mcpWithKey.status, 401);

  // Browser owner session MUST NOT bypass upload key on /hub/v1/* or /gangji/v1/*
  const hubWithOwner = await worker.fetch(new Request('https://hub.example.com/hub/v1/health/export', {
    method: 'GET',
    headers: ownerHeaders,
  }), env);
  assert.equal(hubWithOwner.status, 401);

  const hubBadKey = await worker.fetch(new Request('https://hub.example.com/hub/v1/health/export', {
    method: 'GET',
    headers: { Authorization: 'Bearer invalid-key-xyz' },
  }), env);
  assert.equal(hubBadKey.status, 401);

  // --- 1. Direction A: Health Hub uploads 7 days Mi Health (including midnight-crossing HR) ---
  // Midnight workout: 2025-12-06 23:40:00 +08:00 (1765035600) -> 2025-12-07 00:30:00 +08:00 (1765038600)
  const startSec = 1765035600;
  const endSec = 1765038600;
  const set1AtSec = 1765036200; // 23:50:00 (before midnight)
  const set2AtSec = 1765037400; // 00:10:00 (after midnight)
  const keptAtSec = 1765038000; // 00:20:00 (kept[] set)

  const dec6Samples = [];
  for (let t = startSec - 60; t < 1765036800; t += 60) {
    // 10-minute HR sampling gap between 23:52 and 23:59 to test gap detection
    if (t >= 1765036320 && t <= 1765036740) continue;
    dec6Samples.push([t, t === set1AtSec ? 156 : 132]);
  }
  const dec7Samples = [];
  for (let t = 1765036800; t <= endSec + 120; t += 60) {
    let bpm = 136;
    if (t === set2AtSec) bpm = 166;
    else if (t === set2AtSec + 60) bpm = 128; // 60s recovery drop = 38 bpm
    else if (t === keptAtSec) bpm = 148;
    else if (t === keptAtSec + 60) bpm = 118; // 60s recovery drop = 30 bpm
    dec7Samples.push([t, bpm]);
  }

  const miPayload = {
    format: 'mi-health-hub',
    version: 1,
    exportedAt: 1765090000000,
    merge: true,
    days: [
      { date: '2025-12-01', steps: 7200, restingHeartRateBpm: 58, sleep: { startEpochSec: 1, endEpochSec: 2, totalMinutes: 430, deepMinutes: 95, lightMinutes: 245, remMinutes: 90, awakeMinutes: 12, stages: [] } },
      { date: '2025-12-02', steps: 8100, restingHeartRateBpm: 57, sleep: { startEpochSec: 1, endEpochSec: 2, totalMinutes: 445, deepMinutes: 100, lightMinutes: 250, remMinutes: 95, awakeMinutes: 10, stages: [] } },
      { date: '2025-12-03', steps: 9400, restingHeartRateBpm: 56, sleep: { startEpochSec: 1, endEpochSec: 2, totalMinutes: 460, deepMinutes: 105, lightMinutes: 255, remMinutes: 100, awakeMinutes: 8, stages: [] } },
      { date: '2025-12-04', steps: 6500, restingHeartRateBpm: 57, sleep: { startEpochSec: 1, endEpochSec: 2, totalMinutes: 410, deepMinutes: 88, lightMinutes: 235, remMinutes: 87, awakeMinutes: 15, stages: [] } },
      { date: '2025-12-05', steps: 3056, restingHeartRateBpm: 56, sleep: { startEpochSec: 1, endEpochSec: 2, totalMinutes: 450, deepMinutes: 98, lightMinutes: 252, remMinutes: 100, awakeMinutes: 11, stages: [] } },
      {
        date: '2025-12-06',
        steps: 3718,
        restingHeartRateBpm: 55,
        sleep: { startEpochSec: 1, endEpochSec: 2, totalMinutes: 465, deepMinutes: 108, lightMinutes: 258, remMinutes: 99, awakeMinutes: 9, stages: [] },
        heartRate: { avg: 134, min: 132, max: 156, count: dec6Samples.length, samples: dec6Samples },
      },
      {
        date: '2025-12-07',
        steps: 10670,
        distanceMeters: 7420,
        activeCaloriesKcal: 486,
        restingHeartRateBpm: 54,
        spo2Avg: 98.2,
        spo2Min: 96,
        weightKg: 74.4,
        hrvAvgMs: 63.0,
        sleep: { startEpochSec: 1765042000, endEpochSec: 1765070800, totalMinutes: 480, deepMinutes: 112, lightMinutes: 256, remMinutes: 98, awakeMinutes: 14, stages: [] },
        heartRate: { avg: 137, min: 118, max: 166, count: dec7Samples.length, samples: dec7Samples },
      },
    ],
  };

  const putHealth = await worker.fetch(new Request('https://hub.example.com/hub/v1/health', {
    method: 'PUT',
    headers: {
      Authorization: `Bearer ${uploadKey}`,
      'Content-Type': 'application/json; charset=utf-8',
      'Content-Encoding': 'gzip',
      'X-Hub-Exported-At': String(miPayload.exportedAt),
    },
    body: await gzipJson(miPayload),
  }), env);
  assert.equal(putHealth.status, 200);
  const putHealthJson = await putHealth.json();
  assert.equal(putHealthJson.days, 7);

  // --- 2. Direction A Read: LaiYingDe queries Recovery (include_hr=false) & Midnight Workout HR (include_hr=true) ---
  const recResp = await worker.fetch(new Request(
    'https://hub.example.com/hub/v1/health/export?from=2025-12-01&to=2025-12-07&include_hr=false',
    { method: 'GET', headers: { Authorization: `Bearer ${uploadKey}` } },
  ), env);
  assert.equal(recResp.status, 200);
  const recExport = await recResp.json();
  assert.equal(recExport.ok, true);
  assert.equal(recExport.days.length, 7);
  for (const d of recExport.days) {
    assert.equal(d.heartRate?.samples, undefined, 'include_hr=false MUST omit raw HR samples');
  }
  const gangjiRecoveryObj = simulateGangjiJavaExtract(recExport, '2025-12-01', '2025-12-07', 0, 0);
  assert.deepEqual(gangjiRecoveryObj, {
    day: '2025-12-07',
    minutes: 480,
    kg: 74.4,
    rhr: 54,
    delta: -2, // avg of [58,57,56,57,56,55,54] = 56.14 -> 54 - 56.14 = -2
  });

  const hrResp = await worker.fetch(new Request(
    'https://hub.example.com/hub/v1/health/export?from=2025-12-06&to=2025-12-07&include_hr=true',
    { method: 'GET', headers: { Authorization: `Bearer ${uploadKey}` } },
  ), env);
  assert.equal(hrResp.status, 200);
  const hrExport = await hrResp.json();
  assert.equal(hrExport.days.length, 2);
  const gangjiWorkoutHrObj = simulateGangjiJavaExtract(
    hrExport,
    '2025-12-06',
    '2025-12-07',
    startSec - 60,
    endSec + 120,
  );
  assert.ok(gangjiWorkoutHrObj.samples.length > 35, 'Should merge Dec 6 + Dec 7 HR samples across midnight');

  // --- 3. Direction B: LaiYingDe uploads v2 backup (with marks[id].at, kept[], pausedMs, notes._session, 9-metric body) ---
  const exportedAt = 1765091000000;
  const workoutRecord = {
    epoch: 'e1',
    rev: 12,
    session: 'sess-midnight-e2e',
    name: '午夜推举测试',
    startedAt: startSec * 1000,
    endedAt: endSec * 1000,
    pausedMs: 300000,
    restSeconds: 90,
    moves: [
      {
        key: 'lyd_0060',
        name: '杠铃卧推',
        log: 'weight_reps',
        sides: 'both',
        load: 'total',
        sets: [
          [1, 600, 10, 1],
          [2, 850, 8, 1],
        ],
      },
    ],
    kept: [
      {
        key: 'lyd_0300',
        name: '哑铃弯举',
        log: 'weight_reps',
        sides: 'both',
        load: 'per_hand',
        sets: [[3, 140, 12, 1]],
      },
    ],
    marks: {
      '1': { t: 'warmup', at: set1AtSec * 1000 },
      '2': { rpe: 8.5, at: set2AtSec * 1000 },
      '3': { rpe: 8.0, at: keptAtSec * 1000 },
    },
    notes: { _session: '跨午夜训练，状态在线', lyd_0060: '离心控速 3 秒' },
  };

  const gangjiBackup = {
    format: 'laiyingde-backup',
    version: 2,
    exportedAt,
    app: { version: '0.6.5', code: 36, exerciseIds: 2, planRevision: 2 },
    templates: [
      {
        name: '推日',
        ref: 7,
        restSeconds: 90,
        moves: [
          { key: 'lyd_0060', name: '杠铃卧推', log: 'weight_reps', sides: 'both', load: 'total', sets: [[0, 850, 8, 0]] },
        ],
      },
    ],
    history: [workoutRecord],
    personal: {
      measurements: [
        { day: '2025-12-06', height: 178, weight: 74.6, bodyFat: 15.9, skeletalMuscle: 34.5, waist: 81.8 },
      ],
      notes: { lyd_0060: '沉肩收胛' },
      customExercises: [],
      exercisePrefs: {},
      trainingSettings: {
        revision: 1,
        gyms: { active: 'default', items: [{ id: 'default', name: '主场铁馆', eq: [] }] },
        schedule: { method: 'fixed', since: 1765000000000, week: [7, 0, 7, 0, 7, 0, 0] },
      },
    },
  };

  // Verify privacy guard rejects personal.name with 400
  const badPrivacyResp = await worker.fetch(new Request('https://hub.example.com/laiyingde/v1/backup', {
    method: 'PUT',
    headers: {
      Authorization: `Bearer ${uploadKey}`,
      'Content-Type': 'application/json; charset=utf-8',
      'Content-Encoding': 'gzip',
      'X-LaiYingDe-Exported-At': String(exportedAt),
    },
    body: await gzipJson({ ...gangjiBackup, personal: { ...gangjiBackup.personal, name: '不应上传昵称' } }),
  }), env);
  assert.equal(badPrivacyResp.status, 400);

  // With native integration enabled, use the phone's real Java serializer, gzip and response parser.
  const native = process.env.HUB_NATIVE_E2E === '1';
  let uploadBody, phone;
  if (native) {
    const dir = runNative('phone', { recExport, hrExport, gangjiBackup });
    phone = JSON.parse(readFileSync(join(dir, 'phone.json'), 'utf8'));
    assert.deepEqual(phone.recovery, gangjiRecoveryObj);
    assert.deepEqual(phone.chart, gangjiWorkoutHrObj);
    uploadBody = readFileSync(join(dir, 'backup.gz'));
  } else {
    uploadBody = await gzipJson(gangjiBackup);
  }
  const putGangji = await worker.fetch(new Request('https://hub.example.com/laiyingde/v1/backup', {
    method: 'PUT',
    headers: {
      Authorization: `Bearer ${uploadKey}`,
      'Content-Type': 'application/json; charset=utf-8',
      'Content-Encoding': 'gzip',
      'X-LaiYingDe-Exported-At': String(exportedAt),
    },
    body: uploadBody,
  }), env);
  assert.equal(putGangji.status, 200);

  // Stale timestamp MUST be rejected with 409
  const staleResp = await worker.fetch(new Request('https://hub.example.com/laiyingde/v1/backup', {
    method: 'PUT',
    headers: {
      Authorization: `Bearer ${uploadKey}`,
      'Content-Type': 'application/json; charset=utf-8',
      'Content-Encoding': 'gzip',
      'X-LaiYingDe-Exported-At': String(exportedAt - 5000),
    },
    body: await gzipJson({ ...gangjiBackup, exportedAt: exportedAt - 5000 }),
  }), env);
  assert.equal(staleResp.status, 409);

  // Health Hub pulls LaiYingDe backup losslessly via /hub/v1/gangji/export
  const pullResp = await worker.fetch(new Request('https://hub.example.com/hub/v1/gangji/export', {
    method: 'GET',
    headers: { Authorization: `Bearer ${uploadKey}` },
  }), env);
  assert.equal(pullResp.status, 200);
  const pulled = await pullResp.json();
  assert.equal(pulled.hasData, true);
  const modern = await worker.fetch(new Request('https://hub.example.com/hub/v1/laiyingde/export', {
    headers: { Authorization: 'Bearer ' + uploadKey },
  }), env);
  const modernBackup = (await modern.json()).backup;
  assert.equal(modernBackup.format, 'laiyingde-backup');
  assert.equal(pulled.backup.format, 'gangji-backup');
  assert.deepEqual({ ...modernBackup, format: 'gangji-backup' }, pulled.backup);
  for (const prefix of ['gangji', 'laiyingde']) {
    const status = await worker.fetch(new Request('https://hub.example.com/' + prefix + '/v1/status', {
      headers: { Authorization: 'Bearer ' + uploadKey },
    }), env);
    assert.equal((await status.json()).exportedAt, exportedAt);
  }
  if (native) runNative('hub', { modernBackup, legacyBackup: pulled.backup, days: hrExport.days });
  assert.equal(pulled.backup.history[0].marks['2'].at, set2AtSec * 1000);
  assert.equal(pulled.backup.history[0].kept[0].key, 'lyd_0300');
  assert.equal(pulled.backup.history[0].notes._session, '跨午夜训练，状态在线');

  // --- 4. Render LIVE Site responses through LaiYingDe's ACTUAL `health-hub.js` UI module! ---
  {
    const domNodes = new Map();
    const FakeDate = class extends Date {
      constructor(...args) { super(...(args.length ? args : [1765090000000])); }
      static now() { return 1765090000000; } // 2025-12-07 14:46:40 +08:00
    };
    const sandbox = {
      Date: FakeDate,
      LaiyingdeLang: { lang: 'zh' },
      document: {
        getElementById(id) {
          if (!domNodes.has(id)) domNodes.set(id, { innerHTML: '' });
          return domNodes.get(id);
        },
      },
    };
    sandbox.window = sandbox;
    vm.runInNewContext(readFileSync(gangjiHealthHubJs, 'utf8'), sandbox);

    const requests = [];
    const send = (cmd, payload) => requests.push({ cmd, payload });
    const model = {
      cloudSync: { enabled: true },
      workoutHeart: { source: 'site' },
      app: { localOnly: false },
      personal: { measurements: gangjiBackup.personal.measurements }, // has Dec 6 only, NOT Dec 7
    };

    // 4a. Recovery slot + live Site response -> renders sleep, RHR delta, and 1-tap weight import button
    sandbox.LaiyingdeHealth.slot(model, send, null);
    assert.equal(requests.length, 1);
    sandbox.LaiyingdeHealth.receive(requests[0].payload.requestId, phone?.recovery ?? gangjiRecoveryObj);
    const recHtml = domNodes.get('hub-' + requests[0].payload.requestId).innerHTML;
    assert.match(recHtml, /昨晚睡眠 8\.0 h/);
    assert.match(recHtml, /晨起静息心率 54 bpm（较7日均值低2）/);
    assert.match(recHtml, /导入今日体重 74\.4 kg/);

    // 4b. Midnight workout HR chart slot + live Site response -> renders SVG curve, gap hatch, and 3 completed set dots
    sandbox.LaiyingdeHealth.slot(model, send, workoutRecord);
    assert.equal(requests.length, 2);
    sandbox.LaiyingdeHealth.receive(requests[1].payload.requestId, phone?.chart ?? gangjiWorkoutHrObj);
    const chartHtml = domNodes.get('hub-' + requests[1].payload.requestId).innerHTML;
    assert.match(chartHtml, /23:40 – 00:30/);
    assert.match(chartHtml, /峰值 166 bpm/);
    assert.match(chartHtml, /class="hub-gap"/, 'Should visually hatch the 23:52-23:59 sampling gap');
    assert.doesNotMatch(chartHtml, /data-hr-marker/, 'The full chart is an overview');
    const action = i => domNodes.get('hub-' + requests[1].payload.requestId + '-ex-' + i).innerHTML;
    assert.match(action(1), /<title>第 1 组 · 23:50:00 完成/);
    assert.match(action(1), /<title>第 2 组 · 00:10:00 完成/);
    assert.match(action(0), /<title>第 1 组 · 00:20:00 完成/);
    assert.doesNotMatch(action(0), /23:50:00 完成/);
  }

  // --- 5. Direction C: ChatGPT MCP (53 tools) + LaiYingDe Write-Back Queue + All 9 Health Fusion Tools ---
  const mcpCall = async (method, params) => {
    const resp = await worker.fetch(new Request('https://hub.example.com/mcp', {
      method: 'POST',
      headers: { ...ownerHeaders, 'Content-Type': 'application/json' },
      body: JSON.stringify({ jsonrpc: '2.0', id: 1, method, params }),
    }), env);
    assert.equal(resp.status, 200);
    return resp.json();
  };

  const listRes = await mcpCall('tools/list', {});
  assert.equal(listRes.result.tools.length, 53);

  // 5a. LaiYingDe Write-Back Queue round-trip: ChatGPT -> save_template -> phone GET/POST /gangji/v1/changes
  const renameRes = await mcpCall('tools/call', {
    name: 'save_template',
    arguments: { name: '推日', newName: '上肢推力A', restSeconds: 100 },
  });
  assert.equal(renameRes.result.isError, undefined, `save_template failed: ${JSON.stringify(renameRes)}`);

  const phonePullChanges = await worker.fetch(new Request('https://hub.example.com/gangji/v1/changes', {
    method: 'GET',
    headers: { Authorization: `Bearer ${uploadKey}` },
  }), env);
  assert.equal(phonePullChanges.status, 200);
  const queued = await phonePullChanges.json();
  assert.equal(queued.changes.length, 1);
  assert.equal(queued.changes[0].type, 'saveTemplate');
  assert.equal(queued.changes[0].newName, '上肢推力A');

  const phoneReport = await worker.fetch(new Request('https://hub.example.com/laiyingde/v1/changes', {
    method: 'POST',
    headers: { Authorization: `Bearer ${uploadKey}`, 'Content-Type': 'application/json; charset=utf-8' },
    body: JSON.stringify({
      results: [{ id: queued.changes[0].id, status: 'applied' }],
    }),
  }), env);
  assert.equal(phoneReport.status, 200);
  const afterReport = await worker.fetch(new Request('https://hub.example.com/gangji/v1/changes', {
    headers: { Authorization: 'Bearer ' + uploadKey },
  }), env);
  assert.deepEqual((await afterReport.json()).changes, []);

  // 5b. Exercise ALL 9 Mi Health & HR Fusion MCP tools on the live unified snapshot
  const healthSummary = await mcpCall('tools/call', { name: 'get_health_summary', arguments: { from: '2025-12-01', to: '2025-12-07' } });
  assert.equal(healthSummary.result.isError, undefined);
  assert.equal(healthSummary.result.structuredContent.daysReturned, 7);

  const sleepTool = await mcpCall('tools/call', { name: 'get_sleep', arguments: { from: '2025-12-06', to: '2025-12-07' } });
  assert.equal(sleepTool.result.isError, undefined);
  assert.equal(sleepTool.result.structuredContent.nights.length, 2);

  const hrTool = await mcpCall('tools/call', { name: 'get_heart_rate', arguments: { date: '2025-12-07' } });
  assert.equal(hrTool.result.isError, undefined);
  assert.equal(hrTool.result.structuredContent.summary.maxBpm, 166);

  const recoveryTool = await mcpCall('tools/call', { name: 'get_recovery_metrics', arguments: { days: 7 } });
  assert.equal(recoveryTool.result.isError, undefined);
  assert.equal(recoveryTool.result.structuredContent.days.length, 7);
  assert.equal(recoveryTool.result.structuredContent.days.at(-1).restingHeartRateBpm, 54);

  // Exact per-set marks[id].at HR recovery across midnight!
  const exHrTool = await mcpCall('tools/call', { name: 'get_exercise_heart_rate', arguments: { workout_id: 'gangji:sess-midnight-e2e' } });
  assert.equal(exHrTool.result.isError, undefined);
  const exHr = exHrTool.result.structuredContent;
  assert.equal(exHr.sessionHeartRate.maxBpm, 166);
  const benchSet2 = exHr.exercises[0].sets[1];
  assert.equal(benchSet2.matchMode, 'exact_set_timestamps');
  assert.equal(benchSet2.peakHr, 166);
  assert.equal(benchSet2.postRest60sHr, 128);
  assert.equal(benchSet2.hrRecoveryDropBpm, 38);

  const fusionTool = await mcpCall('tools/call', { name: 'get_health_workout_fusion', arguments: { from: '2025-12-01', to: '2025-12-07' } });
  assert.equal(fusionTool.result.isError, undefined);
  assert.equal(fusionTool.result.structuredContent.workouts.length, 1);

  const corrTool = await mcpCall('tools/call', { name: 'get_health_training_correlation', arguments: { weeks: 4, exercise_name: '卧推' } });
  assert.equal(corrTool.result.isError, undefined);
  assert.equal(corrTool.result.structuredContent.exerciseProgression.sessionsCount, 1);

  const bodyTool = await mcpCall('tools/call', { name: 'get_body_composition_overview', arguments: {} });
  assert.equal(bodyTool.result.isError, undefined);
  assert.equal(bodyTool.result.structuredContent.latest.bodyFatPct.value, 15.9);

  const statusTool = await mcpCall('tools/call', { name: 'get_health_sync_status', arguments: {} });
  assert.equal(statusTool.result.isError, undefined);
  assert.equal(statusTool.result.structuredContent.health.daysCount, 7);
  assert.equal(statusTool.result.structuredContent.gangji.workoutsCount, 1);

  // Same session, now with a cross-midnight watch record. Its hole at set 2
  // must stay empty despite the old daily reading of 166 at exactly that time.
  const sport = structuredClone(miPayload);
  sport.exportedAt++;
  const sportDays = sport.days.slice(-2);
  sportDays[0].sportHeartRateChecked = true;
  sportDays[0].miWorkouts = [{
    id:'night', name:'测试运动', sportType:'indoor',
    startEpochSec:startSec-60, endEpochSec:endSec+60, durationSec:endSec-startSec+120,
    heartRateRuns:[
      {startEpochSec:startSec-1, bpm:[233,94]},
      {startEpochSec:set1AtSec-1, bpm:[153,141]},
      {startEpochSec:set1AtSec+60, bpm:[97]},
      {startEpochSec:keptAtSec, bpm:[149]},
      {startEpochSec:endSec, bpm:[103,234]},
    ],
  }];
  const uploaded = await worker.fetch(new Request('https://hub.example.com/hub/v1/health', {
    method:'PUT', headers:{ Authorization:'Bearer '+uploadKey, 'Content-Type':'application/json',
      'Content-Encoding':'gzip', 'X-Hub-Exported-At':String(sport.exportedAt) },
    body:await gzipJson(sport),
  }), env);
  assert.equal(uploaded.status, 200);
  const detail = await worker.fetch(new Request(
    'https://hub.example.com/hub/v1/health/export?from=2025-12-06&to=2025-12-07&include_hr=true', {
    headers:{ Authorization:'Bearer '+uploadKey },
  }), env);
  assert.equal(detail.status, 200);
  const sportExport = await detail.json();
  const expected = [[startSec,94],[set1AtSec-1,153],[set1AtSec,141],[set1AtSec+60,97],[keptAtSec,149],[endSec,103]];
  assert.deepEqual(sportExport.workoutHeartRate[0].samples.slice(1,-1),expected);
  const result = (await mcpCall('tools/call', {name:'get_exercise_heart_rate',arguments:{date:'2025-12-06'}}))
    .result.structuredContent;
  assert.deepEqual(result.sessionTimeline.map(s => [s.epochSec,s.bpm]), expected);
  const sets = result.exercises.flatMap(e => e.sets);
  const first = sets.find(s => s.setId === 1), second = sets.find(s => s.setId === 2);
  assert.deepEqual([first.completionHr, first.peakHr, first.postRest60sHr, first.hrRecoveryDropBpm], [141,153,97,56]);
  assert.deepEqual([second.completionHr, second.peakHr, second.postRest60sHr], [null,null,null]);
  if (native) {
    const dir = runNative('phone', { recExport, hrExport:sportExport, gangjiBackup });
    const modern = JSON.parse(readFileSync(join(dir, 'phone.json'), 'utf8'));
    assert.deepEqual(modern.chart, {sport:true,samples:expected});
    runNative('hub', { modernBackup, legacyBackup:pulled.backup, days:sportDays, sport:true });
  }
});
