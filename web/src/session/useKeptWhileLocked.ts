// Safe Contacts, Staff and Admins: keeps unsent work while the app lock replaces the page.
import { useEffect, useRef, useState } from "react";
import { accounts } from "../services/AccountService";

// Only in this tab's memory, and forgotten as soon as the account leaves.
const kept = new Map<string, unknown>();

export function clearKeptWork() {
  kept.clear();
}

/** Like useState, but a value on a page closed by the app lock is there again after unlocking. */
export function useKeptWhileLocked<T>(key: string, initial: T) {
  const [value, setValue] = useState<T>(() => (kept.has(key) ? (kept.get(key) as T) : initial));
  const latest = useRef(value);
  latest.current = value;
  useEffect(() => {
    kept.delete(key);
    return () => {
      if (accounts.lockedIdentity) kept.set(key, latest.current);
    };
  }, [key]);
  return [value, setValue] as const;
}
