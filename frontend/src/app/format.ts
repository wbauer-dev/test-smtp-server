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

/** A sender or recipient as the server shows it: "Name <address>", or just the address. */
export interface Address {
  name: string | null;
  address: string;
}

/** Splits "Name <address>" into its parts; anything else counts as a bare address. */
export function parseAddress(display: string): Address {
  const match = /^([^<]*?)\s*<([^<>]+)>$/.exec(display.trim());
  if (!match) {
    return { name: null, address: display.trim() };
  }
  return { name: match[1] || null, address: match[2] };
}

/** Up to two letters for an avatar: the initials of the name, else the start of the address. */
export function initials(display: string): string {
  const { name, address } = parseAddress(display);
  const words = (name ?? '').split(/\s+/).filter((word) => /\p{L}/u.test(word));
  if (words.length >= 2) {
    return (first(words[0]) + first(words[words.length - 1])).toUpperCase();
  }
  if (words.length === 1) {
    return first(words[0]).toUpperCase();
  }
  return first(address.replace(/[^\p{L}\p{N}]/gu, '')).toUpperCase() || '?';
}

/** A hue from 0 to 359 that stays the same for an address, so each sender keeps its colour. */
export function hue(display: string): number {
  const key = parseAddress(display).address.toLowerCase();
  let hash = 0;
  for (const char of key) {
    hash = (hash * 31 + char.codePointAt(0)!) % 360;
  }
  return hash;
}

/** A short label for a file type, e.g. "PDF" for "invoice.pdf"; "FILE" without an extension. */
export function fileType(filename: string): string {
  const dot = filename.lastIndexOf('.');
  const extension = dot > 0 ? filename.slice(dot + 1) : '';
  return /^[a-z0-9]{1,4}$/i.test(extension) ? extension.toUpperCase() : 'FILE';
}

function first(text: string): string {
  return [...text][0] ?? '';
}
