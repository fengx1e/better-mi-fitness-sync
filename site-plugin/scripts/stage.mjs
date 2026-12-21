import { copyFileSync, existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';

const target = process.argv[2];
if (!target) {
  console.error('Usage: node scripts/stage.mjs <absolute-path-to-chatgpt-sites-working-copy>');
  process.exit(1);
}

const dst = resolve(target);
const srcRoot = resolve(new URL('..', import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1'));

mkdirSync(join(dst, 'worker'), { recursive: true });
mkdirSync(join(dst, 'scripts'), { recursive: true });
mkdirSync(join(dst, 'drizzle'), { recursive: true });
mkdirSync(join(dst, '.openai'), { recursive: true });

for (const name of ['shanghai', 'storage', 'fusion', 'sync', 'admin', 'tools', 'index']) {
  copyFileSync(join(srcRoot, 'worker', `${name}.js`), join(dst, 'worker', `${name}.js`));
}
copyFileSync(join(srcRoot, 'scripts', 'build.mjs'), join(dst, 'scripts', 'build.mjs'));
copyFileSync(join(srcRoot, 'drizzle', '0000_health_hub.sql'), join(dst, 'drizzle', '0000_health_hub.sql'));
copyFileSync(join(srcRoot, 'package.json'), join(dst, 'package.json'));

// Preserve existing project_id in target .openai/hosting.json if present
const dstHosting = join(dst, '.openai', 'hosting.json');
if (existsSync(dstHosting)) {
  const existing = JSON.parse(readFileSync(dstHosting, 'utf8'));
  const merged = { ...existing, d1: 'DB', r2: null, capabilities: ['mcp'] };
  writeFileSync(dstHosting, JSON.stringify(merged, null, 2) + '\n');
} else {
  copyFileSync(join(srcRoot, '.openai', 'hosting.json'), dstHosting);
}

console.log('Staged site-plugin into:', dst);
