import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { DatabaseSync } from 'node:sqlite';
import test from 'node:test';
import { gzipSync } from 'node:zlib';
import worker from '../dist/server/index.js';

const origin = 'https://mi-health-hub.example';
const ownerId = 'oai-user-owner-123';
const otherId = 'oai-user-other-999';
const migration = readFileSync(new URL('../drizzle/0000_health_hub.sql', import.meta.url), 'utf8');

function createEnv(t) {
  const sqlite = new DatabaseSync(':memory:');
  sqlite.exec(migration);
  t.after(() => sqlite.close());
  const DB = {
    prepare(sql) {
      const prepared = sqlite.prepare(sql);
      const stmt = (params) => ({
        bind: (...values) => stmt(values.map(v => v instanceof ArrayBuffer ? new Uint8Array(v) : v)),
        async first() { return prepared.get(...params) ?? null; },
        async all() { return { results: prepared.all(...params) }; },
        async run() { return { meta: prepared.run(...params) }; },
        execute() {
          return prepared.columns().length
            ? { results: prepared.all(...params) }
            : { meta: prepared.run(...params) };
        },
      });
      return stmt([]);
    },
    async batch(steps) {
      sqlite.exec('BEGIN');
      try {
        const results = steps.map(s => s.execute());
        sqlite.exec('COMMIT');
        return results;
      } catch (e) {
        sqlite.exec('ROLLBACK');
        throw e;
      }
    },
  };
  return { DB, sqlite };
}

function req(env, path, { method = 'GET', body, headers = {} } = {}) {
  return worker.fetch(new Request(origin + path, { method, headers, body }), env);
}

async function issueKey(env, user = ownerId) {
  const res = await req(env, '/manage/sync', {
    method: 'POST',
    body: new URLSearchParams({ action: 'rotate' }),
    headers: { Origin: origin, 'oai-authenticated-user-id': user },
  });
  assert.equal(res.status, 200);
  const htmlText = await res.text();
  assert.ok(htmlText.includes('「来硬的」训练备份'));
  assert.ok(htmlText.includes('PUT /laiyingde/v1/backup'));
  const match = /value="([A-Za-z0-9_-]{32,128})"/.exec(htmlText);
  assert.ok(match, 'Expected issued upload key in admin HTML');
  return match[1];
}

async function mcpCall(env, method, params, user = ownerId) {
  const res = await req(env, '/mcp', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Origin: 'https://chatgpt.com',
      ...(user ? { 'oai-authenticated-user-id': user } : {}),
    },
    body: JSON.stringify({ jsonrpc: '2.0', id: 1, method, params }),
  });
  return { status: res.status, body: res.status === 200 || res.status === 400 ? await res.json() : null };
}

const t1930 = Math.floor(Date.parse('2026-12-07T19:30:00+08:00') / 1000);
const t1933 = Math.floor(Date.parse('2026-12-07T19:33:00+08:00') / 1000);
const t1936 = Math.floor(Date.parse('2026-12-07T19:36:00+08:00') / 1000);

const sampleHealthDay1 = {
  format: 'mi-health-hub',
  version: 1,
  exportedAt: Date.parse('2026-12-07T22:00:00+08:00'),
  timeZone: 'Asia/Shanghai',
  source: { app: 'better-mi-fitness-sync', appVersion: '2.0.0', miRegion: 'cn' },
  days: [
    {
      date: '2026-12-07',
      steps: 10670,
      distanceMeters: 6008,
      activeCaloriesKcal: 721.3,
      restingHeartRateBpm: 68,
      spo2Avg: 95.6,
      spo2Min: 92,
      spo2Samples: 78,
      weightKg: 69.0,
      hrvAvgMs: 54,
      sleep: {
        startEpochSec: Math.floor(Date.parse('2026-12-07T01:06:00+08:00') / 1000),
        endEpochSec: Math.floor(Date.parse('2026-12-07T08:14:00+08:00') / 1000),
        totalMinutes: 428,
        deepMinutes: 149,
        lightMinutes: 154,
        remMinutes: 125,
        awakeMinutes: 0,
        stages: [
          {
            start: Math.floor(Date.parse('2026-12-07T01:06:00+08:00') / 1000),
            end: Math.floor(Date.parse('2026-12-07T03:35:00+08:00') / 1000),
            stage: 'deep',
          },
        ],
      },
      heartRate: {
        avg: 81,
        min: 58,
        max: 165,
        count: 9,
        samples: [
          [t1930, 142],
          [t1930 + 60, 108],
          [t1933, 153],
          [t1933 + 60, 119],
          [t1936, 165],
          [t1936 + 60, 131],
        ],
      },
      miWorkouts: [
        {
          id: 'mi-strength-1207',
          name: '力量训练',
          sportType: 'strength_training',
          startEpochSec: t1930 - 300,
          endEpochSec: t1936 + 600,
          durationSec: 1260,
          caloriesKcal: 317,
          avgHr: 136,
          maxHr: 165,
        },
      ],
    },
  ],
};

const sampleGangjiBackup = {
  format: 'gangji-backup',
  version: 2,
  exportedAt: Date.parse('2026-12-07T22:05:00+08:00'),
  app: { code: 22, version: '0.5.1' },
  templates: [],
  personal: { measurements: [{ day: '2026-12-07', weight: 69.0 }] },
  history: [
    {
      session: 'gj-bench-1207',
      name: '推日力量训练',
      startedAt: (t1930 - 120) * 1000,
      endedAt: (t1936 + 300) * 1000,
      moves: [
        {
          key: 'ex_0025',
          name: '杠铃卧推',
          log: 'weight_reps',
          load: 'total',
          sides: 'both',
          sets: [
            [1, 800, 10, 1],
            [2, 800, 8, 1],
            [3, 800, 6, 1],
          ],
        },
      ],
      marks: {
        1: { rpe: 7.5, startedAt: t1930 - 30, endedAt: t1930 },
        2: { rpe: 8.5, startedAt: t1933 - 30, endedAt: t1933 },
        3: { rpe: 9.5, startedAt: t1936 - 30, endedAt: t1936 },
      },
    },
  ],
};

test('admin key lifecycle and strict auth separation', async (t) => {
  const env = createEnv(t);
  // Unauthenticated admin rejected
  assert.equal((await req(env, '/manage/sync')).status, 401);
  const key = await issueKey(env, ownerId);
  // Another user cannot access pinned owner admin or MCP
  assert.equal((await req(env, '/manage/sync', { headers: { 'oai-authenticated-user-id': otherId } })).status, 401);
  assert.equal((await mcpCall(env, 'tools/list', {}, otherId)).status, 401);
  // Upload endpoint rejects visitor header even with valid key
  const badRes = await req(env, '/hub/v1/status', {
    headers: { Authorization: 'Bearer ' + key, 'oai-authenticated-user-id': ownerId },
  });
  assert.equal(badRes.status, 401);
  // Valid upload key works on status
  const okRes = await req(env, '/hub/v1/status', {
    headers: { Authorization: 'Bearer ' + key },
  });
  assert.equal(okRes.status, 200);
  const statusJson = await okRes.json();
  assert.equal(statusJson.ok, true);
  assert.equal(statusJson.timeZone, 'Asia/Shanghai');
});

test('health ingest (gzip + merge + stale) + LaiYingDe backup + all 10 MCP tools with exact set HR fusion', async (t) => {
  const env = createEnv(t);
  const key = await issueKey(env);

  // 1. Upload Mi Health snapshot (gzipped)
  const putHealth = await req(env, '/hub/v1/health', {
    method: 'PUT',
    headers: {
      Authorization: 'Bearer ' + key,
      'Content-Type': 'application/json; charset=utf-8',
      'Content-Encoding': 'gzip',
      'X-Hub-Exported-At': String(sampleHealthDay1.exportedAt),
    },
    body: gzipSync(JSON.stringify(sampleHealthDay1)),
  });
  assert.equal(putHealth.status, 200);
  const putHealthJson = await putHealth.json();
  assert.equal(putHealthJson.days, 1);

  // 2. Stale health upload returns 409
  const stalePayload = { ...sampleHealthDay1, exportedAt: sampleHealthDay1.exportedAt - 60000 };
  const staleRes = await req(env, '/hub/v1/health', {
    method: 'PUT',
    headers: { Authorization: 'Bearer ' + key, 'Content-Type': 'application/json' },
    body: JSON.stringify(stalePayload),
  });
  assert.equal(staleRes.status, 409);

  // 3. Incremental merge adds 2026-12-06 without losing 2026-12-07
  const mergePayload = {
    format: 'mi-health-hub',
    version: 1,
    merge: true,
    exportedAt: sampleHealthDay1.exportedAt + 60000,
    days: [{ date: '2026-12-06', steps: 3718, distanceMeters: 2368, activeCaloriesKcal: 201, restingHeartRateBpm: 65 }],
  };
  const mergeRes = await req(env, '/hub/v1/health', {
    method: 'PUT',
    headers: { Authorization: 'Bearer ' + key, 'Content-Type': 'application/json' },
    body: JSON.stringify(mergePayload),
  });
  assert.equal(mergeRes.status, 200);
  assert.equal((await mergeRes.json()).days, 2);

  // 4. Upload LaiYingDe v2 backup via wire-compatible /gangji/v1/backup
  const putGangji = await req(env, '/gangji/v1/backup', {
    method: 'PUT',
    headers: {
      Authorization: 'Bearer ' + key,
      'Content-Type': 'application/json; charset=utf-8',
      'Content-Encoding': 'gzip',
      'X-Gangji-Exported-At': String(sampleGangjiBackup.exportedAt),
    },
    body: gzipSync(JSON.stringify(sampleGangjiBackup)),
  });
  assert.equal(putGangji.status, 200);
  assert.equal((await putGangji.json()).workouts, 1);

  const ts = sampleGangjiBackup.exportedAt + 1;
  const modern = { ...sampleGangjiBackup, exportedAt: ts, format: 'laiyingde-backup' };
  const auth = { Authorization: 'Bearer ' + key };
  const replacement = await req(env, '/laiyingde/v1/backup', {
    method: 'PUT',
    headers: { ...auth, 'Content-Type': 'application/json', 'Content-Encoding': 'gzip',
      'X-LaiYingDe-Exported-At': String(ts) },
    body: gzipSync(JSON.stringify(modern)),
  });
  assert.equal(replacement.status, 200);
  for (const prefix of ['gangji', 'laiyingde']) {
    const snapshot = await req(env, '/hub/v1/' + prefix + '/export', { headers: auth });
    assert.deepEqual((await snapshot.json()).backup, { ...modern, format: prefix + '-backup' });
  }

  // 5. Export endpoint returns cleaned data for fitness app
  const expRes = await req(env, '/hub/v1/health/export?from=2026-12-07&to=2026-12-07', {
    headers: { Authorization: 'Bearer ' + key },
  });
  assert.equal(expRes.status, 200);
  const expJson = await expRes.json();
  assert.equal(expJson.days.length, 1);
  assert.equal(expJson.days[0].steps, 10670);
  const light = await req(env, '/hub/v1/health/export?from=2026-12-07&to=2026-12-07&include_hr=false', {
    headers: { Authorization: 'Bearer ' + key },
  });
  assert.equal((await light.json()).days[0].heartRate.samples, undefined);

  // 6. MCP initialize & tools/list
  const init = await mcpCall(env, 'initialize', { protocolVersion: '2026-07-28' });
  assert.equal(init.status, 200);
  assert.equal(init.body.result.serverInfo.name, 'mi-health-hub');
  assert.match(init.body.result.instructions, /「来硬的」/);

  const list = await mcpCall(env, 'tools/list', {});
  assert.equal(list.body.result.tools.length, 10);
  assert.match(list.body.result.tools.find(t => t.name === 'get_sync_status').description, /「来硬的」/);

  // 7. MCP get_health_summary
  const summary = (await mcpCall(env, 'tools/call', { name: 'get_health_summary', arguments: { date: '2026-12-07' } }))
    .body.result.structuredContent;
  assert.equal(summary.timeZone, 'Asia/Shanghai');
  assert.equal(summary.days[0].steps, 10670);
  assert.equal(summary.days[0].sleep.totalMinutes, 428);
  assert.equal(summary.days[0].workouts.length, 1); // Overlapping Mi workout fused into LaiYingDe workout!
  assert.equal(summary.days[0].workouts[0].caloriesKcal, 317);

  // 8. MCP get_exercise_heart_rate (exact per-set HR + 60s recovery!)
  const exHr = (await mcpCall(env, 'tools/call', { name: 'get_exercise_heart_rate', arguments: { date: '2026-12-07' } }))
    .body.result.structuredContent;
  assert.equal(exHr.exercises[0].name, '杠铃卧推');
  const sets = exHr.exercises[0].sets;
  assert.equal(sets[0].peakHr, 142);
  assert.equal(sets[0].postRest60sHr, 108);
  assert.equal(sets[0].hrRecoveryDropBpm, 34);
  assert.equal(sets[1].peakHr, 153);
  assert.equal(sets[1].postRest60sHr, 119);
  assert.equal(sets[2].peakHr, 165);
  assert.equal(sets[2].postRest60sHr, 131);

  // 9. MCP get_training_trends with exercise filter
  const trends = (await mcpCall(env, 'tools/call', {
    name: 'get_training_trends',
    arguments: { weeks: 4, exercise_name: '卧推' },
  })).body.result.structuredContent;
  assert.equal(trends.exerciseProgression.sessionsCount, 1);
  assert.equal(trends.exerciseProgression.sessions[0].maxWeightKg, 80);
  assert.equal(trends.exerciseProgression.sessions[0].exerciseVolumeKg, 1920);
  assert.equal(trends.exerciseProgression.sessions[0].priorNightSleepHours, 7.13);

  // 10. MCP get_sleep, get_heart_rate, get_recovery_metrics, search_workouts, get_sync_status
  const sleep = (await mcpCall(env, 'tools/call', { name: 'get_sleep', arguments: { date: '2026-12-07' } }))
    .body.result.structuredContent;
  assert.equal(sleep.nights[0].deepMinutes, 149);
  assert.equal(sleep.nights[0].stages.length, 1);

  const hr = (await mcpCall(env, 'tools/call', { name: 'get_heart_rate', arguments: { date: '2026-12-07' } }))
    .body.result.structuredContent;
  assert.equal(hr.summary.maxBpm, 165);

  const rec = (await mcpCall(env, 'tools/call', { name: 'get_recovery_metrics', arguments: { days: 7 } }))
    .body.result.structuredContent;
  assert.equal(rec.days.length, 2);

  const search = (await mcpCall(env, 'tools/call', { name: 'search_workouts', arguments: { query: '卧推' } }))
    .body.result.structuredContent;
  assert.equal(search.count, 1);

  const syncSt = (await mcpCall(env, 'tools/call', { name: 'get_sync_status', arguments: {} }))
    .body.result.structuredContent;
  assert.equal(syncSt.health.daysCount, 2);
  assert.equal(syncSt.gangji.workoutsCount, 1);
});
