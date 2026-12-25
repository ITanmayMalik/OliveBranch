// Reads and writes friend invite codes: eight digits now, longer codes from before still work.
const shortCode = /^\d{8}$/;

export const isInviteCode = (code: string) => /^[A-Za-z0-9_-]{8,32}$/.test(code);

// Takes the code out of typed text or a pasted invite link. Dashes are kept only in older codes, which may contain them.
export function cleanInviteCode(input: string): string {
  const linked = input.match(/[?&]invite=([^&#\s]*)/)?.[1];
  const code = (linked ?? input).replace(/[\s\u200B-\u200F\u202A-\u202E\u2060-\u2069\uFEFF]+/g, "");
  const digits = code.replace(/[-\u2010-\u2015\u2212]/g, "");
  return shortCode.test(digits) ? digits : code;
}

// Shows an eight digit code as two groups. Older codes stay as they are.
export const groupedInviteCode = (code: string) =>
  shortCode.test(code) ? `${code.slice(0, 4)} ${code.slice(4)}` : code;

// Lets screen readers say each character instead of two large numbers.
export const spokenInviteCode = (code: string) => [...code].join(" ");
