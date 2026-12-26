import { execFileSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { trainingRoot } from '../../scripts/training-root.mjs';

const here = fileURLToPath(new URL('.', import.meta.url));

export function runNative(target, fixture) {
  const phone = target === 'phone';
  const cwd = phone ? trainingRoot() : resolve(here, '../../..');
  const test = phone ? ':android:testDebugUnitTest' : ':composeApp:testAndroidHostTest';
  const dir = join(cwd, 'build', 'hub-e2e');
  mkdirSync(dir, { recursive: true });
  writeFileSync(join(dir, 'fixture.json'), JSON.stringify(fixture));
  const env = {
    ...process.env, HUB_FIXTURE_DIR: dir, HUB_TEST_SOURCE: join(here, target),
    HUB_INIT: join(here, 'native.gradle'), HUB_TASK: test,
  };
  const options = { cwd, stdio: 'inherit', env };
  if (process.platform === 'win32') {
    const cmd = phone ? './gradlew.bat' : 'gradle.bat';
    execFileSync('powershell.exe', ['-NoProfile', '-Command',
      // A daemon inheriting the Node test worker's output pipe can keep the runner alive on Windows.
      `& ${cmd} --offline --no-daemon --no-configuration-cache -I $env:HUB_INIT $env:HUB_TASK --tests '*SiteRoundTripTest' --rerun; exit $LASTEXITCODE`], options);
  } else {
    execFileSync(phone ? './gradlew' : 'gradle', ['--offline', '--no-configuration-cache',
      '-I', env.HUB_INIT, test, '--tests', '*SiteRoundTripTest', '--rerun'], options);
  }
  return dir;
}
