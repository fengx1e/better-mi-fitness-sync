import { copyFileSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';

const file = relative => new URL(relative, import.meta.url);
const read = relative => readFileSync(file(relative), 'utf8');

const parts = ['shanghai', 'storage', 'fusion', 'sync', 'admin', 'tools', 'index'];
const output = parts.map(name => `// === worker/${name}.js ===\n` + read(`../worker/${name}.js`)).join('\n\n');

mkdirSync(file('../dist/server/'), { recursive: true });
mkdirSync(file('../dist/.openai/'), { recursive: true });
mkdirSync(file('../dist/drizzle/'), { recursive: true });
writeFileSync(file('../dist/server/index.js'), output);
copyFileSync(file('../.openai/hosting.json'), file('../dist/.openai/hosting.json'));
copyFileSync(file('../drizzle/0000_health_hub.sql'), file('../dist/drizzle/0000_health_hub.sql'));

console.log('Built site-plugin/dist/server/index.js (' + Buffer.byteLength(output, 'utf8') + ' bytes)');
