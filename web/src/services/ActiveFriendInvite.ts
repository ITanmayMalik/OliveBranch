// Reads the signed-in account's current friend invite without creating one.
import { accounts, firebase } from "./AccountService";
import type { FriendInvite } from "./FriendInviteService";

export async function activeFriendInvite(uid: string, now = Date.now()): Promise<FriendInvite | null> {
  const { db } = await firebase();
  const { doc, getDocFromServer } = await import("firebase/firestore");
  if (accounts.identity?.uid !== uid) return null;
  const row = await getDocFromServer(doc(db, "friendInviteOwners", uid));
  if (accounts.identity?.uid !== uid) return null;
  const code = String(row.get("code") ?? "");
  const expiresAt = Number(row.get("expiresAt")) || 0;
  if (!code || row.get("claimedBy") || row.get("revokedAt") || expiresAt <= now) return null;
  return { code, link: `https://yourolivebranch.ca/get/?invite=${code}`, expiresAt };
}
