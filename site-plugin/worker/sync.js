const syncErrors = {
  invalid_payload: [400, '上传数据格式无效或 JSON 损坏。'],
  unauthorized: [401, '上传密钥无效或已作废。'],
  stale: [409, '服务器已有更新的快照。'],
  too_large: [413, '数据超过大小上限。'],
  unsupported_encoding: [415, '请使用 UTF-8 JSON（支持 gzip 压缩或明文 JSON）。'],
  unsupported_version: [422, '数据版本过高，请更新插件。'],
  method_not_allowed: [405, '此接口不支持该请求方法。'],
  internal_error: [500, '服务器暂时无法处理请求，请稍后重试。'],
};

class SyncError extends Error {
  constructor(code, detail) {
    super(detail || syncErrors[code][1]);
    this.code = code;
  }
}

function syncFailure(code) {
  const [status, message] = syncErrors[code] || syncErrors.internal_error;
  return json({ ok: false, error: code, message }, status);
}

async function readStreamBytes(stream, maxBytes) {
  if (!stream) throw new SyncError('invalid_payload');
  const reader = stream.getReader();
  const chunks = [];
  let total = 0;
  try {
    for (;;) {
      const { value, done } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > maxBytes) throw new SyncError('too_large');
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

async function parseBodyMaybeGzip(request) {
  const ctype = request.headers.get('Content-Type') ?? '';
  if (!/^application\/json\b/i.test(ctype)) {
    throw new SyncError('unsupported_encoding');
  }
  const enc = (request.headers.get('Content-Encoding') ?? '').trim().toLowerCase();
  if (enc && enc !== 'gzip' && enc !== 'identity') {
    throw new SyncError('unsupported_encoding');
  }
  if (Number(request.headers.get('Content-Length')) > MAX_COMPRESSED) {
    throw new SyncError('too_large');
  }
  const rawBytes = await readStreamBytes(request.body, MAX_COMPRESSED);
  let data;
  let compressed;
  if (enc === 'gzip') {
    try {
      data = await gunzipToJson(rawBytes);
    } catch (e) {
      throw new SyncError(e?.message === 'too_large' ? 'too_large' : 'invalid_payload');
    }
    compressed = rawBytes;
  } else {
    try {
      const text = new TextDecoder('utf-8', { fatal: true }).decode(rawBytes);
      data = JSON.parse(text);
      compressed = await gzipText(text);
    } catch {
      throw new SyncError('invalid_payload');
    }
  }
  return { data, compressed };
}

function validateHealthSnapshot(payload, exportedAtHeader) {
  if (!isPlainObject(payload) || payload.format !== 'mi-health-hub') {
    throw new SyncError('invalid_payload');
  }
  if (!Number.isInteger(payload.version) || payload.version < 1) {
    throw new SyncError('invalid_payload');
  }
  if (payload.version > 1) {
    throw new SyncError('unsupported_version');
  }
  if (!Number.isSafeInteger(payload.exportedAt) || payload.exportedAt <= 0) {
    throw new SyncError('invalid_payload');
  }
  if (exportedAtHeader && exportedAtHeader !== String(payload.exportedAt)) {
    throw new SyncError('invalid_payload');
  }
  if (!Array.isArray(payload.days)) {
    throw new SyncError('invalid_payload');
  }
  for (const d of payload.days) {
    if (!isPlainObject(d) || !isValidDateStr(d.date)) {
      throw new SyncError('invalid_payload');
    }
  }
  if (payload.workouts !== undefined && !Array.isArray(payload.workouts)) {
    throw new SyncError('invalid_payload');
  }
}

function validateGangjiBackup(backup, exportedAtHeader) {
  if (!isPlainObject(backup) || backup.format !== 'gangji-backup') {
    throw new SyncError('invalid_payload');
  }
  if (Number.isInteger(backup.version) && backup.version > 2) {
    throw new SyncError('unsupported_version');
  }
  if (![1, 2].includes(backup.version) ||
      !Number.isSafeInteger(backup.exportedAt) ||
      backup.exportedAt <= 0 ||
      (exportedAtHeader && exportedAtHeader !== String(backup.exportedAt)) ||
      !Array.isArray(backup.history) ||
      !isPlainObject(backup.personal)) {
    throw new SyncError('invalid_payload');
  }
  // Respect Gangji privacy contract: reject accidental nickname upload
  if (Object.hasOwn(backup.personal, 'name')) {
    throw new SyncError('invalid_payload');
  }
}

async function handleHubApi(request, db, endpoint) {
  try {
    const url = new URL(request.url);
    // Private Sites gateway consumes OAI-Sites-Authorization and never forwards visitor identity here.
    if (url.protocol !== 'https:' || request.headers.has('oai-authenticated-user-id')) {
      return syncFailure('unauthorized');
    }
    const keyHash = await extractUploadKeyHash(request);
    const status = keyHash && await getHubStatusByKey(db, keyHash);
    if (!status) return syncFailure('unauthorized');

    if (endpoint === 'hub-status') {
      if (request.method !== 'GET') return syncFailure('method_not_allowed');
      return json({
        ok: true,
        timeZone: 'Asia/Shanghai',
        health: {
          exportedAt: status.healthExportedAt,
          receivedAt: status.healthReceivedAt,
          days: status.healthDays,
        },
        gangji: {
          exportedAt: status.gangjiExportedAt,
          receivedAt: status.gangjiReceivedAt,
          workouts: status.gangjiWorkouts,
        },
      });
    }

    if (endpoint === 'hub-health') {
      if (request.method === 'DELETE') {
        const deleted = await deleteSnapshot(db, 'health', keyHash);
        return deleted ? json({ ok: true }) : syncFailure('unauthorized');
      }
      if (request.method !== 'PUT' && request.method !== 'POST') {
        return syncFailure('method_not_allowed');
      }
      const receivedAt = Date.now();
      const { data, compressed } = await parseBodyMaybeGzip(request);
      validateHealthSnapshot(data, request.headers.get('X-Hub-Exported-At'));

      let finalData = data;
      let finalCompressed = compressed;
      if (data.merge === true) {
        const existing = await loadSnapshot(db, 'health');
        if (existing?.data) {
          finalData = mergeHealthSnapshots(existing.data, data);
          finalCompressed = await gzipText(JSON.stringify(finalData));
        }
      }
      const outcome = await storeSnapshotAtomic(
        db,
        'health',
        keyHash,
        finalData.exportedAt,
        finalData.days.length,
        finalCompressed,
        receivedAt,
      );
      return outcome === 'saved'
        ? json({
            ok: true,
            exportedAt: finalData.exportedAt,
            receivedAt,
            days: finalData.days.length,
            workouts: (finalData.workouts || []).length,
          })
        : syncFailure(outcome);
    }

    if (endpoint === 'hub-export') {
      if (request.method !== 'GET') return syncFailure('method_not_allowed');
      const healthSnap = await loadSnapshot(db, 'health');
      if (!healthSnap) return json({ ok: true, timeZone: 'Asia/Shanghai', days: [], workouts: [] });
      const from = url.searchParams.get('from');
      const to = url.searchParams.get('to');
      const includeHr = url.searchParams.get('include_hr') !== 'false';
      let days = healthSnap.data.days || [];
      if (from && isValidDateStr(from)) days = days.filter(d => d.date >= from);
      if (to && isValidDateStr(to)) days = days.filter(d => d.date <= to);
      if (!includeHr) {
        days = days.map(d => {
          if (!d?.heartRate) return d;
          const { samples: _omit, ...hrSummary } = d.heartRate;
          return { ...d, heartRate: hrSummary };
        });
      }
      return json({
        ok: true,
        timeZone: 'Asia/Shanghai',
        exportedAt: healthSnap.exportedAt,
        receivedAt: healthSnap.receivedAt,
        days,
        workouts: healthSnap.data.workouts || [],
      });
    }

    if (endpoint === 'hub-gangji-export') {
      if (request.method !== 'GET') return syncFailure('method_not_allowed');
      const gangjiSnap = await loadSnapshot(db, 'gangji');
      if (!gangjiSnap) {
        return json({ ok: true, timeZone: 'Asia/Shanghai', hasData: false, exportedAt: null, receivedAt: null, backup: null });
      }
      return json({
        ok: true,
        timeZone: 'Asia/Shanghai',
        hasData: true,
        exportedAt: gangjiSnap.exportedAt,
        receivedAt: gangjiSnap.receivedAt,
        backup: gangjiSnap.data,
      });
    }

    // Gangji CloudSync wire-compatible endpoints (/gangji/v1/*)
    if (endpoint === 'gangji-status') {
      if (request.method !== 'GET') return syncFailure('method_not_allowed');
      return json({
        ok: true,
        exportedAt: status.gangjiExportedAt,
        receivedAt: status.gangjiReceivedAt,
        workouts: status.gangjiWorkouts,
      });
    }

    if (endpoint === 'gangji-backup') {
      if (request.method === 'DELETE') {
        const deleted = await deleteSnapshot(db, 'gangji', keyHash);
        return deleted ? json({ ok: true }) : syncFailure('unauthorized');
      }
      if (request.method !== 'PUT') return syncFailure('method_not_allowed');
      const receivedAt = Date.now();
      const { data, compressed } = await parseBodyMaybeGzip(request);
      validateGangjiBackup(data, request.headers.get('X-Gangji-Exported-At'));
      const outcome = await storeSnapshotAtomic(
        db,
        'gangji',
        keyHash,
        data.exportedAt,
        data.history.length,
        compressed,
        receivedAt,
      );
      return outcome === 'saved'
        ? json({ ok: true, exportedAt: data.exportedAt, workouts: data.history.length })
        : syncFailure(outcome);
    }

    return syncFailure('method_not_allowed');
  } catch (error) {
    return syncFailure(error instanceof SyncError ? error.code : 'internal_error');
  }
}
