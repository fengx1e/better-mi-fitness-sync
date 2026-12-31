const CHUNK_BYTES = 512 * 1024;
const MAX_COMPRESSED = 8 * 1024 * 1024;
const MAX_JSON = 32 * 1024 * 1024;

function isPlainObject(v) {
  return v !== null && typeof v === 'object' && !Array.isArray(v);
}

async function sha256Hex(value) {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest), b => b.toString(16).padStart(2, '0')).join('');
}

function generateUploadKey() {
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  return btoa(String.fromCharCode(...bytes))
    .replace(/\+/g, '-')
    .replace(/\//g, '_')
    .replace(/=+$/, '');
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
      if (total > MAX_JSON) throw new Error('too_large');
      parts.push(decoder.decode(value, { stream: true }));
    }
    parts.push(decoder.decode());
    return JSON.parse(parts.join(''));
  } finally {
    await reader.cancel().catch(() => {});
  }
}

async function ownerAccess(db, request) {
  const identity = request.headers.get('oai-authenticated-user-id');
  if (!identity) return null;
  const ownerHash = await sha256Hex(identity);
  const state = await db.prepare('SELECT owner_hash AS ownerHash FROM hub_state WHERE id = 1').first();
  if (!state) return null;
  if (!state.ownerHash || state.ownerHash === ownerHash) return ownerHash;
  return null;
}

async function rotateKey(db, ownerHash) {
  const key = generateUploadKey();
  const result = await db.prepare(
    'UPDATE hub_state SET owner_hash = ?, key_hash = ? WHERE id = 1 AND (owner_hash IS NULL OR owner_hash = ?)',
  ).bind(ownerHash, await sha256Hex(key), ownerHash).run();
  return result.meta.changes === 1 ? key : null;
}

async function revokeKey(db, ownerHash) {
  await db.prepare('UPDATE hub_state SET key_hash = NULL WHERE id = 1 AND owner_hash = ?').bind(ownerHash).run();
}

async function extractUploadKeyHash(request) {
  const m = /^Bearer ([A-Za-z0-9_-]{32,256})$/i.exec(request.headers.get('Authorization') ?? '');
  return m ? sha256Hex(m[1]) : null;
}

async function getHubStatusByKey(db, keyHash) {
  return db.prepare(
    'SELECT health_exported_at AS healthExportedAt, health_received_at AS healthReceivedAt, health_days AS healthDays, ' +
    'gangji_exported_at AS gangjiExportedAt, gangji_received_at AS gangjiReceivedAt, gangji_workouts AS gangjiWorkouts ' +
    'FROM hub_state WHERE id = 1 AND key_hash = ?',
  ).bind(keyHash).first();
}

async function getHubStatusForOwner(db) {
  return db.prepare(
    'SELECT key_hash IS NOT NULL AS configured, ' +
    'health_exported_at AS healthExportedAt, health_received_at AS healthReceivedAt, health_days AS healthDays, ' +
    'gangji_exported_at AS gangjiExportedAt, gangji_received_at AS gangjiReceivedAt, gangji_workouts AS gangjiWorkouts ' +
    'FROM hub_state WHERE id = 1',
  ).first();
}

async function loadSnapshot(db, kind) {
  const col = kind === 'health' ? 'health_snapshot_id' : 'gangji_snapshot_id';
  const recvCol = kind === 'health' ? 'health_received_at' : 'gangji_received_at';
  const expCol = kind === 'health' ? 'health_exported_at' : 'gangji_exported_at';
  const { results } = await db.prepare(
    `SELECT s.${recvCol} AS receivedAt, s.${expCol} AS exportedAt, c.gzip_bytes AS bytes ` +
    `FROM hub_state s JOIN hub_chunks c ON c.kind = ? AND c.snapshot_id = s.${col} ` +
    'WHERE s.id = 1 ORDER BY c.part',
  ).bind(kind).all();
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
  return { data, receivedAt: results[0].receivedAt, exportedAt: results[0].exportedAt };
}

async function storeSnapshotAtomic(db, kind, keyHash, exportedAt, countVal, compressed, receivedAt) {
  const id = crypto.randomUUID();
  const isHealth = kind === 'health';
  const snapCol = isHealth ? 'health_snapshot_id' : 'gangji_snapshot_id';
  const expCol = isHealth ? 'health_exported_at' : 'gangji_exported_at';
  const recvCol = isHealth ? 'health_received_at' : 'gangji_received_at';
  const cntCol = isHealth ? 'health_days' : 'gangji_workouts';

  const steps = [
    db.prepare(
      `UPDATE hub_state SET ${snapCol} = ?, ${expCol} = ?, ${recvCol} = ?, ${cntCol} = ? ` +
      `WHERE id = 1 AND key_hash = ? AND (${expCol} IS NULL OR ${expCol} <= ?)`,
    ).bind(id, exportedAt, receivedAt, countVal, keyHash, exportedAt),
  ];

  for (let offset = 0; offset < compressed.byteLength; offset += CHUNK_BYTES) {
    const chunk = compressed.slice(offset, offset + CHUNK_BYTES);
    steps.push(
      db.prepare(
        'INSERT INTO hub_chunks (kind, snapshot_id, part, gzip_bytes) ' +
        `SELECT ?, ?, ?, ? FROM hub_state WHERE id = 1 AND ${snapCol} = ?`,
      ).bind(kind, id, offset / CHUNK_BYTES, chunk.buffer, id),
    );
  }

  steps.push(
    db.prepare(
      `DELETE FROM hub_chunks WHERE kind = ? AND snapshot_id <> ? ` +
      `AND EXISTS (SELECT 1 FROM hub_state WHERE id = 1 AND ${snapCol} = ?)`,
    ).bind(kind, id, id),
  );
  steps.push(
    db.prepare(`SELECT ${snapCol} AS snapshotId FROM hub_state WHERE id = 1 AND key_hash = ?`).bind(keyHash),
  );

  const res = (await db.batch(steps)).at(-1).results[0];
  if (!res) return 'unauthorized';
  return res.snapshotId === id ? 'saved' : 'stale';
}

async function deleteSnapshot(db, kind, keyHash) {
  const isHealth = kind === 'health';
  const snapCol = isHealth ? 'health_snapshot_id' : 'gangji_snapshot_id';
  const expCol = isHealth ? 'health_exported_at' : 'gangji_exported_at';
  const recvCol = isHealth ? 'health_received_at' : 'gangji_received_at';
  const cntCol = isHealth ? 'health_days' : 'gangji_workouts';

  const results = await db.batch([
    db.prepare(
      `UPDATE hub_state SET ${snapCol} = NULL, ${expCol} = NULL, ${recvCol} = NULL, ${cntCol} = 0 ` +
      'WHERE id = 1 AND key_hash = ?',
    ).bind(keyHash),
    db.prepare(
      `DELETE FROM hub_chunks WHERE kind = ? AND EXISTS (SELECT 1 FROM hub_state WHERE id = 1 AND key_hash = ? AND ${snapCol} IS NULL)`,
    ).bind(kind, keyHash),
  ]);
  return results[0].meta.changes === 1;
}

function mergeHealthSnapshots(existing, incoming) {
  if (!existing || !Array.isArray(existing.days)) return incoming;
  const dayMap = new Map();
  for (const d of existing.days) {
    if (d && typeof d.date === 'string') dayMap.set(d.date, d);
  }
  for (const d of incoming.days || []) {
    if (d && typeof d.date === 'string') dayMap.set(d.date, mergeSportDay(dayMap.get(d.date), d));
  }
  const mergedDays = Array.from(dayMap.values()).sort((a, b) => a.date.localeCompare(b.date));

  const workoutMap = new Map();
  for (const w of existing.workouts || []) {
    if (w && w.id) workoutMap.set(String(w.id), w);
  }
  for (const w of incoming.workouts || []) {
    if (w && w.id) workoutMap.set(String(w.id), w);
  }
  const mergedWorkouts = Array.from(workoutMap.values()).sort((a, b) => (a.startedAt || 0) - (b.startedAt || 0));

  return {
    ...incoming,
    days: mergedDays,
    workouts: mergedWorkouts,
  };
}
