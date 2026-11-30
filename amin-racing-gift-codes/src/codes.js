// Code normalisation and secure generation.

// no 0/O, 1/I/L, to avoid confusion when typing codes
export const ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';

const DIGIT_MAP = {
  '۰': '0', '۱': '1', '۲': '2', '۳': '3', '۴': '4', '۵': '5', '۶': '6', '۷': '7', '۸': '8', '۹': '9',
  '٠': '0', '١': '1', '٢': '2', '٣': '3', '٤': '4', '٥': '5', '٦': '6', '٧': '7', '٨': '8', '٩': '9',
};

/** Canonical lookup form: Persian/Arabic digits -> ASCII, upper-case, letters/digits only. */
export function canonical(input) {
  if (typeof input !== 'string') return '';
  let s = '';
  for (const ch of input.normalize('NFKC')) s += DIGIT_MAP[ch] ?? ch;
  return s.toUpperCase().replace(/[^A-Z0-9]/g, '');
}

/** Display form of a manual code: upper-case, single dashes, no other symbols. */
export function displayForm(input) {
  let s = '';
  for (const ch of String(input).normalize('NFKC')) s += DIGIT_MAP[ch] ?? ch;
  return s.toUpperCase().replace(/[\s_]+/g, '-').replace(/[^A-Z0-9-]/g, '').replace(/-+/g, '-').replace(/^-|-$/g, '');
}

export function validManual(input) {
  const c = canonical(input);
  return c.length >= 4 && c.length <= 32;
}

/** Cryptographically random code like AR7K-X92P-MQ5L (groups of 4). */
export function randomCode(groups = 3, prefix = '') {
  const n = groups * 4;
  const out = [];
  const buf = new Uint8Array(n * 2);
  crypto.getRandomValues(buf);
  const limit = 256 - (256 % ALPHABET.length); // rejection sampling: no modulo bias
  let i = 0;
  while (out.length < n) {
    if (i >= buf.length) { crypto.getRandomValues(buf); i = 0; }
    const b = buf[i++];
    if (b < limit) out.push(ALPHABET[b % ALPHABET.length]);
  }
  const parts = [];
  for (let g = 0; g < groups; g++) parts.push(out.slice(g * 4, g * 4 + 4).join(''));
  const p = displayForm(prefix);
  return (p ? p + '-' : '') + parts.join('-');
}
