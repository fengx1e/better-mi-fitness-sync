// Super Unified Adapter: mounts Mi Health Hub (/hub/v1/* + 9 zero-collision MCP tools)
// cleanly onto Gangji Training Sites 0.6.0 (all 44 tools + /gangji/v1/* + /manage/sync).
// Shares gangji_state.owner_hash & gangji_state.key_hash for single-key authentication.

const __MI_HUB__ = (function (gangjiDeps) {
  const { ownerAccess, uploadHash, uploadStatus, latestSnapshot, headers, json, ToolError } = gangjiDeps;

  /* __INJECT_SHANGHAI__ */
  /* __INJECT_FUSION__ */

  const HUB_CHUNK_BYTES = 512 * 1024;
  const HUB_MAX_COMPRESSED = 8 * 1024 * 1024;
  const HUB_MAX_JSON = 32 * 1024 * 1024;

  function isPlainObject(v) {
    return v !== null && typeof v === 'object' && !Array.isArray(v);
  }

  async function gzipText(text) {
    const stream = new Blob([text]).stream().pipeThrough(new CompressionStream('gzip'));
    return new Uint8Array(await new Response(stream).arrayBuffer());
  }

  async function gunzipToJson(bytes) {
    const stream = new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'));
    const reader = stream.getReader();
    const decoder = new TextDecoder('utf-8', { fatal: true });
    const parts = [];
    let total = 0;
    try {
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        total += value.byteLength;
        if (total > HUB_MAX_JSON) throw new Error('too_large');
        parts.push(decoder.decode(value, { stream: true }));
      }
      parts.push(decoder.decode());
      return JSON.parse(parts.join(''));
    } finally {
      await reader.cancel().catch(() => {});
    }
  }

  async function readStreamBytes(stream, maxBytes) {
    if (!stream) throw new Error('invalid_payload');
    const reader = stream.getReader();
    const chunks = [];
    let total = 0;
    try {
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        total += value.byteLength;
        if (total > maxBytes) throw new Error('too_large');
        chunks.push(value);
      }
    } finally {
      await reader.cancel().catch(() => {});
    }
    const out = new Uint8Array(total);
    let off = 0;
    for (const c of chunks) {
      out.set(c, off);
      off += c.byteLength;
    }
    return out;
  }

  async function loadHealthSnapshot(db) {
    const { results } = await db.prepare(
      'SELECT s.received_at AS receivedAt, s.exported_at AS exportedAt, s.days_count AS daysCount, c.gzip_bytes AS bytes ' +
      'FROM hub_health_state s JOIN hub_health_chunks c ON c.snapshot_id = s.snapshot_id ' +
      'WHERE s.id = 1 ORDER BY c.part',
    ).all();
    if (!results.length) return null;
    const totalLen = results.reduce((acc, row) => acc + new Uint8Array(row.bytes).byteLength, 0);
    const merged = new Uint8Array(totalLen);
    let offset = 0;
    for (const row of results) {
      const arr = new Uint8Array(row.bytes);
      merged.set(arr, offset);
      offset += arr.byteLength;
    }
    const data = await gunzipToJson(merged);
    return { data, receivedAt: results[0].receivedAt, exportedAt: results[0].exportedAt, daysCount: results[0].daysCount };
  }

  async function getHealthMeta(db) {
    return db.prepare(
      'SELECT exported_at AS exportedAt, received_at AS receivedAt, days_count AS days FROM hub_health_state WHERE id = 1',
    ).first();
  }

  function mergeHealthSnapshots(existing, incoming) {
    if (!existing || !Array.isArray(existing.days)) return incoming;
    const dayMap = new Map();
    for (const d of existing.days) if (d && typeof d.date === 'string') dayMap.set(d.date, d);
    for (const d of incoming.days || []) if (d && typeof d.date === 'string') dayMap.set(d.date, d);
    const mergedDays = Array.from(dayMap.values()).sort((a, b) => a.date.localeCompare(b.date));
    const workoutMap = new Map();
    for (const w of existing.workouts || []) if (w && w.id) workoutMap.set(String(w.id), w);
    for (const w of incoming.workouts || []) if (w && w.id) workoutMap.set(String(w.id), w);
    const mergedWorkouts = Array.from(workoutMap.values()).sort((a, b) => (a.startedAt || 0) - (b.startedAt || 0));
    return { ...incoming, days: mergedDays, workouts: mergedWorkouts };
  }

  async function storeHealthSnapshot(db, keyHash, exportedAt, daysCount, compressed, receivedAt) {
    const authCheck = await uploadStatus(db, keyHash);
    if (!authCheck) return 'unauthorized';
    const id = crypto.randomUUID();
    const steps = [
      db.prepare(
        'UPDATE hub_health_state SET snapshot_id = ?, exported_at = ?, received_at = ?, days_count = ? ' +
        'WHERE id = 1 AND (exported_at IS NULL OR exported_at <= ?) ' +
        'AND EXISTS (SELECT 1 FROM gangji_state WHERE id = 1 AND key_hash = ?)',
      ).bind(id, exportedAt, receivedAt, daysCount, exportedAt, keyHash),
    ];
    for (let offset = 0; offset < compressed.byteLength; offset += HUB_CHUNK_BYTES) {
      const chunk = compressed.slice(offset, offset + HUB_CHUNK_BYTES);
      steps.push(
        db.prepare(
          'INSERT INTO hub_health_chunks (snapshot_id, part, gzip_bytes) ' +
          'SELECT ?, ?, ? FROM hub_health_state WHERE id = 1 AND snapshot_id = ?',
        ).bind(id, offset / HUB_CHUNK_BYTES, chunk.buffer, id),
      );
    }
    steps.push(
      db.prepare(
        'DELETE FROM hub_health_chunks WHERE snapshot_id <> ? ' +
        'AND EXISTS (SELECT 1 FROM hub_health_state WHERE id = 1 AND snapshot_id = ?)',
      ).bind(id, id),
    );
    steps.push(db.prepare('SELECT snapshot_id AS snapshotId FROM hub_health_state WHERE id = 1'));
    const res = (await db.batch(steps)).at(-1).results[0];
    if (!res) return 'unauthorized';
    return res.snapshotId === id ? 'saved' : 'stale';
  }

  async function deleteHealthSnapshot(db, keyHash) {
    const authCheck = await uploadStatus(db, keyHash);
    if (!authCheck) return false;
    await db.batch([
      db.prepare('UPDATE hub_health_state SET snapshot_id = NULL, exported_at = NULL, received_at = NULL, days_count = 0 WHERE id = 1'),
      db.prepare('DELETE FROM hub_health_chunks'),
    ]);
    return true;
  }

  const dateProp = { type: 'string', pattern: '^[0-9]{4}-[0-9]{2}-[0-9]{2}$', description: '北京时间日期 YYYY-MM-DD' };

  // 9 zero-collision Mi Health + Cross-Source Fusion MCP tools (complements Gangji 0.6.0's 44 tools = 53 total)
  const hubMcpTools = [
    {
      name: 'get_health_summary',
      title: '查询每日小米健康汇总',
      description: '按北京时间（Asia/Shanghai）查询单日或日期范围（最多 60 天）的小米健康汇总（步数、距离、活动热量、睡眠时长及分期、全天心率、静息心率、血氧、体重、HRV）并附带当日训练与体成分。',
      inputSchema: {
        type: 'object',
        properties: { date: dateProp, from: dateProp, to: dateProp, days: { type: 'integer', minimum: 1, maximum: 60 } },
        additionalProperties: false,
      },
      annotations: { readOnlyHint: true, openWorldHint: false },
    },
    {
      name: 'get_sleep',
      title: '查询睡眠分期与详情',
      description: '查询单日或最近 N 天的小米手表睡眠入睡/起床时间、总时长、深睡/浅睡/REM/清醒分钟数与占比及分期明细。',
      inputSchema: {
        type: 'object',
        properties: { date: dateProp, from: dateProp, to: dateProp, days: { type: 'integer', minimum: 1, maximum: 30 }, include_stages: { type: 'boolean' } },
        additionalProperties: false,
      },
      annotations: { readOnlyHint: true, openWorldHint: false },
    },
    {
      name: 'get_heart_rate',
      title: '查询小米手表连续心率曲线',
      description: '查询指定日期或北京时间区间（start_time / end_time）的小米手表心率均值、最低/峰值、区间分布和逐分钟曲线。',
      inputSchema: {
        type: 'object',
        properties: {
          date: dateProp,
          start_time: { type: 'string', description: '北京时间 YYYY-MM-DD HH:mm:ss 或 ISO-8601' },
          end_time: { type: 'string', description: '北京时间 YYYY-MM-DD HH:mm:ss 或 ISO-8601' },
          max_samples: { type: 'integer', minimum: 10, maximum: 500 },
        },
        additionalProperties: false,
      },
      annotations: { readOnlyHint: true, openWorldHint: false },
    },
    {
      name: 'get_recovery_metrics',
      title: '查询恢复与疲劳综合趋势',
      description: '综合分析最近 N 天的睡眠、深睡/REM、静息心率（及个人基线差值）、血氧、夜间 HRV、步数与当日力量训练容量。',
      inputSchema: {
        type: 'object',
        properties: { days: { type: 'integer', minimum: 3, maximum: 60 }, end_date: dateProp },
        additionalProperties: false,
      },
      annotations: { readOnlyHint: true, openWorldHint: false },
    },
    {
      name: 'get_exercise_heart_rate',
      title: '查询力量训练与手表心率融合',
      description: '将「来硬的」力量训练动作/组数据与小米手表同期逐分钟心率曲线对齐，输出整次训练心率曲线、均值/峰值及组间心率匹配。',
      inputSchema: {
        type: 'object',
        properties: { workout_id: { type: 'string' }, date: dateProp },
        additionalProperties: false,
      },
      annotations: { readOnlyHint: true, openWorldHint: false },
    },
    {
      name: 'get_health_workout_fusion',
      title: '查询跨源融合训练历史',
      description: '合并「来硬的」力量训练明细与小米手表运动记录，并自动附加同期手表平均/峰值心率、热量与当日睡眠恢复背景。',
      inputSchema: {
        type: 'object',
        properties: { from: dateProp, to: dateProp, days: { type: 'integer', minimum: 1, maximum: 90 }, limit: { type: 'integer', minimum: 1, maximum: 100 } },
        additionalProperties: false,
      },
      annotations: { readOnlyHint: true, openWorldHint: false },
    },
    {
      name: 'get_health_training_correlation',
      title: '查询训练进步与睡眠/静息心率关联',
      description: '按周或按特定动作关键词对照力量容量/估算 1RM 变化与同期睡眠时长、晨起静息心率的关联。',
      inputSchema: {
        type: 'object',
        properties: { weeks: { type: 'integer', minimum: 1, maximum: 24 }, exercise_name: { type: 'string' } },
        additionalProperties: false,
      },
      annotations: { readOnlyHint: true, openWorldHint: false },
    },
    {
      name: 'get_body_composition_overview',
      title: '查询体成分与围度融合总览',
      description: '融合「来硬的」9 项身体记录（身高、体重、体脂率、骨骼肌、胸/腰/臀/臂/大腿围）与小米体重记录，返回最新值与时间序列。',
      inputSchema: {
        type: 'object',
        properties: { limit: { type: 'integer', minimum: 1, maximum: 180 } },
        additionalProperties: false,
      },
      annotations: { readOnlyHint: true, openWorldHint: false },
    },
    {
      name: 'get_health_sync_status',
      title: '查询双源健康数据同步状态',
      description: '查看小米健康数据与「来硬的」力量训练备份的最新同步时间、覆盖日期范围与逐分钟心率样本量。',
      inputSchema: { type: 'object', properties: {}, additionalProperties: false },
      annotations: { readOnlyHint: true, openWorldHint: false },
    },
  ];

  const hubToolNames = new Set(hubMcpTools.map(t => t.name));

  function resolveDateFilter(args, availableDates, defaultDays = 7, maxDays = 60) {
    const latest = availableDates.length ? availableDates[availableDates.length - 1] : todayShanghai();
    if (args.date) {
      if (!isValidDateStr(args.date)) throw new ToolError('INVALID_DATE', 'date 必须为 YYYY-MM-DD 格式。');
      return { from: args.date, to: args.date, single: true };
    }
    if (args.from) {
      if (!isValidDateStr(args.from)) throw new ToolError('INVALID_DATE', 'from 必须为 YYYY-MM-DD 格式。');
      const to = args.to || args.from;
      if (!isValidDateStr(to) || !enumerateDates(args.from, to, maxDays)) {
        throw new ToolError('INVALID_RANGE', `日期范围无效或超过 ${maxDays} 天上限。`);
      }
      return { from: args.from, to, single: args.from === to };
    }
    const days = Number.isInteger(args.days) ? Math.min(Math.max(args.days, 1), maxDays) : defaultDays;
    const to = args.end_date && isValidDateStr(args.end_date) ? args.end_date : latest;
    return { from: shiftDateStr(to, -(days - 1)), to, single: days === 1 };
  }

  function downsample(arr, maxLen) {
    if (arr.length <= maxLen) return arr;
    const out = [];
    const step = (arr.length - 1) / (maxLen - 1);
    for (let i = 0; i < maxLen; i++) out.push(arr[Math.round(i * step)]);
    return out;
  }

  async function callHubMcpTool(db, name, args = {}) {
    const [healthSnap, gangjiSnap, healthMeta, gangjiState] = await Promise.all([
      loadHealthSnapshot(db),
      latestSnapshot(db).catch(() => null),
      getHealthMeta(db),
      db.prepare('SELECT key_hash IS NOT NULL AS configured, exported_at AS exportedAt, received_at AS receivedAt, workouts FROM gangji_state WHERE id = 1').first(),
    ]);
    const healthData = healthSnap?.data || null;
    const gangjiData = gangjiSnap?.backup || null;
    const daysList = (healthData?.days || []).slice().sort((a, b) => a.date.localeCompare(b.date));
    const availableDates = daysList.map(d => d.date);
    const hrIndex = buildHrIndex(healthData);
    const unifiedWorkouts = buildUnifiedWorkouts(healthData, gangjiData, hrIndex);
    const bodyComp = extractBodyComposition(healthData, gangjiData);

    if (name === 'get_health_sync_status') {
      return {
        timeZone: 'Asia/Shanghai',
        configured: Boolean(gangjiState?.configured),
        health: {
          hasData: Boolean(healthData),
          daysCount: daysList.length,
          earliestDate: availableDates[0] || null,
          latestDate: availableDates[availableDates.length - 1] || null,
          totalHrSamples: hrIndex.length,
          exportedAtLocal: healthMeta?.exportedAt ? shanghaiDateTimeFromMs(healthMeta.exportedAt) : null,
          receivedAtLocal: healthMeta?.receivedAt ? shanghaiDateTimeFromMs(healthMeta.receivedAt) : null,
        },
        gangji: {
          hasData: Boolean(gangjiData),
          workoutsCount: gangjiState?.workouts ?? 0,
          exerciseIdsVersion: gangjiData?.app?.exerciseIds ?? null,
          planRevision: gangjiData?.app?.planRevision ?? null,
          bodyMeasurementsCount: (gangjiData?.personal?.measurements || []).length,
          exportedAtLocal: gangjiState?.exportedAt ? shanghaiDateTimeFromMs(gangjiState.exportedAt) : null,
          receivedAtLocal: gangjiState?.receivedAt ? shanghaiDateTimeFromMs(gangjiState.receivedAt) : null,
        },
        unifiedWorkoutsCount: unifiedWorkouts.length,
      };
    }

    if (name === 'get_body_composition_overview') {
      const limit = Number.isInteger(args.limit) ? args.limit : 60;
      return {
        timeZone: 'Asia/Shanghai',
        count: bodyComp.count,
        latest: bodyComp.latest,
        records: bodyComp.records.slice(-limit).reverse(),
      };
    }

    if (!healthData && !gangjiData) {
      return { timeZone: 'Asia/Shanghai', message: '站点暂无同步数据，请在手机端完成一次同步后再查询。' };
    }

    if (name === 'get_health_summary') {
      const range = resolveDateFilter(args, availableDates, 7, 60);
      const matched = daysList.filter(d => d.date >= range.from && d.date <= range.to);
      const items = matched.map(d => ({
        date: d.date,
        steps: d.steps ?? null,
        distanceMeters: d.distanceMeters != null ? round1(d.distanceMeters) : null,
        activeCaloriesKcal: d.activeCaloriesKcal != null ? round1(d.activeCaloriesKcal) : null,
        restingHeartRateBpm: d.restingHeartRateBpm ?? null,
        spo2AvgPct: d.spo2Avg != null ? round1(d.spo2Avg) : null,
        spo2MinPct: d.spo2Min ?? null,
        weightKg: d.weightKg != null ? round1(d.weightKg) : null,
        hrvAvgMs: d.hrvAvgMs != null ? round1(d.hrvAvgMs) : null,
        sleep: d.sleep ? {
          startLocal: shanghaiDateTimeFromMs(d.sleep.startEpochSec * 1000),
          endLocal: shanghaiDateTimeFromMs(d.sleep.endEpochSec * 1000),
          totalMinutes: d.sleep.totalMinutes,
          totalHours: round2(d.sleep.totalMinutes / 60),
          deepMinutes: d.sleep.deepMinutes,
          lightMinutes: d.sleep.lightMinutes,
          remMinutes: d.sleep.remMinutes,
          awakeMinutes: d.sleep.awakeMinutes,
        } : null,
        heartRate: d.heartRate ? {
          avgBpm: d.heartRate.avg ?? null,
          minBpm: d.heartRate.min ?? null,
          maxBpm: d.heartRate.max ?? null,
          sampleCount: d.heartRate.count ?? (d.heartRate.samples?.length || 0),
        } : null,
        bodyMeasurement: bodyComp.records.find(r => r.date === d.date) || null,
        workouts: unifiedWorkouts.filter(w => w.date === d.date).map(w => ({
          id: w.id,
          source: w.source,
          name: w.name,
          durationMinutes: w.durationMinutes,
          totalVolumeKg: w.totalVolumeKg,
          workingSets: w.workingSets,
          avgHr: w.heartRateSummary?.avgBpm ?? w.miAvgHr ?? null,
          maxHr: w.heartRateSummary?.maxBpm ?? w.miMaxHr ?? null,
        })),
      }));
      return { timeZone: 'Asia/Shanghai', range: { from: range.from, to: range.to }, daysReturned: items.length, days: items };
    }

    if (name === 'get_sleep') {
      const range = resolveDateFilter(args, availableDates, 7, 30);
      const includeStages = args.include_stages !== undefined ? Boolean(args.include_stages) : range.single;
      const nights = daysList.filter(d => d.date >= range.from && d.date <= range.to && d.sleep).map(d => {
        const s = d.sleep;
        const tot = Math.max(1, s.totalMinutes || 1);
        const entry = {
          date: d.date,
          startLocal: shanghaiDateTimeFromMs(s.startEpochSec * 1000),
          endLocal: shanghaiDateTimeFromMs(s.endEpochSec * 1000),
          totalMinutes: s.totalMinutes,
          totalHours: round2(s.totalMinutes / 60),
          deepMinutes: s.deepMinutes,
          deepPct: round1((s.deepMinutes || 0) * 100 / tot),
          lightMinutes: s.lightMinutes,
          remMinutes: s.remMinutes,
          remPct: round1((s.remMinutes || 0) * 100 / tot),
          awakeMinutes: s.awakeMinutes,
        };
        if (includeStages && Array.isArray(s.stages)) {
          entry.stages = s.stages.map(st => ({
            start: shanghaiTimeFromMs(st.start * 1000),
            end: shanghaiTimeFromMs(st.end * 1000),
            minutes: Math.max(1, Math.round((st.end - st.start) / 60)),
            stage: st.stage,
          }));
        }
        return entry;
      });
      return { timeZone: 'Asia/Shanghai', range: { from: range.from, to: range.to }, nightsCount: nights.length, nights };
    }

    if (name === 'get_heart_rate') {
      let startSec;
      let endSec;
      if (args.start_time || args.end_time) {
        startSec = parseIsoOrEpochSec(args.start_time);
        endSec = parseIsoOrEpochSec(args.end_time);
        if (startSec === null || endSec === null || endSec < startSec) {
          throw new ToolError('INVALID_TIME', 'start_time 和 end_time 格式无效。');
        }
      } else {
        const d = args.date || availableDates[availableDates.length - 1] || todayShanghai();
        startSec = shanghaiDayStartSec(d);
        if (startSec === null) throw new ToolError('INVALID_DATE', 'date 必须为 YYYY-MM-DD 格式。');
        endSec = startSec + 86399;
      }
      const samples = sliceHr(hrIndex, startSec, endSec);
      const sampled = downsample(samples, Number.isInteger(args.max_samples) ? args.max_samples : 200)
        .map(s => ({ time: shanghaiDateTimeFromMs(s.ts * 1000), epochSec: s.ts, bpm: s.bpm }));
      return {
        timeZone: 'Asia/Shanghai',
        startLocal: shanghaiDateTimeFromMs(startSec * 1000),
        endLocal: shanghaiDateTimeFromMs(endSec * 1000),
        summary: summarizeHr(samples),
        totalSamples: samples.length,
        samples: sampled,
      };
    }

    if (name === 'get_recovery_metrics') {
      const range = resolveDateFilter(args, availableDates, 14, 60);
      const allRhr = daysList.map(d => d.restingHeartRateBpm).filter(v => Number.isFinite(v));
      const baselineRhr = allRhr.length ? round1(allRhr.reduce((a, b) => a + b, 0) / allRhr.length) : null;
      const rows = daysList.filter(d => d.date >= range.from && d.date <= range.to).map(d => {
        const dw = unifiedWorkouts.filter(w => w.date === d.date);
        return {
          date: d.date,
          sleepHours: d.sleep ? round2(d.sleep.totalMinutes / 60) : null,
          deepMinutes: d.sleep?.deepMinutes ?? null,
          remMinutes: d.sleep?.remMinutes ?? null,
          restingHeartRateBpm: d.restingHeartRateBpm ?? null,
          rhrVsBaselineBpm: (d.restingHeartRateBpm != null && baselineRhr != null) ? round1(d.restingHeartRateBpm - baselineRhr) : null,
          hrvAvgMs: d.hrvAvgMs ?? null,
          spo2AvgPct: d.spo2Avg != null ? round1(d.spo2Avg) : null,
          steps: d.steps ?? null,
          workoutCount: dw.length,
          workoutVolumeKg: round1(dw.reduce((s, w) => s + (w.totalVolumeKg || 0), 0)),
        };
      });
      return { timeZone: 'Asia/Shanghai', range: { from: range.from, to: range.to }, baselineRestingHeartRateBpm: baselineRhr, days: rows };
    }

    if (name === 'get_exercise_heart_rate') {
      const target = args.workout_id
        ? unifiedWorkouts.find(w => w.id === args.workout_id || w.sessionId === args.workout_id)
        : (args.date ? unifiedWorkouts.find(w => w.date === args.date) : unifiedWorkouts[0]);
      if (!target) throw new ToolError('NOT_FOUND', '未找到对应的训练记录。');
      return matchExerciseHeartRate(target, hrIndex);
    }

    if (name === 'get_health_workout_fusion') {
      let filtered = unifiedWorkouts;
      if (args.from || args.to) {
        filtered = filtered.filter(w => w.date >= (args.from || '1970-01-01') && w.date <= (args.to || '2999-12-31'));
      } else if (args.days) {
        const latest = unifiedWorkouts[0]?.date || todayShanghai();
        filtered = filtered.filter(w => w.date >= shiftDateStr(latest, -(args.days - 1)));
      }
      const limit = Number.isInteger(args.limit) ? args.limit : 30;
      return {
        timeZone: 'Asia/Shanghai',
        totalMatched: filtered.length,
        workouts: filtered.slice(0, limit).map(w => {
          const dh = daysList.find(d => d.date === w.date);
          return {
            id: w.id,
            source: w.source,
            date: w.date,
            name: w.name,
            startedLocal: w.startedLocal,
            endedLocal: w.endedLocal,
            durationMinutes: w.durationMinutes,
            exerciseCount: w.exercises.length,
            workingSets: w.workingSets,
            totalVolumeKg: w.totalVolumeKg,
            sessionNote: w.sessionNote || null,
            heartRate: w.heartRateSummary
              ? { avgBpm: w.heartRateSummary.avgBpm, maxBpm: w.heartRateSummary.maxBpm, samples: w.heartRateSummary.sampleCount }
              : (w.miAvgHr ? { avgBpm: w.miAvgHr, maxBpm: w.miMaxHr } : null),
            sameDaySleepHours: dh?.sleep ? round2(dh.sleep.totalMinutes / 60) : null,
            sameDayRhrBpm: dh?.restingHeartRateBpm ?? null,
          };
        }),
      };
    }

    if (name === 'get_health_training_correlation') {
      const weeks = Number.isInteger(args.weeks) ? args.weeks : 4;
      const anchor = unifiedWorkouts[0]?.date || availableDates[availableDates.length - 1] || todayShanghai();
      const startDate = shiftDateStr(anchor, -(weeks * 7 - 1));
      const inWindow = unifiedWorkouts.filter(w => w.date >= startDate && w.date <= anchor);
      const weekly = [];
      for (let i = 0; i < weeks; i++) {
        const wTo = shiftDateStr(anchor, -i * 7);
        const wFrom = shiftDateStr(wTo, -6);
        const ww = inWindow.filter(w => w.date >= wFrom && w.date <= wTo);
        const wd = daysList.filter(d => d.date >= wFrom && d.date <= wTo);
        const sl = wd.filter(d => d.sleep).map(d => d.sleep.totalMinutes / 60);
        const rh = wd.map(d => d.restingHeartRateBpm).filter(v => Number.isFinite(v));
        weekly.unshift({
          from: wFrom,
          to: wTo,
          workoutCount: ww.length,
          totalVolumeKg: round1(ww.reduce((s, w) => s + (w.totalVolumeKg || 0), 0)),
          workingSets: ww.reduce((s, w) => s + (w.workingSets || 0), 0),
          avgSleepHours: sl.length ? round2(sl.reduce((a, b) => a + b, 0) / sl.length) : null,
          avgRestingHeartRateBpm: rh.length ? round1(rh.reduce((a, b) => a + b, 0) / rh.length) : null,
        });
      }
      const q = args.exercise_name?.trim().toLowerCase() || '';
      let exerciseProgression = null;
      if (q) {
        const sessions = [];
        for (const w of inWindow.slice().reverse()) {
          const exs = w.exercises.filter(ex => ex.name.toLowerCase().includes(q));
          if (!exs.length) continue;
          let maxW = 0;
          let best1Rm = 0;
          let vol = 0;
          for (const ex of exs) {
            for (const s of ex.sets) {
              if (!s.done) continue;
              vol += s.volumeKg || 0;
              if (s.setType === 'warmup') continue;
              if (s.weightKg > maxW) maxW = s.weightKg;
              const est = estimateEpley1Rm(s.weightKg, s.reps);
              if (est && est > best1Rm) best1Rm = est;
            }
          }
          const dh = daysList.find(d => d.date === w.date);
          sessions.push({
            date: w.date,
            workoutName: w.name,
            maxWeightKg: maxW,
            estimated1RmKg: best1Rm || null,
            exerciseVolumeKg: round1(vol),
            sessionAvgHr: w.heartRateSummary?.avgBpm ?? w.miAvgHr ?? null,
            priorNightSleepHours: dh?.sleep ? round2(dh.sleep.totalMinutes / 60) : null,
            morningRhrBpm: dh?.restingHeartRateBpm ?? null,
          });
        }
        exerciseProgression = { query: args.exercise_name, sessionsCount: sessions.length, sessions };
      }
      return { timeZone: 'Asia/Shanghai', range: { from: startDate, to: anchor }, weeks, weeklySummary: weekly, exerciseProgression };
    }

    throw new ToolError('UNKNOWN_TOOL', `未知健康工具：${name}`);
  }

  async function handleHubRest(request, db, endpoint) {
    try {
      const url = new URL(request.url);
      if (url.protocol !== 'https:' || request.headers.has('oai-authenticated-user-id')) {
        return json({ ok: false, error: 'unauthorized', message: '上传密钥无效或已作废。' }, 401);
      }
      const keyHash = await uploadHash(request);
      const gangjiSt = keyHash && await uploadStatus(db, keyHash);
      if (!gangjiSt) return json({ ok: false, error: 'unauthorized', message: '上传密钥无效或已作废。' }, 401);

      if (endpoint === 'hub-status') {
        if (request.method !== 'GET') return json({ ok: false, error: 'method_not_allowed' }, 405);
        const hm = await getHealthMeta(db);
        return json({
          ok: true,
          timeZone: 'Asia/Shanghai',
          health: { exportedAt: hm?.exportedAt ?? null, receivedAt: hm?.receivedAt ?? null, days: hm?.days ?? 0 },
          gangji: { exportedAt: gangjiSt.exportedAt ?? null, receivedAt: gangjiSt.receivedAt ?? null, workouts: gangjiSt.workouts ?? 0 },
        });
      }

      if (endpoint === 'hub-health') {
        if (request.method === 'DELETE') {
          const ok = await deleteHealthSnapshot(db, keyHash);
          return ok ? json({ ok: true }) : json({ ok: false, error: 'unauthorized' }, 401);
        }
        if (request.method !== 'PUT' && request.method !== 'POST') return json({ ok: false, error: 'method_not_allowed' }, 405);
        const enc = (request.headers.get('Content-Encoding') ?? '').trim().toLowerCase();
        const rawBytes = await readStreamBytes(request.body, HUB_MAX_COMPRESSED);
        let data;
        let compressed;
        if (enc === 'gzip') {
          data = await gunzipToJson(rawBytes);
          compressed = rawBytes;
        } else {
          const text = new TextDecoder('utf-8', { fatal: true }).decode(rawBytes);
          data = JSON.parse(text);
          compressed = await gzipText(text);
        }
        if (!isPlainObject(data) || data.format !== 'mi-health-hub' || !Array.isArray(data.days) || !Number.isSafeInteger(data.exportedAt)) {
          return json({ ok: false, error: 'invalid_payload', message: '小米健康快照格式无效。' }, 400);
        }
        let finalData = data;
        let finalCompressed = compressed;
        if (data.merge === true) {
          const existing = await loadHealthSnapshot(db);
          if (existing?.data) {
            finalData = mergeHealthSnapshots(existing.data, data);
            finalCompressed = await gzipText(JSON.stringify(finalData));
          }
        }
        const receivedAt = Date.now();
        const outcome = await storeHealthSnapshot(db, keyHash, finalData.exportedAt, finalData.days.length, finalCompressed, receivedAt);
        if (outcome === 'saved') {
          return json({ ok: true, exportedAt: finalData.exportedAt, receivedAt, days: finalData.days.length, workouts: (finalData.workouts || []).length });
        }
        if (outcome === 'stale') return json({ ok: false, error: 'stale', message: '服务器已有更新的快照。' }, 409);
        return json({ ok: false, error: 'unauthorized' }, 401);
      }

      if (endpoint === 'hub-export') {
        if (request.method !== 'GET') return json({ ok: false, error: 'method_not_allowed' }, 405);
        const hs = await loadHealthSnapshot(db);
        if (!hs) return json({ ok: true, timeZone: 'Asia/Shanghai', days: [], workouts: [] });
        const from = url.searchParams.get('from');
        const to = url.searchParams.get('to');
        const includeHr = url.searchParams.get('include_hr') !== 'false';
        let days = hs.data.days || [];
        if (from && isValidDateStr(from)) days = days.filter(d => d.date >= from);
        if (to && isValidDateStr(to)) days = days.filter(d => d.date <= to);
        if (!includeHr) {
          days = days.map(d => {
            if (!d?.heartRate) return d;
            const { samples: _omit, ...hrSummary } = d.heartRate;
            return { ...d, heartRate: hrSummary };
          });
        }
        return json({ ok: true, timeZone: 'Asia/Shanghai', exportedAt: hs.exportedAt, receivedAt: hs.receivedAt, days, workouts: hs.data.workouts || [] });
      }

      if (endpoint === 'hub-gangji-export') {
        if (request.method !== 'GET') return json({ ok: false, error: 'method_not_allowed' }, 405);
        const gs = await latestSnapshot(db).catch(() => null);
        if (!gs) return json({ ok: true, timeZone: 'Asia/Shanghai', hasData: false, exportedAt: null, receivedAt: null, backup: null });
        return json({
          ok: true,
          timeZone: 'Asia/Shanghai',
          hasData: true,
          exportedAt: gs.backup?.exportedAt ?? null,
          receivedAt: gs.receivedAt ?? null,
          backup: gs.backup,
        });
      }

      return json({ ok: false, error: 'method_not_allowed' }, 405);
    } catch (e) {
      if (e?.message === 'too_large') return json({ ok: false, error: 'too_large' }, 413);
      return json({ ok: false, error: 'invalid_payload', message: '请求处理失败。' }, 400);
    }
  }

  return {
    hubMcpTools,
    hubToolNames,
    callHubMcpTool,
    handleHubRest,
    extraInstructions:
      ' 本站点同时集成小米运动健康生理数据中心（步数/睡眠分期/全天逐分钟心率/静息心率/血氧/夜间HRV/体重），' +
      '可用 get_health_summary、get_sleep、get_heart_rate、get_recovery_metrics、get_exercise_heart_rate、' +
      'get_health_workout_fusion、get_health_training_correlation、get_body_composition_overview、get_health_sync_status 进行跨源分析。',
  };
})({ ownerAccess, uploadHash, uploadStatus, latestSnapshot, headers, json, ToolError });

export default {
  async fetch(request, env) {
    const { pathname } = new URL(request.url);
    if (pathname === '/hub/v1/status') return __MI_HUB__.handleHubRest(request, env.DB, 'hub-status');
    if (pathname === '/hub/v1/health') return __MI_HUB__.handleHubRest(request, env.DB, 'hub-health');
    if (pathname === '/hub/v1/health/export') return __MI_HUB__.handleHubRest(request, env.DB, 'hub-export');
    if (pathname === '/hub/v1/gangji/export') return __MI_HUB__.handleHubRest(request, env.DB, 'hub-gangji-export');

    if (pathname === '/mcp' && request.method === 'POST') {
      const cloned = request.clone();
      let msg = null;
      try {
        msg = await cloned.json();
      } catch {
        // Let Gangji MCP handler emit standard JSON-RPC parse error
      }
      if (msg && msg.jsonrpc === '2.0' && msg.id != null) {
        if (msg.method === 'tools/list') {
          const resp = await __GANGJI_DEFAULT__.fetch(request, env);
          if (resp.ok) {
            const payload = await resp.json();
            if (payload?.result?.tools) {
              payload.result.tools = [...payload.result.tools, ...__MI_HUB__.hubMcpTools];
              return json(payload);
            }
          }
          return resp;
        }
        if (msg.method === 'initialize' || msg.method === 'server/discover') {
          const resp = await __GANGJI_DEFAULT__.fetch(request, env);
          if (resp.ok) {
            const payload = await resp.json();
            if (payload?.result?.instructions) {
              payload.result.instructions += __MI_HUB__.extraInstructions;
              if (payload.result.serverInfo) {
                payload.result.serverInfo.title = '来硬的 × 小米个人运动健康数据中心';
              }
              return json(payload);
            }
          }
          return resp;
        }
        if (msg.method === 'tools/call' && __MI_HUB__.hubToolNames.has(msg.params?.name)) {
          const origin = request.headers.get('Origin');
          if (origin && origin !== new URL(request.url).origin && origin !== 'https://chatgpt.com') {
            return new Response(null, { status: 403, headers });
          }
          const ownerHash = await ownerAccess(env.DB, request);
          if (!ownerHash) return new Response(null, { status: 401, headers });
          try {
            const data = await __MI_HUB__.callHubMcpTool(env.DB, msg.params.name, msg.params.arguments || {});
            return json({ jsonrpc: '2.0', id: msg.id, result: toolResult(data) });
          } catch (failure) {
            const details = failure instanceof ToolError
              ? { code: failure.code, message: failure.message }
              : { code: 'INTERNAL_ERROR', message: '读取健康数据时出错，请稍后重试。' };
            return json({ jsonrpc: '2.0', id: msg.id, result: toolResult({ error: details }, true) });
          }
        }
      }
    }

    return __GANGJI_DEFAULT__.fetch(request, env);
  },
};
