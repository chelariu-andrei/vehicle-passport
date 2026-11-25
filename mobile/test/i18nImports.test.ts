import fs from 'fs';
import path from 'path';

/**
 * Directories (relative to `mobile/`) that may still import the English texts directly.
 * Each migration task removes its own; the last task replaces this test with a lint rule.
 */
export const ALLOWED_EN_IMPORTERS: readonly string[] = [
  'src/features/vehicle',
  'src/features/event',
  'src/features/fuel',
  'src/features/scan',
  'src/features/passport',
  'src/features/deadlines',
  'src/features/auth',
  'src/features/account',
  'src/shared/design',
  'src/shared/validation',
  'src/shared/viewer',
  'src/shared/api',
  'app/_layout.tsx',
  'app/dev',
];

const root = path.resolve(__dirname, '..');
const IMPORTS_EN = /from\s+['"][^'"]*i18n\/en['"]/;

function sources(dir: string): string[] {
  return fs.readdirSync(dir, { withFileTypes: true }).flatMap((entry) => {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) return entry.name === 'node_modules' || entry.name === 'generated' ? [] : sources(full);
    return /\.tsx?$/.test(entry.name) && !/\.test\.tsx?$/.test(entry.name) && !/\.steps\.tsx?$/.test(entry.name) ? [full] : [];
  });
}

describe('direct English imports', () => {
  it('stay inside the directories not yet migrated', () => {
    const offenders = ['src', 'app']
      .flatMap((top) => sources(path.join(root, top)))
      .map((file) => path.relative(root, file).split(path.sep).join('/'))
      .filter((file) => !file.startsWith('src/shared/i18n/'))
      .filter((file) => IMPORTS_EN.test(fs.readFileSync(path.join(root, file), 'utf8')))
      .filter((file) => !ALLOWED_EN_IMPORTERS.some((allowed) => file === allowed || file.startsWith(`${allowed}/`)));
    expect(offenders).toEqual([]);
  });

  it('lists only places that still import English', () => {
    const stale = ALLOWED_EN_IMPORTERS.filter((allowed) => {
      const target = path.join(root, allowed);
      const files = fs.statSync(target).isDirectory() ? sources(target) : [target];
      return !files.some((file) => IMPORTS_EN.test(fs.readFileSync(file, 'utf8')));
    });
    expect(stale).toEqual([]);
  });
});
