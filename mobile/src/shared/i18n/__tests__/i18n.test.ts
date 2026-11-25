import { en } from '../en';
import { resolveLocale, translate } from '../index';
import { ro } from '../ro';

describe('i18n', () => {
  it('resolveLocaleSystemRomanianDevice', () => {
    expect(resolveLocale('system', 'ro-RO')).toBe('ro');
    expect(resolveLocale('system', 'ro')).toBe('ro');
    expect(resolveLocale('system', 'en-US')).toBe('en');
    expect(resolveLocale('system', 'de-DE')).toBe('en');
    expect(resolveLocale('en', 'ro-RO')).toBe('en');
    expect(resolveLocale('ro', 'en-US')).toBe('ro');
  });

  it('missingRoKeyFallsBackToEn', () => {
    // Romanian is complete now, so the safety net is shown with a Romanian overlay that lacks `cars`.
    jest.isolateModules(() => {
      jest.doMock('../ro', () => ({ ro: { account: { signOut: 'Deconectare' } } }));
      // eslint-disable-next-line @typescript-eslint/no-require-imports
      const partial = require('../index') as typeof import('../index');
      expect(partial.translate('ro', 'cars.add')).toBe(en.cars.add);
      expect(partial.translate('ro', 'account.signOut')).toBe('Deconectare');
    });
    expect(translate('ro', 'account.signOut')).toBe(ro.account?.signOut);
    expect(translate('ro', 'account.signOut')).not.toBe(en.account.signOut);
  });
});

describe('Romanian counts', () => {
  it('puts "de" only before 20 and up outside x01–x19', () => {
    const count = ro.timeline!.eventCount!;
    expect([0, 1, 2, 19, 20, 100, 101, 119, 120].map(count)).toEqual([
      '0 evenimente',
      '1 eveniment',
      '2 evenimente',
      '19 evenimente',
      '20 de evenimente',
      '100 de evenimente',
      '101 evenimente',
      '119 evenimente',
      '120 de evenimente',
    ]);
  });

  it('counts the days left on a document the same way', () => {
    const expiresIn = ro.event!.validity!.expiresIn!;
    expect([0, 1, 12, 20, 101].map(expiresIn)).toEqual(['Expiră în 0 zile', 'Expiră în 1 zi', 'Expiră în 12 zile', 'Expiră în 20 de zile', 'Expiră în 101 zile']);
  });
});

describe('Romanian vehicle counts', () => {
  const counts = [0, 1, 2, 19, 20, 101, 119, 120];
  it('counts pending ownership claims', () => {
    expect(counts.map(ro.vehicle!.claimsBanner!)).toEqual([
      '0 cereri de proprietate în așteptare',
      '1 cerere de proprietate în așteptare',
      '2 cereri de proprietate în așteptare',
      '19 cereri de proprietate în așteptare',
      '20 de cereri de proprietate în așteptare',
      '101 cereri de proprietate în așteptare',
      '119 cereri de proprietate în așteptare',
      '120 de cereri de proprietate în așteptare',
    ]);
  });

  it('counts the events under the History tab title', () => {
    expect([1, 2, 20].map(ro.timeline!.tabSubtitle!)).toEqual(['Istoric · 1 eveniment', 'Istoric · 2 evenimente', 'Istoric · 20 de evenimente']);
  });
});

describe('Romanian record counts', () => {
  const counts = [0, 1, 2, 19, 20, 101, 119, 120];
  it('counts files and documents on a record', () => {
    expect(counts.map(ro.event!.check!.files!)).toEqual(['0 fișiere', '1 fișier', '2 fișiere', '19 fișiere', '20 de fișiere', '101 fișiere', '119 fișiere', '120 de fișiere']);
    expect(counts.map(ro.event!.documents!.count!)).toEqual(['0 documente', '1 document', '2 documente', '19 documente', '20 de documente', '101 documente', '119 documente', '120 de documente']);
  });

  it('counts the months of an insurance preset', () => {
    expect([1, 2, 12, 20].map(ro.event!.presetMonths!)).toEqual(['1 lună', '2 luni', '12 luni', '20 de luni']);
  });
});

describe('Romanian fuel counts', () => {
  const counts = [0, 1, 2, 19, 20, 101, 119, 120];
  it('counts fill-ups in a period', () => {
    expect(counts.map((n) => ro.fuelLog!.stats!.historyCount!(n, '6 luni'))).toEqual([
      '0 alimentări în 6 luni',
      '1 alimentare în 6 luni',
      '2 alimentări în 6 luni',
      '19 alimentări în 6 luni',
      '20 de alimentări în 6 luni',
      '101 alimentări în 6 luni',
      '119 alimentări în 6 luni',
      '120 de alimentări în 6 luni',
    ]);
  });

  it('counts tanks of a grade', () => {
    expect([1, 2, 19, 20].map(ro.fuelLog!.stats!.gradeTanks!)).toEqual(['1 rezervor', '2 rezervoare', '19 rezervoare', '20 de rezervoare']);
  });
});

describe('Romanian passport and scan texts', () => {
  it('keeps the expiry choices as whole phrases', () => {
    expect(ro.passport!.expiry![30]).toBe('În 30 de zile');
    expect(ro.scans!.upload!(1)).toBe('Încarcă fotografia');
    expect(ro.scans!.upload!(3)).toBe('Încarcă 3 fotografii');
    expect(ro.scans!.upload!(20)).toBe('Încarcă 20 de fotografii');
  });
});

describe('Romanian deadline texts', () => {
  it('counts the days of a deadline', () => {
    expect([0, 1, 2, 19, 20, 101, 120].map((n) => ro.deadlines!.until!('10 mar. 2027', n))).toEqual([
      'până la 10 mar. 2027 · 0 zile',
      'până la 10 mar. 2027 · 1 zi',
      'până la 10 mar. 2027 · 2 zile',
      'până la 10 mar. 2027 · 19 zile',
      'până la 10 mar. 2027 · 20 de zile',
      'până la 10 mar. 2027 · 101 zile',
      'până la 10 mar. 2027 · 120 de zile',
    ]);
  });

  it('lists the reminder days with the right unit', () => {
    expect(ro.deadlines!.footerOn!([30, 7, 1])).toBe('Memento-uri: cu 30, 7 și 1 zi înainte și în ziua expirării');
    expect(ro.deadlines!.footerOn!([30])).toBe('Memento-uri: cu 30 de zile înainte și în ziua expirării');
    expect(ro.deadlines!.footerOn!([])).toBe('Memento-uri: în ziua expirării');
  });

  it('words the reminder notifications', () => {
    expect(ro.deadlines!.notification!.title!('ITP', 0)).toBe('ITP expiră azi');
    expect(ro.deadlines!.notification!.title!('RCA', 20)).toBe('RCA expiră în 20 de zile');
    expect(ro.deadlines!.notification!.tireTitle!('winter')).toBe('Este timpul pentru anvelopele de iarnă');
  });
});

describe('Romanian counts found in review', () => {
  it('uses "de" and the right verb when documents fail to upload', () => {
    expect(ro.event!.documents!.failedUploads!(3, 20)).toBe('3 din 20 de documente nu s-au încărcat.');
    expect(ro.event!.documents!.failedUploads!(1, 3)).toBe('1 din 3 documente nu s-a încărcat.');
    expect(ro.event!.documents!.failedUploads!(1, 1)).toBe('1 din 1 document nu s-a încărcat.');
  });

  it('uses "de" in the grade caption', () => {
    expect(ro.fuelLog!.stats!.gradeCaption!(12, 25)).toBe('Pe baza a 12 și 25 de rezervoare');
  });

  it('uses "de" in the account counts', () => {
    expect([1, 2, 20].map(ro.account!.stats!.vehicles!)).toEqual(['1 mașină', '2 mașini', '20 de mașini']);
    expect([1, 2, 20].map(ro.account!.stats!.events!)).toEqual(['1 înregistrare', '2 înregistrări', '20 de înregistrări']);
    expect([1, 2, 20].map(ro.account!.stats!.passports!)).toEqual(['1 pașaport', '2 pașapoarte', '20 de pașapoarte']);
  });

  it('starts the month sentence with a capital', () => {
    expect(ro.fuelLog!.stats!.monthSoFar!('noiembrie', '412 RON')).toBe('Noiembrie încă nu s-a încheiat: 412 RON până acum.');
  });
});
