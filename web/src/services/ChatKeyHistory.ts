// Earlier keys are encrypted under the current chat key; raw keys are never persisted here.
const contexts = new WeakMap<CryptoKey, {generation: number; history: Map<number, CryptoKey>}>();
const encode = (bytes: Uint8Array) => btoa(String.fromCharCode(...bytes));
const decode = (text: string) => Uint8Array.from(atob(text), c => c.charCodeAt(0));
export const chatKeyGeneration = (key: CryptoKey) => contexts.get(key)?.generation ?? 0;
const importKey = (raw: Uint8Array) => crypto.subtle.importKey("raw", raw.slice().buffer, "AES-GCM", false, ["encrypt", "decrypt"]);

async function historyBytes(key: CryptoKey, encrypted: string): Promise<Record<string, string>> {
  if (!encrypted) return {};
  const data = decode(encrypted);
  const plain = await crypto.subtle.decrypt({name: "AES-GCM", iv: data.slice(0, 12)}, key, data.slice(12));
  const bytes = new Uint8Array(plain);
  try {
    const value = JSON.parse(new TextDecoder().decode(bytes));
    if (!value || typeof value !== "object" || Array.isArray(value)) throw new Error("Conversation history key unavailable");
    return value;
  } finally { bytes.fill(0); }
}
export async function restoreChatKey(raw: Uint8Array, generation: number, encryptedHistory: string) {
  if (!Number.isSafeInteger(generation) || generation < 0) throw new Error("Invalid chat key generation");
  const key = await importKey(raw);
  const history = new Map<number, CryptoKey>();
  for (const [name, encoded] of Object.entries(await historyBytes(key, encryptedHistory))) {
    const epoch = Number(name);
    if (!Number.isSafeInteger(epoch) || epoch < 0 || epoch >= generation || typeof encoded !== "string") throw new Error("Conversation history key unavailable");
    const bytes = decode(encoded);
    try {
      if (bytes.length !== 32) throw new Error("Conversation history key unavailable");
      history.set(epoch, await importKey(bytes));
    } finally { bytes.fill(0); }
  }
  contexts.set(key, {generation, history});
  return key;
}
/** The raw keys that the history bundle holds, or null when this key cannot open it. */
export async function readChatHistory(raw: Uint8Array, generation: number, encryptedHistory: string) {
  try {
    const key = await restoreChatKey(raw, generation, encryptedHistory);
    return new Map<number, Uint8Array>(Object.entries(await historyBytes(key, encryptedHistory)).map(([name, value]) => [Number(name), decode(value)]));
  } catch { return null; }
}
export async function changeChatKey(oldRaw: Uint8Array, active: number, required: number, encryptedHistory: string) {
  const keys = await readChatHistory(oldRaw, active, encryptedHistory);
  if (!keys) throw new Error("Conversation history key unavailable");
  return changeChatKeyFrom(keys.set(active, oldRaw), required);
}
/** Makes the key for a new generation and locks every earlier key under it. */
export async function changeChatKeyFrom(keys: Map<number, Uint8Array>, required: number) {
  if ([...keys.keys()].some(generation => generation >= required)) throw new Error("Invalid chat key change");
  const history = Object.fromEntries([...keys].map(([generation, key]) => [String(generation), encode(key)]));
  const raw = crypto.getRandomValues(new Uint8Array(32));
  try {
    const key = await importKey(raw);
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const plain = new TextEncoder().encode(JSON.stringify(history));
    try {
      const cipher = new Uint8Array(await crypto.subtle.encrypt({name: "AES-GCM", iv}, key, plain));
      const data = new Uint8Array(iv.length + cipher.length); data.set(iv); data.set(cipher, iv.length);
      return {raw, encryptedHistory: encode(data)};
    } finally { plain.fill(0); }
  } catch (error) { raw.fill(0); throw error; }
}

export const sameKey = (a?: Uint8Array | null, b?: Uint8Array | null) =>
  Boolean(a && b && a.length === b.length && a.every((value, index) => value === b[index]));

/** One replaced state: the envelopes this device can try for a generation, and that generation's history bundle. */
export interface ArchivedChatKey { generation: number; keyHistory?: string; candidates: Uint8Array[] }

/**
 * Collects every earlier key that this member can still open from the server's archive of replaced keys.
 * A key opened directly wins over a claim in a history bundle, and older records win over newer ones.
 */
export async function archivedChatKeys(entries: ArchivedChatKey[]) {
  const generations = new Map<number, {history?: string; candidates: Uint8Array[]}>();
  for (const entry of entries) {
    const found = generations.get(entry.generation) ?? {candidates: []};
    found.history ??= entry.keyHistory;
    found.candidates.push(...entry.candidates);
    generations.set(entry.generation, found);
  }
  const known = new Map<number, Uint8Array>();
  const claims: Map<number, Uint8Array>[] = [];
  for (const [generation, {history, candidates}] of [...generations].sort((a, b) => a[0] - b[0])) {
    for (const raw of candidates) {
      // A copy that cannot open its own generation's history is not that generation's key.
      const claimed = await readChatHistory(raw, generation, history ?? "");
      if (!claimed) continue;
      known.set(generation, raw);
      claims.push(claimed);
      break;
    }
  }
  for (const claimed of claims) for (const [generation, raw] of claimed) if (!known.has(generation)) known.set(generation, raw);
  return known;
}
export async function decryptChatMessage(ciphertext: string, key: CryptoKey, generation = 0) {
  const context = contexts.get(key);
  const selected = generation === (context?.generation ?? 0) ? key : context?.history.get(generation);
  if (!selected) throw new Error("Conversation history key unavailable");
  const data = decode(ciphertext);
  const plain = new Uint8Array(await crypto.subtle.decrypt({name: "AES-GCM", iv: data.slice(0, 12)}, selected, data.slice(12)));
  try { return new TextDecoder().decode(plain); } finally { plain.fill(0); }
}
