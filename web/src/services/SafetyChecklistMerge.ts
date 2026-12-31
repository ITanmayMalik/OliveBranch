// Three-way checklist merging for sections the server cannot read (issue #32). The same rules as
// functions/src/safetyChecklistMerge.js and mergeSafetyChecklist on Android.
type Row = Record<string, unknown>;

const equal = (first: unknown, second: unknown): boolean => {
  if (first === second) return true;
  if (!first || !second || typeof first !== "object" || typeof second !== "object" ||
      Array.isArray(first) !== Array.isArray(second)) return false;
  const keys = Object.keys(first);
  return keys.length === Object.keys(second).length &&
    keys.every((key) => key in second && equal((first as Row)[key], (second as Row)[key]));
};

function rows(value: string): Row[] | null {
  try {
    const data = JSON.parse(value) as { oliveSafetyChecklist?: unknown; items?: unknown };
    if (data?.oliveSafetyChecklist !== 1 || !Array.isArray(data.items) || data.items.length > 80) return null;
    const ids = new Set<string>();
    for (const item of data.items as Row[]) {
      if (!item || typeof item.id !== "string" || !item.id || ids.has(item.id) ||
          typeof item.text !== "string" || typeof item.checked !== "boolean") return null;
      ids.add(item.id);
    }
    return data.items as Row[];
  } catch {
    return null;
  }
}

/**
 * `localValue` keeps this device's choice where both changed the same thing, `remoteValue` the other one.
 * Null when the values cannot be merged, for example free text.
 */
export function mergeChecklist(baseValue: string, localValue: string, remoteValue: string) {
  const base = rows(baseValue), local = rows(localValue), remote = rows(remoteValue);
  if (!base || !local || !remote) return null;
  const byId = (items: Row[]) => new Map(items.map((item) => [item.id as string, item]));
  const original = byId(base), mine = byId(local), theirs = byId(remote);
  const localRows: Row[] = [], remoteRows: Row[] = [];
  let conflicted = false;
  for (const id of new Set([...theirs.keys(), ...mine.keys()])) {
    const before = original.get(id), a = mine.get(id), b = theirs.get(id);
    let localRow: Row | undefined, remoteRow: Row | undefined;
    if (equal(a, before)) localRow = remoteRow = b;
    else if (equal(b, before) || equal(a, b)) localRow = remoteRow = a;
    else if (!a || !b) {
      conflicted = true;
      localRow = a;
      remoteRow = b;
    } else {
      localRow = {};
      remoteRow = {};
      for (const key of new Set([...Object.keys(before ?? {}), ...Object.keys(a), ...Object.keys(b)])) {
        let localProperty: unknown, remoteProperty: unknown;
        const first = a[key], second = b[key], old = before?.[key];
        if (equal(first, old)) localProperty = remoteProperty = second;
        else if (equal(second, old) || equal(first, second)) localProperty = remoteProperty = first;
        else if ((key === "attachmentIds" || key === "excludedAttachmentIds") &&
            Array.isArray(first) && Array.isArray(second) && (!old || Array.isArray(old))) {
          const removed = new Set(((old as unknown[] | undefined) ?? [])
            .filter((value) => !first.includes(value) || !second.includes(value)));
          localProperty = remoteProperty = [...new Set([...second, ...first])].filter((value) => !removed.has(value));
        } else {
          conflicted = true;
          localProperty = first;
          remoteProperty = second;
        }
        if (localProperty !== undefined) localRow[key] = localProperty;
        if (remoteProperty !== undefined) remoteRow[key] = remoteProperty;
      }
    }
    if (localRow) localRows.push(localRow);
    if (remoteRow) remoteRows.push(remoteRow);
  }
  const encode = (items: Row[]) => JSON.stringify({ oliveSafetyChecklist: 1, items });
  const result = { localValue: encode(localRows), remoteValue: encode(remoteRows), conflicted };
  if (localRows.length > 80 || remoteRows.length > 80 || result.localValue.length > 4000 ||
      result.remoteValue.length > 4000) return null;
  return result;
}
