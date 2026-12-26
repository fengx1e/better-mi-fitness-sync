/**
 * Core Health + Fitness Data Fusion Engine (Asia/Shanghai UTC+8).
 * Combines Mi Fitness physiological data (steps, sleep, minute HR, RHR, SpO2, calories, distance, weight, HRV)
 * with LaiYingDe (v2, exerciseIds=2, planRevision=2) strength-training logs, body measurements & schedule.
 */

// Shared by the standalone and unified workers. Keep the stored snapshot intact for later detail reads.
function healthExport(snapshot, params) {
  const from = params.get('from'), to = params.get('to');
  const hasFrom = isValidDateStr(from), hasTo = isValidDateStr(to);
  const inRange = day => (!hasFrom || day >= from) && (!hasTo || day <= to);
  let days = (snapshot.data.days || []).filter(d => inRange(d.date));
  if (params.get('include_hr') === 'false') {
    days = days.map(d => {
      if (!d.heartRate) return d;
      const { samples, ...heartRate } = d.heartRate;
      return { ...d, heartRate };
    });
  }
  const workouts = (snapshot.data.workouts || []).filter(w =>
    inRange(w.date || shanghaiDateFromMs(parseIsoOrEpochSec(w.startedAtSec ?? w.startedAt) * 1000)));
  return { ok: true, timeZone: 'Asia/Shanghai', exportedAt: snapshot.exportedAt, receivedAt: snapshot.receivedAt, days, workouts };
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
      const setEndSec = Number.isSafeInteger(mark.at) && mark.at > 0 && mark.at <= 8_640_000_000_000_000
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
        endedAtSec: s.completedAtMs > 0 ? s.completedAtMs / 1000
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

function intervalsOverlap(aStart, aEnd, bStart, bEnd, padSec = 300) {
  return aStart <= bEnd + padSec && bStart <= aEnd + padSec;
}

function buildUnifiedWorkouts(healthData, gangjiData, hrIndex) {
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
    for (const mw of d.miWorkouts || []) {
      const mStart = parseIsoOrEpochSec(mw.startEpochSec ?? mw.startTime) || 0;
      const mEnd = parseIsoOrEpochSec(mw.endEpochSec ?? mw.endTime) || mStart;
      const match = structured.find(s => intervalsOverlap(s.startedAtSec, s.endedAtSec, mStart, mEnd, 600));
      if (match) {
        if (mw.caloriesKcal != null) match.miCaloriesKcal = round1(Number(mw.caloriesKcal));
        if (mw.avgHr != null) match.miAvgHr = Number(mw.avgHr);
        if (mw.maxHr != null) match.miMaxHr = Number(mw.maxHr);
        match.matchedMiWorkoutId = mw.id || `mi:${mStart}`;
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
    const samples = sliceHr(hrIndex, w.startedAtSec, w.endedAtSec);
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
function sessionCoverage(samples, start, end) {
  const deltas = samples.slice(1).map((p, i) => p.ts - samples[i].ts).sort((a, b) => a - b);
  const medianIntervalSec = deltas.length
    ? (deltas[Math.floor(deltas.length / 2)] + deltas[Math.floor((deltas.length - 1) / 2)]) / 2 : null;
  const gapLimitSec = Math.min(90, Math.max(5, (medianIntervalSec ?? 60) * 1.5));
  const gaps = [];
  let previous = start;
  for (const {ts} of samples) {
    if (ts - previous > gapLimitSec) gaps.push({fromSec: previous, toSec: ts});
    previous = ts;
  }
  if (!samples.length || end - previous > gapLimitSec) gaps.push({fromSec: previous, toSec: end});
  return {start, end, medianIntervalSec, gapLimitSec, gaps};
}

function matchExerciseHeartRate(workout, hrIndex) {
  const sessionSamples = sliceHr(hrIndex, workout.startedAtSec, workout.endedAtSec);
  const sessionSummary = summarizeHr(sessionSamples);
  let exactSetMatches = 0;
  let timedSets = 0;
  let totalDoneSets = 0;

  const exercises = (workout.exercises || []).map(ex => {
    const sets = ex.sets.map(s => {
      if (s.done) totalDoneSets++;
      const hasEnd = Number.isFinite(s.endedAtSec) && s.endedAtSec > 0;
      const hasStart = Number.isFinite(s.startedAtSec) && s.startedAtSec > 0;
      if (!s.done || (!hasStart && !hasEnd)) {
        return {
          setNumber: s.setNumber,
          weightKg: s.weightKg,
          reps: s.reps,
          done: s.done,
          setType: s.setType,
          rpe: s.rpe,
          matchMode: 'no_set_timestamp',
          peakHr: null,
          avgHr: null,
          postRest60sHr: null,
          hrRecoveryDropBpm: null,
        };
      }
      timedSets++;
      const winStart = hasStart ? s.startedAtSec : (s.endedAtSec - (s.durationSec || 45));
      const winEnd = hasEnd ? s.endedAtSec : (s.startedAtSec + (s.durationSec || 45));
      const activeSamples = sliceHr(hrIndex, winStart, winEnd);
      const restSamples = sliceHr(hrIndex, winEnd + 45, winEnd + 90);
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

  const timeline = sessionSamples.map(s => ({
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
    sessionHeartRate: sessionSummary,
    miReportedAvgHr: workout.miAvgHr,
    miReportedMaxHr: workout.miMaxHr,
    matchMode: exactSetMatches ? 'exact_set_timestamps' : timedSets ? 'no_hr_sample_in_window' : 'session_window',
    precisionNote: exactSetMatches > 0
      ? `已按每组时间戳精确匹配 ${exactSetMatches}/${totalDoneSets} 组心率。`
      : timedSets ? '单组执行窗口内没有心率采样，已返回整次训练的心率数据。'
        : '该次训练未记录单组时间，已按整次训练匹配心率。',
    exercises,
    sessionTimeline: timeline,
    sessionCoverage: sessionCoverage(sessionSamples, workout.startedAtSec, workout.endedAtSec),
  };
}
