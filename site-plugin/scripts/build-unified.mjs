import { copyFileSync, existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * Super Unified Site Builder (Plan A):
 * Combines the latest Gangji Training Sites 0.6.0 (44 MCP tools + /gangji/v1/* + /manage/sync)
 * with Better Mi Fitness Sync Health Hub (/hub/v1/* + 9 zero-collision health & HR-fusion MCP tools)
 * into ONE private ChatGPT Site worker bundle (`dist-unified/server/index.js`) + 4 D1 migrations.
 *
 * Usage:
 *   node scripts/build-unified.mjs [--gangji <path-to-gangji-antigravity-repo>]
 */

const here = fileURLToPath(new URL('.', import.meta.url));
const sitePluginRoot = resolve(here, '..');

function resolveGangjiRoot() {
  const idx = process.argv.indexOf('--gangji');
  if (idx >= 0 && process.argv[idx + 1]) return resolve(process.argv[idx + 1]);
  if (process.env.GANGJI_REPO) return resolve(process.env.GANGJI_REPO);
  const candidates = [
    'D:/Documents/ChatGPT/.codex/worktrees/health-hub-v1/gangji',
    'D:/Documents/ChatGPT/.codex/worktrees/lyd-standalone/gangji-antigravity',
    'D:/Documents/ChatGPT/health connect/gangji-antigravity',
  ];
  for (const c of candidates) {
    if (existsSync(join(c, 'plugins', 'gangji-training-sites', 'worker', 'index.js'))) {
      return resolve(c);
    }
  }
  throw new Error('Could not find gangji-antigravity repo. Pass --gangji <path> or set GANGJI_REPO.');
}

function commonJS(source, parameters, args) {
  return [
    '(function(' + ['module', ...parameters].join(', ') + ') {',
    source,
    '  return module.exports;',
    '})(' + ['{ exports: {} }', ...args].join(', ') + ')',
  ].join('\n');
}

const gangjiRoot = resolveGangjiRoot();
const sitesDir = join(gangjiRoot, 'plugins', 'gangji-training-sites');
const readGangji = rel => readFileSync(join(sitesDir, rel), 'utf8');
const upstream = name => {
  const staged = join(sitesDir, 'upstream', name);
  if (existsSync(staged)) return readFileSync(staged, 'utf8');
  return readFileSync(join(gangjiRoot, 'plugins', 'gangji-training', 'server', name.endsWith('.cjs') ? '' : 'vendor', name), 'utf8');
};
const phoneAsset = name => {
  const staged = join(sitesDir, 'upstream', name);
  if (existsSync(staged)) return readFileSync(staged, 'utf8');
  return readFileSync(join(gangjiRoot, 'android', 'src', 'main', 'assets', name), 'utf8');
};

const coach = commonJS(phoneAsset('coach.js'), ['Date', 'globalThis'], ['ShanghaiDate', '{}']);
const stats = commonJS(upstream('stats.js'), ['Date', 'globalThis'], ['ShanghaiDate', '{}']);
const catalog = JSON.parse(upstream('catalog.json'));
const tools = commonJS(upstream('tools.cjs'), ['require', 'Date'], ['importGangji', 'ShanghaiDate']);
const gangjiParts = ['storage', 'sync', 'plans', 'changes', 'settings', 'review', 'analysis', 'admin', 'index'];

const gangjiBundle = [
  readGangji('worker/shanghai-date.js'),
  'const format = ' + commonJS(upstream('format.cjs'), [], []) + ';',
  'const coach = ' + coach + ';',
  'const stats = ' + stats + ';',
  'const catalog = ' + JSON.stringify(catalog) + ';',
  'const gymIndex = (function(window){',
  phoneAsset('gym-catalog.js'),
  phoneAsset('gym-index.js'),
  'return window.GangjiGymIndex;})({EXERCISE_LIST:catalog.exercises});',
  readGangji('worker/data-source.js'),
  'const engine = ' + tools + ';',
  ...gangjiParts.map(name => readGangji(`worker/${name}.js`)),
].join('\n');

// Rename Gangji's `export default` to `const __GANGJI_DEFAULT__ =` so unified-adapter wraps it cleanly
const wrappedGangji = gangjiBundle.replace(/export\s+default\s+\{/, 'const __GANGJI_DEFAULT__ = {');
if (!wrappedGangji.includes('const __GANGJI_DEFAULT__ = {')) {
  throw new Error('Failed to hook Gangji Sites default export.');
}

const shanghaiSrc = readFileSync(join(sitePluginRoot, 'worker', 'shanghai.js'), 'utf8');
const fusionSrc = readFileSync(join(sitePluginRoot, 'worker', 'fusion.js'), 'utf8');
const adapterSrc = readFileSync(join(sitePluginRoot, 'worker', 'unified-adapter.js'), 'utf8')
  .replace('/* __INJECT_SHANGHAI__ */', shanghaiSrc)
  .replace('/* __INJECT_FUSION__ */', fusionSrc);

const finalWorker = wrappedGangji + '\n\n' + adapterSrc + '\n';

const outDir = join(sitePluginRoot, 'dist-unified');
mkdirSync(join(outDir, 'server'), { recursive: true });
mkdirSync(join(outDir, '.openai'), { recursive: true });
mkdirSync(join(outDir, 'drizzle'), { recursive: true });

writeFileSync(join(outDir, 'server', 'index.js'), finalWorker);
copyFileSync(join(sitesDir, '.openai', 'hosting.json'), join(outDir, '.openai', 'hosting.json'));
for (const sql of ['0000_sync.sql', '0001_changes.sql', '0002_delivery.sql']) {
  copyFileSync(join(sitesDir, 'drizzle', sql), join(outDir, 'drizzle', sql));
}
copyFileSync(join(sitePluginRoot, 'drizzle', '0003_health_hub.sql'), join(outDir, 'drizzle', '0003_health_hub.sql'));

console.log(`Built Super Unified Site from ${gangjiRoot}`);
console.log(`  Worker: ${join(outDir, 'server', 'index.js')} (${(Buffer.byteLength(finalWorker) / 1024).toFixed(1)} KB)`);
console.log('  Migrations: 0000_sync.sql, 0001_changes.sql, 0002_delivery.sql, 0003_health_hub.sql');
