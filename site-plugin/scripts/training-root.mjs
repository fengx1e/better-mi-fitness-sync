import { existsSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export function trainingRoot() {
  const flag = process.argv.indexOf('--gangji');
  const source = flag >= 0 ? process.argv[flag + 1] :
    process.env.GANGJI_REPO || fileURLToPath(new URL('../../../laiyingde/', import.meta.url));
  if (!source || !existsSync(join(source, 'plugins/laiyingde-training-sites/worker/index.js'))) {
    throw new Error('Provide the integrated Laiyingde checkout via --gangji <path> or GANGJI_REPO.');
  }
  return resolve(source);
}
