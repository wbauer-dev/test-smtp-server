import { fileType, formatSize, hue, initials, parseAddress } from './format';

describe('formatSize', () => {
  it('formats bytes, kilobytes and megabytes', () => {
    expect(formatSize(0)).toBe('0 B');
    expect(formatSize(1023)).toBe('1023 B');
    expect(formatSize(1536)).toBe('1.5 KB');
    expect(formatSize(20 * 1024)).toBe('20 KB');
    expect(formatSize(5 * 1024 * 1024)).toBe('5.0 MB');
  });

  it('marks unknown sizes', () => {
    expect(formatSize(-1)).toBe('?');
  });
});

describe('parseAddress', () => {
  it('splits name and address', () => {
    expect(parseAddress('Lena Hofer <lena@example.org>')).toEqual({ name: 'Lena Hofer', address: 'lena@example.org' });
  });

  it('takes anything else as a bare address', () => {
    expect(parseAddress('ops@example.com')).toEqual({ name: null, address: 'ops@example.com' });
    expect(parseAddress('<ops@example.com>')).toEqual({ name: null, address: 'ops@example.com' });
    expect(parseAddress('A <a@example.com>, B <b@example.com>').name).toBeNull();
  });
});

describe('initials', () => {
  it('uses the first and last name', () => {
    expect(initials('Lena Maria Hofer <lena@example.org>')).toBe('LH');
    expect(initials('Billing <billing@example.com>')).toBe('B');
    expect(initials('Ömer Ünal <x@example.com>')).toBe('ÖÜ');
  });

  it('falls back to the address', () => {
    expect(initials('monitor@example.com')).toBe('M');
    expect(initials('"" <_42@example.com>')).toBe('4');
    expect(initials('')).toBe('?');
  });
});

describe('hue', () => {
  it('is the same for the same address, whatever the name', () => {
    expect(hue('Lena <lena@example.org>')).toBe(hue('LENA@example.org'));
    expect(hue('lena@example.org')).not.toBe(hue('max@example.com'));
    expect(hue('x@example.com')).toBeGreaterThanOrEqual(0);
    expect(hue('x@example.com')).toBeLessThan(360);
  });
});

describe('fileType', () => {
  it('shows the extension', () => {
    expect(fileType('INV-2026-1042.pdf')).toBe('PDF');
    expect(fileType('usage.csv')).toBe('CSV');
  });

  it('says FILE when there is no short extension', () => {
    expect(fileType('attachment-1')).toBe('FILE');
    expect(fileType('.bashrc')).toBe('FILE');
    expect(fileType('backup.verylong')).toBe('FILE');
  });
});
