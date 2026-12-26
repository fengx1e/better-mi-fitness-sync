/**
 * Core Health + Fitness Data Fusion Engine (Asia/Shanghai UTC+8).
 * Combines Mi Fitness physiological data (steps, sleep, minute HR, RHR, SpO2, calories, distance, weight, HRV)
 * with LaiYingDe (v2, exerciseIds=2, planRevision=2) strength-training logs, body measurements & schedule.
 */

// Old payloads only have day HR. A sport-aware payload explicitly describes
// the watch coverage, including empty days. Never substitute day samples for it.
function sportIndexFor(healthData) {
  const records = [];
  let supported = false;
  for (const day of healthData?.days || []) {
    if (day?.sportHeartRateChecked === true) supported = true;
    if (!Array.isArray(day?.miWorkouts)) continue;
    for (const record of day.miWorkouts) {
      if (!Array.isArray(record?.heartRateRuns)) continue;
      supported = true;
      const start = record.startEpochSec, end = record.endEpochSec;
      if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start <= 0 || end <= start) continue;
      records.push({id: record.id || 'mi:' + start, start, end, runs: record.heartRateRuns});
    }
  }
  return supported ? records : null;
}

function visitSportSamples(record, first, last, visit) {
  const from = Math.max(first, record.start), to = Math.min(last, record.end);
  if (from > to) return;
  for (const run of record.runs) {
    const base = run?.startEpochSec;
    if (!Number.isSafeInteger(base) || base < record.start || base > to || !Array.isArray(run.bpm)) continue;
    const a = Math.max(0, from-base);
    const b = Math.min(run.bpm.length-1, to-base);
    for (let i = a; i <= b; i++) {
      const bpm = run.bpm[i];
      if (Number.isInteger(bpm) && bpm >= 25 && bpm <= 240) visit(base+i, bpm);
    }
  }
}

function workoutSamples(w, daily, sports) {
  const from = w.startedAtSec, to = w.endedAtSec;
  if (sports == null) return sliceHr(daily, from, to);
  const unique = new Map();
  for (const record of sports) {
    if (record.end <= from || record.start >= to || from >= to) continue;
    if (w.source === 'mi_fitness' && record.id !== w.id) continue;
    visitSportSamples(record, from, to, (ts, bpm) => unique.set(ts, bpm));
  }
  return Array.from(unique, ([ts,bpm]) => ({ts,bpm})).sort((a,b) => a.ts-b.ts);
}

// A new day summary, partial retry or an older phone must not erase detail
// for the same watch session. Explicit replacement is still supported via merge=false.
function mergeSportDay(oldDay, day) {
  if (!oldDay || !Array.isArray(oldDay.miWorkouts)) {
    return oldDay?.sportHeartRateChecked ? {...day, sportHeartRateChecked:true} : day;
  }
  const key = r => String(r?.id ?? r?.startEpochSec);
  const records = new Map(oldDay.miWorkouts.filter(r => r?.heartRateRuns?.length).map(r => [key(r),r]));
  const checked = oldDay.sportHeartRateChecked || oldDay.miWorkouts.some(r => Array.isArray(r?.heartRateRuns));
  if (!records.size && !checked) return day;
  for (const next of (Array.isArray(day.miWorkouts) ? day.miWorkouts : [])) {
    if (!next) continue;
    const prev = records.get(key(next));
    const keep = prev && prev.startEpochSec === next.startEpochSec && prev.endEpochSec === next.endEpochSec &&
      !next.heartRateRuns?.length && prev.avgHr === next.avgHr && prev.maxHr === next.maxHr;
    records.set(key(next), keep ? {...next, heartRateRuns:prev.heartRateRuns} : next);
  }
  return {...day, sportHeartRateChecked:true,
    miWorkouts:Array.from(records.values()).sort((a,b) => a.startEpochSec - b.startEpochSec)};
}

// Shared by the standalone and unified workers. Never mutate the stored snapshot.
function healthExport(snapshot, params) {
  const from = params.get('from'), to = params.get('to');
  const hasFrom = isValidDateStr(from), hasTo = isValidDateStr(to);
  const inRange = day => (!hasFrom || day >= from) && (!hasTo || day <= to);
  const includeHr = params.get('include_hr') !== 'false';
  const days = (snapshot.data.days || []).filter(d => inRange(d.date)).map(d => {
    const day = {...d};
    if (!includeHr && day.heartRate) {
      const {samples, ...hr} = day.heartRate;
      day.heartRate = hr;
    }
    if (Array.isArray(day.miWorkouts)) {
      day.miWorkouts = day.miWorkouts.filter(Boolean).map(({heartRateRuns, ...summary}) => summary);
    }
    return day;
  });
  const workouts = (snapshot.data.workouts || []).filter(w =>
    inRange(w.date || shanghaiDateFromMs(parseIsoOrEpochSec(w.startedAtSec ?? w.startedAt) * 1000)));
  const response = {ok:true, timeZone:'Asia/Shanghai', exportedAt:snapshot.exportedAt, receivedAt:snapshot.receivedAt, days, workouts};
  if (includeHr) {
    const sports = sportIndexFor(snapshot.data);
    if (sports) {
      const first = hasFrom ? shanghaiDayStartSec(from) : 0;
      const last = hasTo ? shanghaiDayStartSec(to)+86399 : Infinity;
      response.workoutHeartRate = [];
      for (const record of sports) {
        if (record.end < first || record.start > last) continue;
        const samples = [];
        visitSportSamples(record, first, last, (ts,bpm) => samples.push([ts,bpm]));
        response.workoutHeartRate.push({startEpochSec:record.start, endEpochSec:record.end, samples});
      }
    }
  }
  return response;
}

function buildHrIndex(healthData) {
  const all = [];
  for (const d of healthData?.days || []) {
    const samples = d?.heartRate?.samples;
    if (!Array.isArray(samples)) continue;
    for (const item of samples) {
      if (Array.isArray(item) && item.length >= 2) {
        const ts = Number(item[0]);
        const bpm = Number(item[1]);
        if (Number.isFinite(ts) && Number.isFinite(bpm) && bpm >= 25 && bpm <= 240) {
          all.push({ ts, bpm });
        }
      } else if (isPlainObject(item)) {
        const ts = Number(item.ts ?? item.timestamp);
        const bpm = Number(item.bpm);
        if (Number.isFinite(ts) && Number.isFinite(bpm) && bpm >= 25 && bpm <= 240) {
          all.push({ ts, bpm });
        }
      }
    }
  }
  all.sort((a, b) => a.ts - b.ts);
  const dedup = [];
  for (const s of all) {
    if (!dedup.length || dedup[dedup.length - 1].ts !== s.ts) {
      dedup.push(s);
    } else {
      dedup[dedup.length - 1] = s;
    }
  }
  return dedup;
}

function sliceHr(hrIndex, startSec, endSec) {
  if (!hrIndex.length || endSec < startSec) return [];
  let lo = 0;
  let hi = hrIndex.length;
  while (lo < hi) {
    const mid = (lo + hi) >> 1;
    if (hrIndex[mid].ts < startSec) lo = mid + 1;
    else hi = mid;
  }
  const out = [];
  for (let i = lo; i < hrIndex.length && hrIndex[i].ts <= endSec; i++) {
    out.push(hrIndex[i]);
  }
  return out;
}

function summarizeHr(samples) {
  if (!samples.length) return null;
  let sum = 0;
  let min = Infinity;
  let max = -Infinity;
  const zones = { below100: 0, z100_120: 0, z120_140: 0, z140_160: 0, above160: 0 };
  for (const s of samples) {
    sum += s.bpm;
    if (s.bpm < min) min = s.bpm;
    if (s.bpm > max) max = s.bpm;
    if (s.bpm < 100) zones.below100++;
    else if (s.bpm < 120) zones.z100_120++;
    else if (s.bpm < 140) zones.z120_140++;
    else if (s.bpm < 160) zones.z140_160++;
    else zones.above160++;
  }
  return {
    sampleCount: samples.length,
    avgBpm: round1(sum / samples.length),
    minBpm: min,
    maxBpm: max,
    zones,
  };
}

function computeVolumeKg(weightKg, reps, loadType = 'total', sides = 'both', setSide = null) {
  if (!Number.isFinite(weightKg) || weightKg <= 0 || !Number.isFinite(reps) || reps <= 0) return 0;
  const loadFactor = loadType === 'per_hand' ? 2 : 1;
  // Split-side rows ('L' / 'R') are stored individually so sideFactor = 1; unsplit single-side rows multiply by 2.
  const sideFactor = (sides === 'single' && !setSide) ? 2 : 1;
  return round1(weightKg * reps * loadFactor * sideFactor);
}

function estimateEpley1Rm(weightKg, reps) {
  if (!Number.isFinite(weightKg) || weightKg <= 0 || !Number.isFinite(reps) || reps <= 0) return null;
  if (reps === 1) return round1(weightKg);
  if (reps > 15) return null;
  return round1(weightKg * (1 + reps / 30));
}

function normalizeGangjiWorkout(w) {
  const startedSec = Math.floor((w.startedAt || 0) / 1000);
  const endedSec = Math.floor((w.endedAt || w.startedAt || 0) / 1000);
  const pausedSec = Math.max(0, Math.floor((w.pausedMs || 0) / 1000));
  const netDurationSec = Math.max(60, (endedSec - startedSec) - pausedSec);
  const date = shanghaiDateFromMs(w.startedAt || 0);
  const marks = isPlainObject(w.marks) ? w.marks : {};
  const notes = isPlainObject(w.notes) ? w.notes : {};
  let totalVolumeKg = 0;
  let completedSets = 0;
  let workingSets = 0;
  let totalSets = 0;

  // LaiYingDe v2 stores completed sets from swapped/removed exercises in `kept[]` alongside `moves[]`.
  const allGroups = [
    ...(Array.isArray(w.moves) ? w.moves : []),
    ...(Array.isArray(w.kept) ? w.kept : []),
  ];

  const exercises = allGroups.map((m, idx) => {
    const log = m.log || 'weight_reps';
    const load = m.load || 'total';
    const sides = m.sides || 'both';
    const sets = (m.sets || []).map((row, sIdx) => {
      const setId = row[0];
      const mark = isPlainObject(marks[String(setId)]) ? marks[String(setId)] : {};
      const weightKg = round1((Number(row[1]) || 0) / 10);
      const isTimed = log === 'time' || log === 'weight_time' || log === 'distance_time';
      const reps = isTimed ? null : (Number(row[2]) || 0);
      const durationSec = isTimed ? (Number(row[2]) || 0) : null;
      const done = Number(row[3]) === 1;
      const setType = mark.t || 'normal';
      const setSide = mark.side || null;
      totalSets++;
      if (done) {
        completedSets++;
        if (setType !== 'warmup') workingSets++;
      }
      // LaiYingDe 0.3.4+ rule: completed warm-up sets count toward volume, excluded from working sets & PRs.
      const vol = done && reps && log !== 'assisted_reps' && log !== 'reps'
        ? computeVolumeKg(weightKg, reps, load, sides, setSide)
        : 0;
      totalVolumeKg += vol;
      const setStartSec = parseIsoOrEpochSec(mark.startedAt ?? mark.startAt ?? mark.start);
      const setEndSec = Number.isSafeInteger(mark.at) && mark.at >= w.startedAt && mark.at <= w.endedAt && mark.at > 0 && mark.at <= 8_640_000_000_000_000
        ? mark.at / 1000
        : parseIsoOrEpochSec(mark.endedAt ?? mark.completedAt ?? mark.end);
      const restSec = Number.isFinite(Number(mark.rest ?? mark.restSeconds ?? m.rest))
        ? Number(mark.rest ?? mark.restSeconds ?? m.rest)
        : (w.restSeconds || 90);
      return {
        setId,
        setNumber: sIdx + 1,
        weightKg,
        reps,
        durationSec,
        distanceMeters: Number.isFinite(Number(mark.d)) ? Number(mark.d) : null,
        side: setSide,
        done,
        setType,
        rpe: Number.isFinite(Number(mark.rpe)) ? Number(mark.rpe) : null,
        volumeKg: vol,
        startedAtSec: setStartSec,
        endedAtSec: setEndSec,
        restSeconds: restSec,
      };
    });
    return {
      index: idx + 1,
      key: m.key || '',
      name: m.name || '未命名动作',
      log,
      load,
      sides,
      note: notes[m.key] || null,
      sets,
    };
  });

  return {
    id: `gangji:${w.session}`,
    source: 'gangji',
    sessionId: w.session,
    date,
    name: w.name || '力量训练',
    sportType: 'strength_training',
    startedAtSec: startedSec,
    endedAtSec: endedSec,
    pausedMinutes: Math.round(pausedSec / 60),
    startedLocal: shanghaiDateTimeFromMs(startedSec * 1000),
    endedLocal: shanghaiDateTimeFromMs(endedSec * 1000),
    durationMinutes: Math.max(1, Math.round(netDurationSec / 60)),
    totalVolumeKg: round1(totalVolumeKg),
    completedSets,
    workingSets,
    totalSets,
    sessionNote: typeof notes._session === 'string' && notes._session.trim() ? notes._session.trim() : null,
    exercises,
    miCaloriesKcal: null,
    miAvgHr: null,
    miMaxHr: null,
  };
}

function normalizeHubWorkout(w) {
  const startedSec = parseIsoOrEpochSec(w.startedAt ?? w.startedAtSec) || 0;
  const endedSec = parseIsoOrEpochSec(w.endedAt ?? w.endedAtSec) || startedSec;
  const date = w.date || shanghaiDateFromMs(startedSec * 1000);
  let totalVolumeKg = 0;
  let completedSets = 0;
  let workingSets = 0;
  let totalSets = 0;
  const exercises = (w.exercises || []).map((ex, idx) => {
    const sets = (ex.sets || []).map((s, sIdx) => {
      const done = s.done !== false;
      const setType = s.setType || 'normal';
      totalSets++;
      if (done) {
        completedSets++;
        if (setType !== 'warmup') workingSets++;
      }
      const weightKg = Number(s.weightKg ?? s.weight ?? 0);
      const reps = s.reps != null ? Number(s.reps) : null;
      const vol = done && reps ? computeVolumeKg(weightKg, reps, ex.load || 'total', ex.sides || 'both', s.side || null) : 0;
      totalVolumeKg += vol;
      return {
        setId: s.setId ?? (sIdx + 1),
        setNumber: sIdx + 1,
        weightKg,
        reps,
        durationSec: s.durationSec ?? null,
        distanceMeters: s.distanceMeters ?? null,
        side: s.side ?? null,
        done,
        setType,
        rpe: s.rpe ?? null,
        volumeKg: vol,
        startedAtSec: parseIsoOrEpochSec(s.startedAt ?? s.startedAtSec),
        endedAtSec: Number.isSafeInteger(s.completedAtMs) && s.completedAtMs > 0 ? s.completedAtMs / 1000
          : parseIsoOrEpochSec(s.endedAt ?? s.endedAtSec ?? s.completedAt),
        restSeconds: s.restSeconds ?? 90,
      };
    });
    return {
      index: idx + 1,
      key: ex.key || '',
      name: ex.name || '未命名动作',
      log: ex.log || 'weight_reps',
      load: ex.load || 'total',
      sides: ex.sides || 'both',
      note: ex.note || null,
      sets,
    };
  });

  return {
    id: String(w.id || `hub:${startedSec}`),
    source: w.source || 'hub',
    sessionId: String(w.id || startedSec),
    date,
    name: w.name || '训练记录',
    sportType: w.sportType || 'strength_training',
    startedAtSec: startedSec,
    endedAtSec: endedSec,
    startedLocal: shanghaiDateTimeFromMs(startedSec * 1000),
    endedLocal: shanghaiDateTimeFromMs(endedSec * 1000),
    durationMinutes: Math.max(1, Math.round((endedSec - startedSec) / 60)),
    totalVolumeKg: round1(totalVolumeKg),
    completedSets,
    workingSets,
    totalSets,
    sessionNote: w.sessionNote || null,
    exercises,
    miCaloriesKcal: w.caloriesKcal ?? null,
    miAvgHr: w.avgHr ?? null,
    miMaxHr: w.maxHr ?? null,
  };
}

function buildUnifiedWorkouts(healthData, gangjiData, hrIndex, sports = sportIndexFor(healthData)) {
  const structured = [];
  for (const w of gangjiData?.history || []) {
    structured.push(normalizeGangjiWorkout(w));
  }
  for (const w of healthData?.workouts || []) {
    const nw = normalizeHubWorkout(w);
    if (!structured.some(s => s.sessionId === nw.sessionId || s.id === nw.id)) {
      structured.push(nw);
    }
  }

  const miOnly = [];
  for (const d of healthData?.days || []) {
    for (const mw of Array.isArray(d.miWorkouts) ? d.miWorkouts : []) {
      if (!mw) continue;
      const mStart = parseIsoOrEpochSec(mw.startEpochSec ?? mw.startTime) || 0;
      const mEnd = parseIsoOrEpochSec(mw.endEpochSec ?? mw.endTime) || mStart;
      if (mStart <= 0 || mEnd <= mStart) continue;
      const matches = structured.filter(s => s.startedAtSec < mEnd && s.endedAtSec > mStart);
      if (matches.length) {
        for (const match of matches) {
          const id = mw.id || 'mi:' + mStart;
          match.matchedMiWorkoutId ??= id;
          (match.matchedMiWorkoutIds ??= []).push(id);
          if (sports == null) {
            // Keep the old snapshot's reported summary for an actual overlap.
            if (mw.caloriesKcal != null) match.miCaloriesKcal = round1(Number(mw.caloriesKcal));
            if (mw.avgHr != null) match.miAvgHr = Number(mw.avgHr);
            if (mw.maxHr != null) match.miMaxHr = Number(mw.maxHr);
            continue;
          }
          // A six-hour watch recording cannot describe a shorter training log.
          if (mStart >= match.startedAtSec && mEnd <= match.endedAtSec && mw.caloriesKcal != null) {
            match.miCaloriesKcal = round1((match.miCaloriesKcal || 0) + Number(mw.caloriesKcal));
          }
          if (mStart === match.startedAtSec && mEnd === match.endedAtSec) {
            match.miAvgHr = mw.avgHr ?? null;
            match.miMaxHr = mw.maxHr ?? null;
          }
        }
      } else {
        miOnly.push({
          id: mw.id || `mi:${mStart}`,
          source: 'mi_fitness',
          sessionId: mw.id || `mi:${mStart}`,
          date: d.date,
          name: mw.name || mw.sportType || '小米运动',
          sportType: mw.sportType || 'other',
          startedAtSec: mStart,
          endedAtSec: mEnd,
          startedLocal: shanghaiDateTimeFromMs(mStart * 1000),
          endedLocal: shanghaiDateTimeFromMs(mEnd * 1000),
          durationMinutes: Math.max(1, Math.round((mEnd - mStart) / 60)),
          totalVolumeKg: 0,
          completedSets: 0,
          workingSets: 0,
          totalSets: 0,
          exercises: [],
          miCaloriesKcal: mw.caloriesKcal != null ? round1(Number(mw.caloriesKcal)) : null,
          miAvgHr: mw.avgHr ?? null,
          miMaxHr: mw.maxHr ?? null,
          distanceMeters: mw.distanceMeters ?? null,
          steps: mw.steps ?? null,
        });
      }
    }
  }

  const all = [...structured, ...miOnly].sort((a, b) => b.startedAtSec - a.startedAtSec);
  for (const w of all) {
    const samples = workoutSamples(w, hrIndex, sports);
    w.heartRateSource = sports ? 'sport_record' : 'daily_legacy';
    w.heartRateSummary = summarizeHr(samples);
  }
  return all;
}

function extractBodyComposition(healthData, gangjiData) {
  const byDate = new Map();
  const ensure = day => {
    if (!byDate.has(day)) byDate.set(day, { date: day, sources: [] });
    return byDate.get(day);
  };
  for (const d of healthData?.days || []) {
    if (!d?.date || d.weightKg == null) continue;
    const row = ensure(d.date);
    row.miWeightKg = round1(Number(d.weightKg));
    if (row.weightKg == null) row.weightKg = row.miWeightKg;
    if (!row.sources.includes('mi_fitness')) row.sources.push('mi_fitness');
  }
  for (const m of gangjiData?.personal?.measurements || []) {
    if (!m?.day || !isValidDateStr(m.day)) continue;
    const row = ensure(m.day);
    if (m.height > 0) row.heightCm = round1(Number(m.height));
    if (m.weight > 0) {
      row.gangjiWeightKg = round1(Number(m.weight));
      row.weightKg = row.gangjiWeightKg;
    }
    if (m.bodyFat > 0) row.bodyFatPct = round1(Number(m.bodyFat));
    if (m.skeletalMuscle > 0) row.skeletalMuscleKg = round1(Number(m.skeletalMuscle));
    if (m.chest > 0) row.chestCm = round1(Number(m.chest));
    if (m.waist > 0) row.waistCm = round1(Number(m.waist));
    if (m.hip > 0) row.hipCm = round1(Number(m.hip));
    if (m.arm > 0) row.armCm = round1(Number(m.arm));
    if (m.thigh > 0) row.thighCm = round1(Number(m.thigh));
    if (!row.sources.includes('gangji')) row.sources.push('gangji');
  }
  const records = Array.from(byDate.values()).sort((a, b) => a.date.localeCompare(b.date));
  const latest = {};
  for (const key of ['heightCm', 'weightKg', 'bodyFatPct', 'skeletalMuscleKg', 'chestCm', 'waistCm', 'hipCm', 'armCm', 'thighCm']) {
    for (let i = records.length - 1; i >= 0; i--) {
      if (records[i][key] != null) {
        latest[key] = { value: records[i][key], date: records[i].date };
        break;
      }
    }
  }
  return { count: records.length, latest, records };
}

// Keep time gaps explicit for clients rendering a sessionTimeline. Never fill them with synthetic HR.
function sessionCoverage(samples, start, end, sport = false) {
  const deltas = samples.slice(1).map((p, i) => p.ts - samples[i].ts).sort((a, b) => a - b);
  const medianIntervalSec = deltas.length
    ? (deltas[Math.floor(deltas.length / 2)] + deltas[Math.floor((deltas.length - 1) / 2)]) / 2 : null;
  const gapLimitSec = sport ? 1 : Math.min(90, Math.max(5, (medianIntervalSec ?? 60) * 1.5));
  const gaps = [];
  let previous = start;
  for (const {ts} of samples) {
    if (ts - previous > gapLimitSec || (sport && ts === samples[0].ts && ts > start)) gaps.push({fromSec: previous, toSec: ts});
    previous = ts;
  }
  if (!samples.length || end - previous > gapLimitSec || (sport && end > previous)) gaps.push({fromSec: previous, toSec: end});
  return {start, end, medianIntervalSec, gapLimitSec, gaps};
}

// A later, unrelated watch-only session must not hide the day's sets.
function selectExerciseWorkout(workouts, args) {
  if (args.workout_id) return workouts.find(w => w.id === args.workout_id || w.sessionId === args.workout_id);
  if (!args.date) return workouts[0];
  const sameDay = workouts.filter(w => w.date === args.date);
  return sameDay.find(w => w.exercises?.length) || sameDay[0];
}

const exerciseTimelineOptions = {
  timeline_limit: {type:'integer',minimum:0,maximum:1000,
    description:'仅分析各组时传 0。按秒查看时可传 1 至 1000 分页，省略分页参数返回完整时间轴。'},
  timeline_offset: {type:'integer',minimum:0,description:'按时间排序的起始样本序号，从 0 开始。'},
};

function matchExerciseHeartRate(workout, hrIndex, sports, args = {}) {
  const paged = args.timeline_limit !== undefined || args.timeline_offset !== undefined;
  const offset = args.timeline_offset ?? 0;
  const limit = args.timeline_limit ?? 300;
  if (!Number.isSafeInteger(offset) || offset < 0 || !Number.isInteger(limit) || limit < 0 || limit > 1000) {
    throw new ToolError('INVALID_RANGE', '时间轴偏移需为非负整数，单页样本数需为 0 至 1000 的整数。');
  }
  const sessionSamples = workoutSamples(workout, hrIndex, sports);
  const series = sports ? sessionSamples : hrIndex;
  const reading = new Map(sessionSamples.map(s => [s.ts,s.bpm]));
  const sessionSummary = summarizeHr(sessionSamples);
  let exactSetMatches = 0;
  let timedSets = 0;
  let totalDoneSets = 0;

  const exercises = (workout.exercises || []).map(ex => {
    const sets = ex.sets.map(s => {
      if (s.done) totalDoneSets++;
      const hasEnd = Number.isFinite(s.endedAtSec) && s.endedAtSec > 0 &&
        s.endedAtSec >= workout.startedAtSec && s.endedAtSec < workout.endedAtSec + 1;
      const hasStart = Number.isFinite(s.startedAtSec) && s.startedAtSec >= workout.startedAtSec && s.startedAtSec <= s.endedAtSec;
      if (!s.done || !hasEnd) {
        return {
          setNumber: s.setNumber,
          weightKg: s.weightKg,
          reps: s.reps,
          done: s.done,
          setType: s.setType,
          rpe: s.rpe,
          setId: s.setId,
          completedAtMs: null,
          completionHr: null,
          matchMode: 'no_set_timestamp',
          peakHr: null,
          avgHr: null,
          postRest60sHr: null,
          hrRecoveryDropBpm: null,
        };
      }
      timedSets++;
      const winStart = hasStart ? s.startedAtSec : (s.endedAtSec - (s.durationSec || 45));
      const winEnd = s.endedAtSec;
      const activeSamples = sliceHr(series, winStart, winEnd);
      const restSamples = sliceHr(series, winEnd + 45, winEnd + 90);
      const activeStats = summarizeHr(activeSamples);
      const postRestHr = restSamples.length
        ? Math.min(...restSamples.map(x => x.bpm))
        : null;
      if (activeStats) exactSetMatches++;
      return {
        setNumber: s.setNumber,
        weightKg: s.weightKg,
        reps: s.reps,
        done: s.done,
        setType: s.setType,
        rpe: s.rpe,
        setId: s.setId,
        completedAtMs: Math.round(winEnd * 1000),
        completionHr: reading.get(Math.floor(winEnd)) ?? null,
        startedLocal: shanghaiTimeFromMs(winStart * 1000),
        endedLocal: shanghaiTimeFromMs(winEnd * 1000),
        matchMode: activeStats ? 'exact_set_timestamps' : 'no_hr_sample_in_window',
        peakHr: activeStats?.maxBpm ?? null,
        avgHr: activeStats?.avgBpm ?? null,
        postRest60sHr: postRestHr,
        hrRecoveryDropBpm: (activeStats?.maxBpm != null && postRestHr != null)
          ? activeStats.maxBpm - postRestHr
          : null,
      };
    });
    return { name: ex.name, key: ex.key, sets };
  });

  // Page only the output. Peaks, recovery, gaps and the completion second
  // always use the full, strictly clipped observations.
  const page = paged ? sessionSamples.slice(offset, offset + limit) : sessionSamples;
  const timeline = page.map(s => ({
    time: shanghaiTimeFromMs(s.ts * 1000),
    epochSec: s.ts,
    bpm: s.bpm,
  }));

  return {
    timeZone: 'Asia/Shanghai',
    workoutId: workout.id,
    name: workout.name,
    date: workout.date,
    startedLocal: workout.startedLocal,
    endedLocal: workout.endedLocal,
    durationMinutes: workout.durationMinutes,
    heartRateSource: sports ? 'sport_record' : 'daily_legacy',
    matchedMiWorkoutIds: workout.matchedMiWorkoutIds || [],
    sessionHeartRate: sessionSummary,
    miReportedAvgHr: workout.miAvgHr,
    miReportedMaxHr: workout.miMaxHr,
    matchMode: exactSetMatches ? 'exact_set_timestamps' : timedSets ? 'no_hr_sample_in_window' : 'session_window',
    precisionNote: !sessionSamples.length ? '训练时间内没有匹配的心率采样。'
      : exactSetMatches > 0
      ? `已按每组时间戳精确匹配 ${exactSetMatches}/${totalDoneSets} 组心率。`
      : timedSets ? '单组执行窗口内没有心率采样，已返回整次训练的心率数据。'
        : '该次训练未记录单组时间，已按整次训练匹配心率。',
    exercises,
    sessionTimeline: timeline,
    ...(paged ? {sessionTimelinePage:{
      offset, returned:page.length, total:sessionSamples.length,
      nextOffset:limit && offset + page.length < sessionSamples.length ? offset + page.length : null,
    }} : {}),
    sessionCoverage: sessionCoverage(sessionSamples, workout.startedAtSec, workout.endedAtSec, sports != null),
  };
}
