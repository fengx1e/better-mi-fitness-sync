import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { test } from 'node:test';
import { fileURLToPath, pathToFileURL } from 'node:url';

const here = fileURLToPath(new URL('.', import.meta.url));
const distUnified = resolve(here, '..', 'dist-unified');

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
        for (const s of stmts) {
          out.push(await s.all());
        }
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

test('Super Unified Site: legacy LaiYingDe v2 (44 tools) + Mi Health Hub (9 tools) share single upload key & D1', async () => {
  const db = createMockD1([
    join(distUnified, 'drizzle', '0000_sync.sql'),
    join(distUnified, 'drizzle', '0001_changes.sql'),
    join(distUnified, 'drizzle', '0002_delivery.sql'),
    join(distUnified, 'drizzle', '0003_health_hub.sql'),
  ]);
  const worker = (await import(pathToFileURL(join(distUnified, 'server', 'index.js')).href)).default;
  const env = { DB: db };
  const ownerHeaders = { 'oai-authenticated-user-id': 'owner-unified-1', 'Origin': 'https://hub.example.com' };

  // 1. Rotate ONE upload key via LaiYingDe /manage/sync
  const form = new URLSearchParams({ action: 'rotate' });
  const keyResp = await worker.fetch(new Request('https://hub.example.com/manage/sync', {
    method: 'POST',
    headers: { ...ownerHeaders, 'Content-Type': 'application/x-www-form-urlencoded' },
    body: form.toString(),
  }), env);
  assert.equal(keyResp.status, 200);
  const htmlText = await keyResp.text();
  assert.ok(htmlText.includes('来硬的同步设置'));
  const keyMatch = htmlText.match(/value="([A-Za-z0-9_-]{32,128})"/);
  assert.ok(keyMatch, 'Upload key should be rendered in /manage/sync');
  const uploadKey = keyMatch[1];

  // 2. Upload LaiYingDe v2 backup (exerciseIds=2, planRevision=2, lyd_0060, kept[], measurements[], trainingSettings)
  const exportedAt = 1765111000000;
  const gangjiBackup = {
    format: 'gangji-backup',
    version: 2,
    exportedAt,
    app: { version: '0.5.5', code: 55, exerciseIds: 2, planRevision: 2 },
    templates: [
      {
        name: '推日',
        ref: 7,
        restSeconds: 90,
        moves: [
          { key: 'lyd_0060', name: '杠铃卧推', log: 'weight_reps', sides: 'both', load: 'total', sets: [[0, 800, 10, 0]] },
        ],
      },
    ],
    history: [
      {
        epoch: 'e1',
        rev: 5,
        session: 'sess-unified-1',
        name: '胸部推日',
        startedAt: 1765107000000, // 2025-12-07 19:30:00 UTC+8
        endedAt: 1765110600000,   // 2025-12-07 20:30:00 UTC+8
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
              [1, 400, 10, 1], // warmup
              [2, 800, 10, 1], // working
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
            sets: [[3, 120, 12, 1]],
          },
        ],
        marks: {
          '1': { t: 'warmup', at: 1765107120000 },
          '2': { rpe: 8.5, at: 1765107600500 },
        },
        notes: { _session: '状态极佳' },
      },
    ],
    personal: {
      measurements: [
        { day: '2025-12-07', height: 178, weight: 74.2, bodyFat: 15.8, skeletalMuscle: 34.6, waist: 81.5 },
      ],
      notes: { lyd_0060: '沉肩收胛' },
      customExercises: [],
      exercisePrefs: {},
      trainingSettings: {
        revision: 1,
        gyms: { active: 'default', items: [{ id: 'default', name: '默认健身房', eq: [] }] },
        schedule: { method: 'fixed', since: 1765000000000, week: [0, 7, 0, 7, 0, 7, 0] },
      },
    },
  };

  const gzGangji = await gzipJson(gangjiBackup);
  const putGangji = await worker.fetch(new Request('https://hub.example.com/gangji/v1/backup', {
    method: 'PUT',
    headers: {
      Authorization: `Bearer ${uploadKey}`,
      'Content-Type': 'application/json; charset=utf-8',
      'Content-Encoding': 'gzip',
      'X-Gangji-Exported-At': String(exportedAt),
    },
    body: gzGangji,
  }), env);
  assert.equal(putGangji.status, 200);

  // 3. Upload Mi Fitness Health Snapshot with the EXACT SAME uploadKey
  const miPayload = {
    format: 'mi-health-hub',
    version: 1,
    exportedAt: 1765112000000,
    merge: true,
    workouts: [{ id: 'older', date: '2025-12-06', startedAtSec: 1765020600, endedAtSec: 1765021200 }],
    days: [
      { date: '2025-12-06', steps: 400 },
      {
        date: '2025-12-07',
        steps: 10670,
        distanceMeters: 7420,
        activeCaloriesKcal: 486,
        restingHeartRateBpm: 54,
        spo2Avg: 98.2,
        spo2Min: 96,
        weightKg: 74.4,
        hrvAvgMs: 62.5,
        sleep: {
          startEpochSec: 1765035000,
          endEpochSec: 1765063800,
          totalMinutes: 480,
          deepMinutes: 112,
          lightMinutes: 256,
          remMinutes: 98,
          awakeMinutes: 14,
          stages: [],
        },
        heartRate: {
          avg: 78,
          min: 52,
          max: 162,
          count: 15,
          samples: [
            [1765106999, 190], // outside the workout
            [1765110601, 193],
            [1765107074, 158], // one second before the execution window
            [1765107075, 120],
            [1765107120, 134],
            [1765107121, 161], // post-completion spike
            [1765107165, 119],
            [1765107210, 112],
            [1765107211, 95],
            [1765107600, 152],
            [1765107645, 91], // 44.5s after set 2
            [1765107660, 120],
            [1765108200, 162],
            [1765108260, 126],
            [1765109000, 128],
          ],
        },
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

  // 4. Verify Android Health Hub App can pull the LaiYingDe backup directly via /hub/v1/gangji/export
  const pullGangji = await worker.fetch(new Request('https://hub.example.com/hub/v1/gangji/export', {
    method: 'GET',
    headers: { Authorization: `Bearer ${uploadKey}` },
  }), env);
  assert.equal(pullGangji.status, 200);
  const pulledJson = await pullGangji.json();
  assert.equal(pulledJson.hasData, true);
  assert.equal(pulledJson.backup.history.length, 1);
  assert.equal(pulledJson.backup.history[0].marks[2].at, 1765107600500);
  assert.deepEqual(pulledJson.backup.personal.trainingSettings.schedule, gangjiBackup.personal.trainingSettings.schedule);
  assert.equal(pulledJson.backup.personal.measurements[0].bodyFat, 15.8);

  // 5. Verify MCP tools/list exposes ALL 44 LaiYingDe tools + 9 Mi Health Fusion tools = 53 unique tools
  const mcpCall = async (method, params) => {
    const resp = await worker.fetch(new Request('https://hub.example.com/mcp', {
      method: 'POST',
      headers: { ...ownerHeaders, 'Content-Type': 'application/json' },
      body: JSON.stringify({ jsonrpc: '2.0', id: 1, method, params }),
    }), env);
    assert.equal(resp.status, 200);
    return resp.json();
  };

  const init = await mcpCall('initialize', { protocolVersion: '2026-07-28' });
  assert.match(init.result.serverInfo.title, /来硬的/);
  const listRes = await mcpCall('tools/list', {});
  assert.match(listRes.result.tools.find(t => t.name === 'get_exercise_heart_rate').description, /「来硬的」/);
  const names = listRes.result.tools.map(t => t.name);
  const uniqueNames = new Set(names);
  assert.equal(names.length, uniqueNames.size, 'No duplicate MCP tool names allowed');
  assert.equal(names.length, 53, `Expected 44 LaiYingDe + 9 Health Hub = 53 tools, got ${names.length}`);

  // 6. Verify a legacy LaiYingDe v2 tool works (get_overview)
  const ovRes = await mcpCall('tools/call', { name: 'get_overview', arguments: {} });
  const ov = ovRes.result.structuredContent;
  assert.equal(ovRes.result.isError, undefined, `get_overview returned error: ${JSON.stringify(ov)}`);
  assert.equal(ov.workouts ?? ov.totalWorkouts ?? ov.totals?.workouts, 1, `unexpected get_overview shape: ${JSON.stringify(ov)}`);

  // 7. Verify Mi Health × LaiYingDe Fusion tool works (exact per-set marks[id].at peakHr + 60s recovery!)
  const hrFusion = await mcpCall('tools/call', { name: 'get_exercise_heart_rate', arguments: { date: '2025-12-07' } });
  assert.equal(hrFusion.result.structuredContent.sessionHeartRate.maxBpm, 162);
  assert.equal(hrFusion.result.structuredContent.durationMinutes, 55); // 60m - 5m pausedMs!
  const fusion = hrFusion.result.structuredContent;
  assert.equal(fusion.sessionTimeline.length, 13);
  assert.ok(fusion.sessionCoverage.gaps.some(g => g.fromSec === 1765107211 && g.toSec === 1765107600));
  assert.deepEqual(fusion.sessionCoverage.gaps.at(-1), {fromSec:1765109000, toSec:1765110600});
  assert.equal(fusion.matchMode, 'exact_set_timestamps');
  const [first, second] = fusion.exercises[0].sets;
  assert.equal(first.matchMode, 'exact_set_timestamps');
  assert.deepEqual([first.avgHr, first.peakHr, first.postRest60sHr, first.hrRecoveryDropBpm], [127,134,112,22]);
  assert.deepEqual([second.peakHr, second.postRest60sHr, second.hrRecoveryDropBpm], [152,120,32]);
  assert.equal(fusion.exercises[1].sets[0].matchMode, 'no_set_timestamp');

  const legacy = await mcpCall('tools/call', { name: 'get_exercise_heart_rate', arguments: { workout_id: 'older' } });
  assert.equal(legacy.result.structuredContent.matchMode, 'session_window');

  const bodyRes = await mcpCall('tools/call', { name: 'get_body_composition_overview', arguments: {} });
  assert.equal(bodyRes.result.structuredContent.latest.bodyFatPct.value, 15.8);
  assert.equal(bodyRes.result.structuredContent.latest.skeletalMuscleKg.value, 34.6);

  // 8. Verify LaiYingDe reverse read GET /hub/v1/health/export?from=...&to=...&include_hr=false
  const revResp = await worker.fetch(new Request('https://hub.example.com/hub/v1/health/export?from=2025-12-07&to=2025-12-07&include_hr=false', {
    method: 'GET',
    headers: { Authorization: `Bearer ${uploadKey}` },
  }), env);
  assert.equal(revResp.status, 200);
  const revJson = await revResp.json();
  assert.deepEqual(revJson.workouts, []);
  assert.equal(revJson.days.length, 1);
  assert.equal(revJson.days[0].restingHeartRateBpm, 54);
  assert.equal(revJson.days[0].heartRate.samples, undefined);
  const full = await worker.fetch(new Request('https://hub.example.com/hub/v1/health/export?from=2025-12-07&to=2025-12-07', {
    headers: { Authorization: `Bearer ${uploadKey}` },
  }), env);
  assert.equal((await full.json()).days[0].heartRate.samples.length, 15);

  const upload = async payload => {
    const resp = await worker.fetch(new Request('https://hub.example.com/hub/v1/health', {
      method:'PUT', headers:{Authorization:'Bearer ' + uploadKey,'Content-Type':'application/json',
        'Content-Encoding':'gzip','X-Hub-Exported-At':String(payload.exportedAt)},body:await gzipJson(payload),
    }), env);
    assert.equal(resp.status, 200);
  };
  const readDay = async include => {
    const resp = await worker.fetch(new Request(
      'https://hub.example.com/hub/v1/health/export?from=2025-12-07&to=2025-12-07&include_hr=' + include,
      {headers:{Authorization:'Bearer ' + uploadKey}}), env);
    assert.equal(resp.status, 200);
    return resp.json();
  };
  const timed = async id => (await mcpCall('tools/call', {
    name:'get_exercise_heart_rate', arguments:{workout_id:id},
  })).result.structuredContent;
  const t = 1765107000, midnight = 1765036800;
  const watch = (id, a, b, runs) => ({id, startEpochSec:a, endEpochSec:b, avgHr:201, maxHr:222,
    heartRateRuns:runs.map(([startEpochSec,...bpm]) => ({startEpochSec,bpm}))});
  const modern = structuredClone(miPayload);
  ++modern.exportedAt;
  modern.days[0].miWorkouts = [watch('midnight',midnight-60,midnight+120,[[midnight-1,87,90,95]])];
  modern.days[1].sportHeartRateChecked = true;
  modern.days[1].miWorkouts = [
    watch('adjacent',t-20,t,[[t,209]]),
    watch('short',t+45,t+240,[[t+10,212],[t+119,134,148,0,109],[t+180,98]]),
    watch('late',t+603,t+900,[[t+600,178],[t+604,123,126]]),
    watch('extended',t+3300,t+21800,[[t+3600,116,220]]),
    watch('unrelated',t+3650,t+3750,[[t+3650,232]]),
  ];
  await upload(modern);
  const light = await readDay(false);
  assert.ok(!JSON.stringify(light).includes('"samples"') && !JSON.stringify(light).includes('"heartRateRuns"'));
  assert.equal(light.workoutHeartRate, undefined);
  const rich = await readDay(true);
  assert.equal(rich.days[0].heartRate.samples.length, 15);
  assert.equal(rich.days[0].miWorkouts[1].heartRateRuns, undefined);
  assert.deepEqual(rich.workoutHeartRate[0].samples, [[midnight,90],[midnight+1,95]]);
  const precise = await timed('sess-unified-1');
  const byDay = await mcpCall('tools/call', {name:'get_exercise_heart_rate',arguments:{date:'2025-12-07'}});
  assert.equal(byDay.result.structuredContent.workoutId, precise.workoutId);
  assert.equal((await timed('unrelated')).sessionHeartRate.maxBpm,232);
  assert.deepEqual(precise.matchedMiWorkoutIds, ['short','late','extended']);
  assert.equal(precise.heartRateSource, 'sport_record');
  assert.deepEqual(precise.sessionTimeline.map(x => x.bpm), [134,148,109,98,123,126,116]);
  assert.equal(precise.sessionHeartRate.maxBpm,148);
  assert.equal(precise.sessionCoverage.gapLimitSec,1);
  assert.equal(precise.miReportedMaxHr,null);
  assert.equal(precise.sessionCoverage.gaps[0].toSec, t+119);
  const [hit, hole] = precise.exercises[0].sets;
  assert.deepEqual([hit.completionHr,hit.peakHr,hit.postRest60sHr,hit.hrRecoveryDropBpm],[148,148,98,50]);
  assert.deepEqual([hole.completedAtMs,hole.completionHr,hole.peakHr,hole.postRest60sHr],
    [1765107600500,null,null,null]);
  assert.equal((await timed('older')).sessionHeartRate, null);
  assert.match((await timed('older')).precisionNote, /没有匹配/);
  // A partial upload without the record must preserve the previous runs.
  await upload({...miPayload,exportedAt:modern.exportedAt+1});
  assert.equal((await timed('sess-unified-1')).sessionHeartRate.sampleCount,7);

  // One hour at 1 Hz. Page only the optional series, never the calculations.
  const dense = structuredClone(modern);
  dense.merge = false;
  dense.exportedAt += 2;
  const longWatch = watch('dense',t-3600,t+7200,[]);
  longWatch.heartRateRuns = [{startEpochSec:t-1,bpm:Array.from({length:3603},(_,i)=>i===121?178:112)}];
  dense.days[1].miWorkouts = [longWatch];
  await upload(dense);
  const whole = await timed('sess-unified-1');
  assert.equal(whole.sessionTimeline.length,3601);
  assert.equal(whole.sessionHeartRate.maxBpm,178);
  const getPage = async (timeline_offset,timeline_limit) => (await mcpCall('tools/call',{
    name:'get_exercise_heart_rate',arguments:{workout_id:'sess-unified-1',timeline_offset,timeline_limit},
  })).result;
  const summary = (await getPage(0,0)).structuredContent;
  assert.deepEqual(summary.exercises,whole.exercises);
  assert.deepEqual(summary.sessionTimeline,[]);
  assert.equal(summary.sessionTimelinePage.total,3601);
  const joined = [];
  for (let offset=0;offset!=null;) {
    const part = (await getPage(offset,1000)).structuredContent;
    assert.deepEqual(part.sessionHeartRate,whole.sessionHeartRate);
    assert.deepEqual(part.sessionCoverage,whole.sessionCoverage);
    assert.deepEqual(part.exercises,whole.exercises);
    joined.push(...part.sessionTimeline);
    offset = part.sessionTimelinePage.nextOffset;
  }
  assert.deepEqual(joined,whole.sessionTimeline);
  assert.equal((await getPage(-1,10)).isError,true);
  assert.equal((await getPage(0,1001)).isError,true);
});
