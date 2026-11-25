import { readFileSync } from 'node:fs';
import { join } from 'node:path';

/* A checked shield reads as "verified"; only VERIFIED evidence may say that (design section 2). */
test('the tab bar uses no shield or verified icon', () => {
  const layout = readFileSync(join(__dirname, '../app/(tabs)/_layout.tsx'), 'utf8');
  expect(layout).not.toMatch(/shield/i);
  expect(layout).not.toMatch(/verified_user/);
});

test('the first tab is the Car tab', () => {
  const layout = readFileSync(join(__dirname, '../app/(tabs)/_layout.tsx'), 'utf8');
  expect(layout).toMatch(/tabs\.car\b/);
  expect(layout).not.toMatch(/tabs\.garage/);
});

test('the tabs are Car, History, Passports and Account, with Scans hidden', () => {
  const layout = readFileSync(join(__dirname, '../app/(tabs)/_layout.tsx'), 'utf8');
  const triggers = [...layout.matchAll(/<NativeTabs\.Trigger name="([^"]+)"([^>]*)>/g)];
  const visible = triggers.filter(([, , rest]) => !/\bhidden\b/.test(rest)).map(([, name]) => name);
  expect(visible).toEqual(['index', 'history', 'passports', 'account']);
  const scans = triggers.find(([, name]) => name === 'scans');
  expect(scans?.[2]).toMatch(/\bhidden\b/);
});

test('History uses a clock icon', () => {
  const layout = readFileSync(join(__dirname, '../app/(tabs)/_layout.tsx'), 'utf8');
  expect(layout).toMatch(/tabs\.history/);
  expect(layout).toMatch(/sf="clock\.arrow\.circlepath" md="history"/);
});
