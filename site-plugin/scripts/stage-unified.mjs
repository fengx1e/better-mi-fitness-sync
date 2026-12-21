import { copyFileSync, existsSync, mkdirSync, readdirSync, rmSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * Stages the built Super Unified Site (`dist-unified/`) into a ChatGPT Sites source checkout.
 * Preserves the destination's existing `.openai/project.json` / Site project ID.
 *
 * Usage:
 *   node scripts/stage-unified.mjs <path-to-chatgpt-sites-checkout>
 */

const targetArg = process.argv[2];
if (!targetArg) {
  console.error('Usage: node scripts/stage-unified.mjs <path-to-chatgpt-sites-checkout>');
  process.exit(1);
}

const here = fileURLToPath(new URL('.', import.meta.url));
const distUnified = resolve(here, '..', 'dist-unified');
const dest = resolve(targetArg);

if (!existsSync(join(distUnified, 'server', 'index.js'))) {
  console.error('dist-unified/server/index.js not found. Run `node scripts/build-unified.mjs` first.');
  process.exit(1);
}

mkdirSync(join(dest, 'server'), { recursive: true });
mkdirSync(join(dest, 'drizzle'), { recursive: true });
mkdirSync(join(dest, '.openai'), { recursive: true });

copyFileSync(join(distUnified, 'server', 'index.js'), join(dest, 'server', 'index.js'));
copyFileSync(join(distUnified, '.openai', 'hosting.json'), join(dest, '.openai', 'hosting.json'));

for (const file of readdirSync(join(distUnified, 'drizzle'))) {
  if (file.endsWith('.sql')) {
    copyFileSync(join(distUnified, 'drizzle', file), join(dest, 'drizzle', file));
  }
}

console.log(`Staged Super Unified Site (Gangji 0.6.0 + Mi Health Hub) into ${dest}`);
console.log('  - server/index.js (53 MCP tools: 44 Gangji + 9 Mi Health Fusion)');
console.log('  - drizzle/0000_sync.sql .. 0003_health_hub.sql');
console.log('  - .openai/hosting.json (existing Site project ID untouched)');
