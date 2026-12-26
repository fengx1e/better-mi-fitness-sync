import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { trainingRoot } from './training-root.mjs';

// Use the exact same source checkout during bundling, rendering and the optional JVM round trip.
const cwd = fileURLToPath(new URL('../', import.meta.url));
const env = { ...process.env, GANGJI_REPO: trainingRoot(),
  HUB_NATIVE_E2E: process.argv.includes('--native') ? '1' : '0' };
for (const args of [['scripts/build.mjs'], ['scripts/build-unified.mjs'], ['--test', 'test/*.test.mjs']]) {
  execFileSync(process.execPath, args, { cwd, env, stdio: 'inherit' });
}
