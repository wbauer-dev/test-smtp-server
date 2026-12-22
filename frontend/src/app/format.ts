const UNITS = ['KB', 'MB', 'GB'];

/** Formats a byte count for display, e.g. 1536 as "1.5 KB". */
export function formatSize(bytes: number): string {
  if (bytes < 0) {
    return '?';
  }
  if (bytes < 1024) {
    return `${bytes} B`;
  }
  let value = bytes / 1024;
  let unit = 0;
  while (value >= 1024 && unit < UNITS.length - 1) {
    value /= 1024;
    unit++;
  }
  return `${value < 10 ? value.toFixed(1) : Math.round(value)} ${UNITS[unit]}`;
}
