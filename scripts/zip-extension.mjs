import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.resolve(__dirname, '..');
const extDir = path.join(rootDir, 'extension');
const outDir = path.join(extDir, 'dist');
const zipPath = path.join(outDir, 'workpilot-form-assist.zip');
const stageDir = path.join(outDir, '_stage');

const RUNTIME_ENTRIES = [
  'manifest.json',
  'popup.html',
  'popup.js',
  'icons',
  'src',
];

function copyFiltered(src, dest) {
  const stat = fs.statSync(src);
  if (stat.isDirectory()) {
    const base = path.basename(src);
    if (base === 'node_modules' || base === 'tests' || base === 'dist') return;
    fs.mkdirSync(dest, { recursive: true });
    for (const entry of fs.readdirSync(src)) {
      copyFiltered(path.join(src, entry), path.join(dest, entry));
    }
    return;
  }
  if (src.endsWith('.map') || src.endsWith('.md') || src.endsWith('.test.mjs')) return;
  fs.mkdirSync(path.dirname(dest), { recursive: true });
  fs.copyFileSync(src, dest);
}

fs.rmSync(stageDir, { recursive: true, force: true });
fs.mkdirSync(stageDir, { recursive: true });
fs.mkdirSync(outDir, { recursive: true });
if (fs.existsSync(zipPath)) fs.unlinkSync(zipPath);

for (const rel of RUNTIME_ENTRIES) {
  const full = path.join(extDir, rel);
  if (!fs.existsSync(full)) {
    throw new Error(`Missing required extension runtime entry: ${rel}`);
  }
  copyFiltered(full, path.join(stageDir, rel));
}

// Create cross-platform ZIP with POSIX forward-slash entry names (never Windows backslashes).
const pyScript = `
import os, sys, zipfile
stage_dir, zip_path = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(zip_path, 'w', compression=zipfile.ZIP_DEFLATED) as zf:
    for root, dirs, files in os.walk(stage_dir):
        dirs.sort()
        for f in sorted(files):
            full = os.path.join(root, f)
            arc = os.path.relpath(full, stage_dir).replace(os.sep, '/')
            zf.write(full, arc)
`;

try {
  execFileSync('python', ['-c', pyScript, stageDir, zipPath], { stdio: 'inherit' });
} catch {
  // Fallback to zip CLI or PowerShell if python isn't available
  if (process.platform === 'win32') {
    execFileSync(
      'powershell.exe',
      ['-NoProfile', '-Command', `Compress-Archive -Path '${stageDir}\\*' -DestinationPath '${zipPath}' -Force`],
      { stdio: 'inherit' },
    );
  } else {
    execFileSync('zip', ['-r', zipPath, '.'], { cwd: stageDir, stdio: 'inherit' });
  }
}

fs.rmSync(stageDir, { recursive: true, force: true });
const bytes = fs.statSync(zipPath).size;
console.log(`Built store-ready package: ${zipPath} (${bytes} bytes)`);
