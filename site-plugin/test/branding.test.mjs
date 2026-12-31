import assert from 'node:assert/strict';
import { globSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

test('app and Site copy use the current training name', () => {
  // Protocol identifiers (e.g. backup formats, request headers and database keys) remain compatible.
  const root = fileURLToPath(new URL('../../', import.meta.url));
  const files = globSync([
    'composeApp/src/*Main/**/*.{kt,xml,strings}',
    'site-plugin/worker/**/*.js',
    'site-plugin/dist{,-unified}/server/index.js',
    'README.md',
    'site-plugin/README.md',
    'docs/**/*.md',
  ], { cwd: root });
  assert.ok(files.length > 0);
  const outdated = /[杠槓]\s*[记記迹跡]|来硬的{2}|「「来硬的」」|(?<![\w/-])Gangji(?![\w/-])/u;
  const offenders = files.filter(path => outdated.test(readFileSync(join(root, path), 'utf8')));
  assert.deepEqual(offenders, []);
});
