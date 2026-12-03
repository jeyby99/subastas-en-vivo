// Runs the Maven wrapper of apps/api on Windows, macOS and Linux, so npm and Turborepo
// call the API with the same commands as the other apps (GPW-119).
const { spawnSync } = require('node:child_process');
const path = require('node:path');

const args = process.argv.slice(2);
const windows = process.platform === 'win32';
// mvnw is stored without the executable bit, so it runs through sh outside Windows.
const [command, commandArgs] = windows ? ['mvnw.cmd', args] : ['sh', ['mvnw', ...args]];
const result = spawnSync(command, commandArgs, {
  cwd: path.join(__dirname, '..'),
  stdio: 'inherit',
  shell: windows,
});

process.exit(result.status ?? 1);
