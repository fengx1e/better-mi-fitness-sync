const SHANGHAI_OFFSET_MS = 8 * 3600 * 1000;
const DAY_MS = 24 * 3600 * 1000;

function pad2(n) {
  return String(n).padStart(2, '0');
}

function shanghaiDateFromMs(ms) {
  const d = new Date(ms + SHANGHAI_OFFSET_MS);
  return `${d.getUTCFullYear()}-${pad2(d.getUTCMonth() + 1)}-${pad2(d.getUTCDate())}`;
}

function shanghaiDateTimeFromMs(ms) {
  const d = new Date(ms + SHANGHAI_OFFSET_MS);
  return `${d.getUTCFullYear()}-${pad2(d.getUTCMonth() + 1)}-${pad2(d.getUTCDate())} ` +
    `${pad2(d.getUTCHours())}:${pad2(d.getUTCMinutes())}:${pad2(d.getUTCSeconds())}`;
}

function shanghaiTimeFromMs(ms) {
  const d = new Date(ms + SHANGHAI_OFFSET_MS);
  return `${pad2(d.getUTCHours())}:${pad2(d.getUTCMinutes())}:${pad2(d.getUTCSeconds())}`;
}

function shanghaiDayStartSec(dateStr) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(dateStr);
  if (!m) return null;
  const utcMidnight = Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
  const check = new Date(utcMidnight);
  if (check.getUTCFullYear() !== Number(m[1]) ||
      check.getUTCMonth() + 1 !== Number(m[2]) ||
      check.getUTCDate() !== Number(m[3])) {
    return null;
  }
  return Math.floor((utcMidnight - SHANGHAI_OFFSET_MS) / 1000);
}

function isValidDateStr(dateStr) {
  return typeof dateStr === 'string' && shanghaiDayStartSec(dateStr) !== null;
}

function enumerateDates(fromDate, toDate, maxDays = 60) {
  const startSec = shanghaiDayStartSec(fromDate);
  const endSec = shanghaiDayStartSec(toDate);
  if (startSec === null || endSec === null) return null;
  if (endSec < startSec) return null;
  const count = Math.floor((endSec - startSec) / 86400) + 1;
  if (count > maxDays) return null;
  const out = [];
  for (let i = 0; i < count; i++) {
    out.push(shanghaiDateFromMs((startSec + i * 86400) * 1000));
  }
  return out;
}

function shiftDateStr(dateStr, deltaDays) {
  const sec = shanghaiDayStartSec(dateStr);
  if (sec === null) return null;
  return shanghaiDateFromMs((sec + deltaDays * 86400) * 1000);
}

function todayShanghai(nowMs = Date.now()) {
  return shanghaiDateFromMs(nowMs);
}

function parseIsoOrEpochSec(input) {
  if (typeof input === 'number' && Number.isFinite(input)) {
    return input > 1e12 ? Math.floor(input / 1000) : Math.floor(input);
  }
  if (typeof input !== 'string' || !input.trim()) return null;
  const s = input.trim();
  if (/^\d{10,13}$/.test(s)) {
    const n = Number(s);
    return n > 1e12 ? Math.floor(n / 1000) : n;
  }
  // If no explicit timezone offset or Z, interpret as Asia/Shanghai (+08:00)
  const normalized = /(?:Z|[+-]\d{2}:?\d{2})$/i.test(s)
    ? s.replace(' ', 'T')
    : s.replace(' ', 'T') + '+08:00';
  const parsed = Date.parse(normalized);
  return Number.isFinite(parsed) ? Math.floor(parsed / 1000) : null;
}

function round1(n) {
  return Math.round(n * 10) / 10;
}

function round2(n) {
  return Math.round(n * 100) / 100;
}
