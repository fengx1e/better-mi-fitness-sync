class ToolError extends Error {
  constructor(code, message) {
    super(message);
    this.code = code;
  }
}

const dateProp = { type: 'string', pattern: '^[0-9]{4}-[0-9]{2}-[0-9]{2}$', description: '北京时间日期，格式 YYYY-MM-DD' };

const mcpTools = [
  {
    name: 'get_health_summary',
    title: '查询每日健康汇总',
    description: '按北京时间（Asia/Shanghai）查询单日或日期范围（最多 60 天）的小米健康汇总，包括步数、距离、活动热量、睡眠时长及分期、心率均值/区间、静息心率、血氧、体重、HRV 与当日训练概况。',
    inputSchema: {
      type: 'object',
      properties: {
        date: dateProp,
        from: { ...dateProp, description: '开始日期（YYYY-MM-DD，与 to 配合查询范围）' },
        to: { ...dateProp, description: '结束日期（YYYY-MM-DD，省略时默认同 from 或最新日期）' },
        days: { type: 'integer', minimum: 1, maximum: 60, description: '未指定日期时，查询最近 N 天（默认 7 天）' },
      },
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'get_sleep',
    title: '查询睡眠分期与详情',
    description: '按北京时间查询单日或最近 N 天的睡眠入睡/起床时间、总时长、深睡/浅睡/REM/清醒分钟数与占比，单日查询可返回详细睡眠分期。',
    inputSchema: {
      type: 'object',
      properties: {
        date: dateProp,
        from: dateProp,
        to: dateProp,
        days: { type: 'integer', minimum: 1, maximum: 30 },
        include_stages: { type: 'boolean', description: '是否返回逐段睡眠分期明细（默认单日查询为 true）' },
      },
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'get_heart_rate',
    title: '查询心率曲线与统计',
    description: '查询指定日期（YYYY-MM-DD）或指定北京时间区间（start_time / end_time，如 2026-12-07 19:30:00）的心率均值、最低/最高心率、心率区间分布及采样点序列。',
    inputSchema: {
      type: 'object',
      properties: {
        date: dateProp,
        start_time: { type: 'string', description: '开始时间（北京时间 YYYY-MM-DD HH:mm:ss 或 ISO-8601）' },
        end_time: { type: 'string', description: '结束时间（北京时间 YYYY-MM-DD HH:mm:ss 或 ISO-8601）' },
        max_samples: { type: 'integer', minimum: 10, maximum: 500, description: '最多返回采样点数（默认 200，超出时等距抽样）' },
      },
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'get_recovery_metrics',
    title: '查询恢复与疲劳趋势',
    description: '综合分析最近 N 天（默认 14 天）的睡眠时长、深睡/REM 占比、静息心率（及个人基线差值）、血氧、HRV、步数与当日训练负荷，用于评估恢复状态。',
    inputSchema: {
      type: 'object',
      properties: {
        days: { type: 'integer', minimum: 3, maximum: 60 },
        end_date: dateProp,
      },
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'get_workout_history',
    title: '查询训练历史（融合力量训练与手表心率）',
    description: '按日期范围或最近 N 天返回融合后的训练历史（合并「来硬的」力量训练、本地训练记录与小米手表运动记录），附带总容量、组数及自动匹配的同期手表平均/峰值心率。',
    inputSchema: {
      type: 'object',
      properties: {
        from: dateProp,
        to: dateProp,
        days: { type: 'integer', minimum: 1, maximum: 90 },
        limit: { type: 'integer', minimum: 1, maximum: 100 },
      },
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'get_workout_detail',
    title: '查询单次训练明细',
    description: '按 workout_id 或日期查看单次训练的完整动作清单、每组重量（kg）、次数、RPE、组类型、容量及匹配到的小米手表心率与热量。',
    inputSchema: {
      type: 'object',
      properties: {
        workout_id: { type: 'string', description: '从 get_workout_history 返回的训练 ID' },
        date: dateProp,
      },
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'get_exercise_heart_rate',
    title: '查询训练动作与每组心率恢复',
    description: '将某次训练的每个动作/每组时间段与小米手表连续心率曲线精确对齐，输出每组峰值心率、休息 60 秒后心率回落及完整训练心率时间轴。',
    inputSchema: {
      type: 'object',
      properties: {
        workout_id: { type: 'string', description: '训练 ID（与 date 二选一）' },
        date: dateProp,
      },
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'get_training_trends',
    title: '查询训练进步与睡眠/心率关联趋势',
    description: '分析近 N 周（默认 4 周）的每周训练次数、总容量、指定动作（如“卧推”“深蹲”）的最大重量与估算 1RM 趋势，并对照同期睡眠与静息心率变化。',
    inputSchema: {
      type: 'object',
      properties: {
        weeks: { type: 'integer', minimum: 1, maximum: 24 },
        exercise_name: { type: 'string', description: '可选：按关键词筛选特定动作（例如“卧推”“深蹲”）追踪力量进步' },
      },
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'search_workouts',
    title: '按动作或标题搜索历史训练',
    description: '按关键词搜索包含特定动作名称（如“卧推”“引体”“硬拉”）或训练标题的历史记录，返回对应日期、重量、次数与同期心率。',
    inputSchema: {
      type: 'object',
      properties: {
        query: { type: 'string', minLength: 1, maxLength: 80, description: '动作名称或训练名称关键词' },
        limit: { type: 'integer', minimum: 1, maximum: 50 },
      },
      required: ['query'],
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: 'get_sync_status',
    title: '查询数据同步状态与覆盖范围',
    description: '查看小米健康数据与「来硬的」训练备份的最新同步时间（北京时间）、覆盖起止日期、总天数、总训练数与心率采样覆盖情况。',
    inputSchema: {
      type: 'object',
      properties: {},
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
];

function resolveDateFilter(args, availableDates, defaultDays = 7, maxDays = 60) {
  const latest = availableDates.length ? availableDates[availableDates.length - 1] : todayShanghai();
  if (args.date) {
    if (!isValidDateStr(args.date)) throw new ToolError('INVALID_DATE', 'date 必须为 YYYY-MM-DD 格式。');
    return { from: args.date, to: args.date, single: true };
  }
  if (args.from) {
    if (!isValidDateStr(args.from)) throw new ToolError('INVALID_DATE', 'from 必须为 YYYY-MM-DD 格式。');
    const to = args.to || args.from;
    if (!isValidDateStr(to)) throw new ToolError('INVALID_DATE', 'to 必须为 YYYY-MM-DD 格式。');
    if (!enumerateDates(args.from, to, maxDays)) {
      throw new ToolError('INVALID_RANGE', `日期范围无效或超过 ${maxDays} 天上限。`);
    }
    return { from: args.from, to, single: args.from === to };
  }
  const days = Number.isInteger(args.days) ? Math.min(Math.max(args.days, 1), maxDays) : defaultDays;
  const to = args.end_date && isValidDateStr(args.end_date) ? args.end_date : latest;
  const from = shiftDateStr(to, -(days - 1));
  return { from, to, single: days === 1 };
}

function summarizeDayForOutput(d, workoutsOnDay) {
  const sleep = d.sleep
    ? {
        startLocal: shanghaiDateTimeFromMs(d.sleep.startEpochSec * 1000),
        endLocal: shanghaiDateTimeFromMs(d.sleep.endEpochSec * 1000),
        totalMinutes: d.sleep.totalMinutes,
        totalHours: round2(d.sleep.totalMinutes / 60),
        deepMinutes: d.sleep.deepMinutes,
        lightMinutes: d.sleep.lightMinutes,
        remMinutes: d.sleep.remMinutes,
        awakeMinutes: d.sleep.awakeMinutes,
      }
    : null;
  const hr = d.heartRate
    ? {
        avgBpm: d.heartRate.avg ?? null,
        minBpm: d.heartRate.min ?? null,
        maxBpm: d.heartRate.max ?? null,
        sampleCount: d.heartRate.count ?? (d.heartRate.samples?.length || 0),
      }
    : null;
  return {
    date: d.date,
    steps: d.steps ?? null,
    distanceMeters: d.distanceMeters != null ? round1(d.distanceMeters) : null,
    activeCaloriesKcal: d.activeCaloriesKcal != null ? round1(d.activeCaloriesKcal) : null,
    restingHeartRateBpm: d.restingHeartRateBpm ?? null,
    spo2AvgPct: d.spo2Avg != null ? round1(d.spo2Avg) : null,
    spo2MinPct: d.spo2Min ?? null,
    weightKg: d.weightKg != null ? round1(d.weightKg) : null,
    hrvAvgMs: d.hrvAvgMs != null ? round1(d.hrvAvgMs) : null,
    sleep,
    heartRate: hr,
    workouts: workoutsOnDay.map(w => ({
      id: w.id,
      source: w.source,
      name: w.name,
      durationMinutes: w.durationMinutes,
      totalVolumeKg: w.totalVolumeKg,
      completedSets: w.completedSets,
      avgHr: w.heartRateSummary?.avgBpm ?? w.miAvgHr ?? null,
      maxHr: w.heartRateSummary?.maxBpm ?? w.miMaxHr ?? null,
      caloriesKcal: w.miCaloriesKcal ?? null,
    })),
  };
}

function downsample(arr, maxLen) {
  if (arr.length <= maxLen) return arr;
  const out = [];
  const step = (arr.length - 1) / (maxLen - 1);
  for (let i = 0; i < maxLen; i++) {
    out.push(arr[Math.round(i * step)]);
  }
  return out;
}

async function callHubTool(db, name, args = {}) {
  const [healthSnap, gangjiSnap, state] = await Promise.all([
    loadSnapshot(db, 'health'),
    loadSnapshot(db, 'gangji'),
    getHubStatusForOwner(db),
  ]);
  const healthData = healthSnap?.data || null;
  const gangjiData = gangjiSnap?.data || null;
  const daysList = (healthData?.days || []).slice().sort((a, b) => a.date.localeCompare(b.date));
  const availableDates = daysList.map(d => d.date);
  const hrIndex = buildHrIndex(healthData);
  const unifiedWorkouts = buildUnifiedWorkouts(healthData, gangjiData, hrIndex);

  if (name === 'get_sync_status') {
    const workoutDates = unifiedWorkouts.map(w => w.date).sort();
    return {
      timeZone: 'Asia/Shanghai',
      configured: Boolean(state?.configured),
      health: {
        hasData: Boolean(healthData),
        daysCount: daysList.length,
        earliestDate: availableDates[0] || null,
        latestDate: availableDates[availableDates.length - 1] || null,
        totalHrSamples: hrIndex.length,
        exportedAtLocal: healthSnap?.exportedAt ? shanghaiDateTimeFromMs(healthSnap.exportedAt) : null,
        receivedAtLocal: healthSnap?.receivedAt ? shanghaiDateTimeFromMs(healthSnap.receivedAt) : null,
        source: healthData?.source || null,
      },
      gangji: {
        hasData: Boolean(gangjiData),
        workoutsCount: (gangjiData?.history || []).length,
        exportedAtLocal: gangjiSnap?.exportedAt ? shanghaiDateTimeFromMs(gangjiSnap.exportedAt) : null,
        receivedAtLocal: gangjiSnap?.receivedAt ? shanghaiDateTimeFromMs(gangjiSnap.receivedAt) : null,
      },
      unifiedWorkoutsCount: unifiedWorkouts.length,
      workoutDateRange: workoutDates.length ? [workoutDates[0], workoutDates[workoutDates.length - 1]] : null,
    };
  }

  if (!healthData && !gangjiData) {
    return {
      timeZone: 'Asia/Shanghai',
      message: '站点暂无同步数据。请在手机端完成一次同步后再查询。',
    };
  }

  switch (name) {
    case 'get_health_summary': {
      const range = resolveDateFilter(args, availableDates, 7, 60);
      const matched = daysList.filter(d => d.date >= range.from && d.date <= range.to);
      const items = matched.map(d =>
        summarizeDayForOutput(d, unifiedWorkouts.filter(w => w.date === d.date)),
      );
      const avgSteps = items.filter(x => x.steps != null).length
        ? Math.round(items.reduce((s, x) => s + (x.steps || 0), 0) / items.filter(x => x.steps != null).length)
        : null;
      const sleepDays = items.filter(x => x.sleep != null);
      const avgSleepHours = sleepDays.length
        ? round2(sleepDays.reduce((s, x) => s + x.sleep.totalHours, 0) / sleepDays.length)
        : null;
      const rhrDays = items.filter(x => x.restingHeartRateBpm != null);
      const avgRhr = rhrDays.length
        ? round1(rhrDays.reduce((s, x) => s + x.restingHeartRateBpm, 0) / rhrDays.length)
        : null;
      return {
        timeZone: 'Asia/Shanghai',
        range: { from: range.from, to: range.to },
        daysReturned: items.length,
        periodAverages: { avgSteps, avgSleepHours, avgRestingHeartRateBpm: avgRhr },
        days: items,
      };
    }

    case 'get_sleep': {
      const range = resolveDateFilter(args, availableDates, 7, 30);
      const includeStages = args.include_stages !== undefined ? Boolean(args.include_stages) : range.single;
      const matched = daysList.filter(d => d.date >= range.from && d.date <= range.to && d.sleep);
      const nights = matched.map(d => {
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
      return {
        timeZone: 'Asia/Shanghai',
        range: { from: range.from, to: range.to },
        nightsCount: nights.length,
        avgHours: nights.length ? round2(nights.reduce((a, n) => a + n.totalHours, 0) / nights.length) : null,
        nights,
      };
    }

    case 'get_heart_rate': {
      let startSec;
      let endSec;
      if (args.start_time || args.end_time) {
        startSec = parseIsoOrEpochSec(args.start_time);
        endSec = parseIsoOrEpochSec(args.end_time);
        if (startSec === null || endSec === null || endSec < startSec) {
          throw new ToolError('INVALID_TIME', 'start_time 和 end_time 格式无效或结束早于开始。');
        }
        if (endSec - startSec > 7 * 86400) {
          throw new ToolError('RANGE_TOO_LARGE', '单次心率曲线查询跨度不能超过 7 天。');
        }
      } else {
        const d = args.date || availableDates[availableDates.length - 1] || todayShanghai();
        startSec = shanghaiDayStartSec(d);
        if (startSec === null) throw new ToolError('INVALID_DATE', 'date 必须为 YYYY-MM-DD 格式。');
        endSec = startSec + 86399;
      }
      const samples = sliceHr(hrIndex, startSec, endSec);
      const maxSamples = Number.isInteger(args.max_samples) ? args.max_samples : 200;
      const sampled = downsample(samples, maxSamples).map(s => ({
        time: shanghaiDateTimeFromMs(s.ts * 1000),
        epochSec: s.ts,
        bpm: s.bpm,
      }));
      return {
        timeZone: 'Asia/Shanghai',
        startLocal: shanghaiDateTimeFromMs(startSec * 1000),
        endLocal: shanghaiDateTimeFromMs(endSec * 1000),
        summary: summarizeHr(samples),
        totalSamples: samples.length,
        returnedSamples: sampled.length,
        samples: sampled,
      };
    }

    case 'get_recovery_metrics': {
      const range = resolveDateFilter(args, availableDates, 14, 60);
      const matched = daysList.filter(d => d.date >= range.from && d.date <= range.to);
      const allRhr = daysList.map(d => d.restingHeartRateBpm).filter(v => Number.isFinite(v));
      const baselineRhr = allRhr.length ? round1(allRhr.reduce((a, b) => a + b, 0) / allRhr.length) : null;
      const rows = matched.map(d => {
        const dayWorkouts = unifiedWorkouts.filter(w => w.date === d.date);
        const sleepH = d.sleep ? round2(d.sleep.totalMinutes / 60) : null;
        const rhrDelta = (d.restingHeartRateBpm != null && baselineRhr != null)
          ? round1(d.restingHeartRateBpm - baselineRhr)
          : null;
        return {
          date: d.date,
          sleepHours: sleepH,
          deepMinutes: d.sleep?.deepMinutes ?? null,
          remMinutes: d.sleep?.remMinutes ?? null,
          restingHeartRateBpm: d.restingHeartRateBpm ?? null,
          rhrVsBaselineBpm: rhrDelta,
          hrvAvgMs: d.hrvAvgMs ?? null,
          spo2AvgPct: d.spo2Avg != null ? round1(d.spo2Avg) : null,
          steps: d.steps ?? null,
          workoutCount: dayWorkouts.length,
          workoutVolumeKg: round1(dayWorkouts.reduce((s, w) => s + (w.totalVolumeKg || 0), 0)),
        };
      });
      return {
        timeZone: 'Asia/Shanghai',
        range: { from: range.from, to: range.to },
        baselineRestingHeartRateBpm: baselineRhr,
        days: rows,
      };
    }

    case 'get_workout_history': {
      let filtered = unifiedWorkouts;
      if (args.from || args.to) {
        const from = args.from || '1970-01-01';
        const to = args.to || '2999-12-31';
        filtered = filtered.filter(w => w.date >= from && w.date <= to);
      } else if (args.days) {
        const latest = unifiedWorkouts[0]?.date || availableDates[availableDates.length - 1] || todayShanghai();
        const from = shiftDateStr(latest, -(args.days - 1));
        filtered = filtered.filter(w => w.date >= from);
      }
      const limit = Number.isInteger(args.limit) ? args.limit : 30;
      const list = filtered.slice(0, limit).map(w => ({
        id: w.id,
        source: w.source,
        date: w.date,
        name: w.name,
        startedLocal: w.startedLocal,
        endedLocal: w.endedLocal,
        durationMinutes: w.durationMinutes,
        exerciseCount: w.exercises.length,
        completedSets: w.completedSets,
        totalVolumeKg: w.totalVolumeKg,
        caloriesKcal: w.miCaloriesKcal,
        heartRate: w.heartRateSummary
          ? { avgBpm: w.heartRateSummary.avgBpm, maxBpm: w.heartRateSummary.maxBpm, samples: w.heartRateSummary.sampleCount }
          : (w.miAvgHr ? { avgBpm: w.miAvgHr, maxBpm: w.miMaxHr, source: 'mi_workout_summary' } : null),
      }));
      return {
        timeZone: 'Asia/Shanghai',
        totalMatched: filtered.length,
        returned: list.length,
        workouts: list,
      };
    }

    case 'get_workout_detail': {
      let target;
      if (args.workout_id) {
        target = unifiedWorkouts.find(w => w.id === args.workout_id || w.sessionId === args.workout_id);
      } else if (args.date) {
        target = unifiedWorkouts.find(w => w.date === args.date);
      } else {
        target = unifiedWorkouts[0];
      }
      if (!target) throw new ToolError('NOT_FOUND', '未找到对应的训练记录。');
      const dayHealth = daysList.find(d => d.date === target.date);
      return {
        timeZone: 'Asia/Shanghai',
        workout: target,
        sameDayContext: dayHealth
          ? {
              sleepHours: dayHealth.sleep ? round2(dayHealth.sleep.totalMinutes / 60) : null,
              restingHeartRateBpm: dayHealth.restingHeartRateBpm ?? null,
              steps: dayHealth.steps ?? null,
            }
          : null,
      };
    }

    case 'get_exercise_heart_rate': {
      let target;
      if (args.workout_id) {
        target = unifiedWorkouts.find(w => w.id === args.workout_id || w.sessionId === args.workout_id);
      } else if (args.date) {
        target = unifiedWorkouts.find(w => w.date === args.date);
      } else {
        target = unifiedWorkouts[0];
      }
      if (!target) throw new ToolError('NOT_FOUND', '未找到对应的训练记录。');
      return matchExerciseHeartRate(target, hrIndex);
    }

    case 'get_training_trends': {
      const weeks = Number.isInteger(args.weeks) ? args.weeks : 4;
      const anchor = unifiedWorkouts[0]?.date || availableDates[availableDates.length - 1] || todayShanghai();
      const startDate = shiftDateStr(anchor, -(weeks * 7 - 1));
      const inWindow = unifiedWorkouts.filter(w => w.date >= startDate && w.date <= anchor);
      const q = args.exercise_name?.trim().toLowerCase() || '';

      // Group into 7-day rolling weekly buckets ending on anchor
      const weekly = [];
      for (let i = 0; i < weeks; i++) {
        const wTo = shiftDateStr(anchor, -i * 7);
        const wFrom = shiftDateStr(wTo, -6);
        const wWorkouts = inWindow.filter(w => w.date >= wFrom && w.date <= wTo);
        const wDays = daysList.filter(d => d.date >= wFrom && d.date <= wTo);
        const sleepList = wDays.filter(d => d.sleep).map(d => d.sleep.totalMinutes / 60);
        const rhrList = wDays.map(d => d.restingHeartRateBpm).filter(v => Number.isFinite(v));
        weekly.unshift({
          from: wFrom,
          to: wTo,
          workoutCount: wWorkouts.length,
          totalVolumeKg: round1(wWorkouts.reduce((s, w) => s + (w.totalVolumeKg || 0), 0)),
          totalSets: wWorkouts.reduce((s, w) => s + (w.completedSets || 0), 0),
          avgSleepHours: sleepList.length ? round2(sleepList.reduce((a, b) => a + b, 0) / sleepList.length) : null,
          avgRestingHeartRateBpm: rhrList.length ? round1(rhrList.reduce((a, b) => a + b, 0) / rhrList.length) : null,
        });
      }

      let exerciseProgression = null;
      if (q) {
        const sessions = [];
        for (const w of inWindow.slice().reverse()) {
          const matchedEx = w.exercises.filter(ex => ex.name.toLowerCase().includes(q));
          if (!matchedEx.length) continue;
          let maxWeight = 0;
          let best1Rm = 0;
          let vol = 0;
          for (const ex of matchedEx) {
            for (const s of ex.sets) {
              if (!s.done) continue;
              if (s.weightKg > maxWeight) maxWeight = s.weightKg;
              const est = estimateEpley1Rm(s.weightKg, s.reps);
              if (est && est > best1Rm) best1Rm = est;
              vol += s.volumeKg || 0;
            }
          }
          const dh = daysList.find(d => d.date === w.date);
          sessions.push({
            date: w.date,
            workoutId: w.id,
            workoutName: w.name,
            maxWeightKg: maxWeight,
            estimated1RmKg: best1Rm || null,
            exerciseVolumeKg: round1(vol),
            sessionAvgHr: w.heartRateSummary?.avgBpm ?? w.miAvgHr ?? null,
            sessionMaxHr: w.heartRateSummary?.maxBpm ?? w.miMaxHr ?? null,
            priorNightSleepHours: dh?.sleep ? round2(dh.sleep.totalMinutes / 60) : null,
            morningRhrBpm: dh?.restingHeartRateBpm ?? null,
          });
        }
        exerciseProgression = { query: args.exercise_name, sessionsCount: sessions.length, sessions };
      }

      return {
        timeZone: 'Asia/Shanghai',
        range: { from: startDate, to: anchor },
        weeks,
        weeklySummary: weekly,
        exerciseProgression,
      };
    }

    case 'search_workouts': {
      const q = String(args.query || '').trim().toLowerCase();
      if (!q) throw new ToolError('INVALID_QUERY', 'query 不能为空。');
      const limit = Number.isInteger(args.limit) ? args.limit : 20;
      const results = [];
      for (const w of unifiedWorkouts) {
        const titleMatch = w.name.toLowerCase().includes(q);
        const exMatches = w.exercises.filter(ex => ex.name.toLowerCase().includes(q));
        if (!titleMatch && !exMatches.length) continue;
        results.push({
          workoutId: w.id,
          date: w.date,
          name: w.name,
          source: w.source,
          durationMinutes: w.durationMinutes,
          totalVolumeKg: w.totalVolumeKg,
          avgHr: w.heartRateSummary?.avgBpm ?? w.miAvgHr ?? null,
          maxHr: w.heartRateSummary?.maxBpm ?? w.miMaxHr ?? null,
          matchedExercises: exMatches.map(ex => ({
            name: ex.name,
            sets: ex.sets.filter(s => s.done).map(s => `${s.weightKg}kg×${s.reps ?? (s.durationSec + 's')}`),
          })),
        });
        if (results.length >= limit) break;
      }
      return {
        timeZone: 'Asia/Shanghai',
        query: args.query,
        count: results.length,
        matches: results,
      };
    }

    default:
      throw new ToolError('UNKNOWN_TOOL', `未知工具：${name}`);
  }
}
