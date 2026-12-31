// Web app users: reads and writes friend requests and encrypted chats.
import {
  collection,
  doc,
  getDoc,
  getDocs,
  getDocsFromServer,
  setDoc,
  deleteDoc,
  onSnapshot,
  query,
  where,
  orderBy,
  limitToLast,
  limit,
  writeBatch,
  serverTimestamp,
  runTransaction,
} from "firebase/firestore";
import { accountKeysetSession, firebase } from "./AccountService";
import { database } from "./LocalDataStore";
import { restoreChatKey, decryptChatMessage, chatKeyGeneration, readChatHistory, changeChatKeyFrom, archivedChatKeys, sameKey,
  type ArchivedChatKey } from "./ChatKeyHistory";
import { authorizeMessagingPeer } from "./FriendInviteService";
import { accountKeysetWrappers } from "./AccountKeysetCrypto";
import type { Identity } from "../domain/DomainModels";
export interface Friend {
  friendshipId: string;
  friendUid: string;
  friendUsername: string;
}
export interface Request {
  id: string;
  senderUid: string;
  senderUsername: string;
  recipientUid: string;
  recipientUsername: string;
  friendshipId: string;
}
export interface Message {
  id: string;
  senderUid: string;
  senderUsername: string;
  body: string;
  ciphertext?: string;
  keyGeneration?: number;
  deleted: boolean;
  clientSentAt: number;
}

const membershipActions = [
  "ADDED", "REMOVED", "ADMIN_HELP_REQUESTED", "STAFF_CLOCKED_OUT", "STAFF_RETURNED", "STAFF_REPLACED",
] as const;

export interface ChatMembershipEvent {
  id: string;
  action: (typeof membershipActions)[number];
  actorUid: string;
  actorName: string;
  participantUid: string;
  participantName: string;
  createdAt: number;
}
export interface Conversation {
  keyGeneration?: number;
  roomKeyGeneration?: number;
  keyHistory?: string;
  id: string;
  friendshipId: string;
  participantIds: string[];
  participantUsernames: Record<string, string>;
  lastMessage: string;
  updatedAt: number;
  type: "DIRECT" | "SUPPORT";
  ownerUid: string;
  staffUid: string;
  adminUid: string;
  supportOrigin: "" | "PLAN_CONSULT" | "SUPPORT";
  supportTag: "" | "PLAN_CONSULT" | "SUPPORT" | "NEEDS_ADMIN";
  closedAt: number;
  ticketNumber?: number;
  // Server-written: 0 or absent while the assigned staff member is on duty.
  staffClockedOutAt?: number;
  staffHandoverChoice?: "" | "WAIT";
  createdAt?: number;
  lastMessageId?: string;
  lastSenderUid?: string;
}

/**
 * In a ticket the server replaces the owner's username with a number, so staff never receive it. People who know the
 * owner still see the name that they know.
 */
export function knownName(uid: string, stored: string, current: Identity, friends: readonly Friend[]): string {
  if (!/^\d{24}$/.test(stored)) return stored;
  return uid === current.uid ? current.username
    : friends.find((friend) => friend.friendUid === uid)?.friendUsername ?? "Chat member";
}

export function chatSenderName(
  conversation: Conversation, message: Pick<Message, "senderUid" | "senderUsername">, viewerRole: Identity["role"],
  formerStaffUids?: ReadonlySet<string>,
): string {
  if (conversation.type === "SUPPORT") {
    if (conversation.adminUid && message.senderUid === conversation.adminUid) return "Olive Admin";
    // After a handover the earlier staff member stays anonymous rather than looking like a friend.
    if (message.senderUid !== conversation.ownerUid && message.senderUid !== conversation.staffUid &&
        formerStaffUids?.has(message.senderUid)) return "Olive Staff";
    if ((viewerRole === "STAFF" || viewerRole === "ADMIN") &&
        message.senderUid !== conversation.staffUid && message.senderUid !== conversation.adminUid) {
      return message.senderUid === conversation.ownerUid
        ? conversation.ticketNumber === undefined ? "Ticket" : `Ticket #${conversation.ticketNumber}`
        : "Friend";
    }
    if (viewerRole !== "STAFF" && viewerRole !== "ADMIN" &&
        conversation.staffUid && message.senderUid === conversation.staffUid) return "Olive Staff";
  }
  return message.senderUsername;
}

// Staff who clocked out of a chat earlier, read from its history, so their replies keep the staff label.
export function formerStaffUids(timeline: readonly ({ kind: "message" } | { kind: "membership"; event: ChatMembershipEvent })[]) {
  return new Set(timeline.flatMap((item) => item.kind === "membership" &&
    (item.event.action === "STAFF_CLOCKED_OUT" || item.event.action === "STAFF_RETURNED")
    ? [item.event.actorUid] : []));
}

export function membershipEventText(conversation: Conversation, event: ChatMembershipEvent, role: Identity["role"]): string {
  if (event.action === "ADMIN_HELP_REQUESTED") return "Admin help requested";
  if (event.action === "STAFF_CLOCKED_OUT") return "Olive Staff clocked out";
  if (event.action === "STAFF_RETURNED") return "Olive Staff is back";
  if (event.action === "STAFF_REPLACED") return "A new Olive Staff member joined the chat";
  const action = event.action === "ADDED" ? "added" : "removed";
  if (conversation.type === "SUPPORT" && (role === "STAFF" || role === "ADMIN")) {
    const ticket = conversation.ticketNumber === undefined ? "Ticket" : `Ticket #${conversation.ticketNumber}`;
    return `${ticket} ${action} a friend`;
  }
  return `${event.actorName || "Chat member"} ${action} ${event.participantName || "Chat member"}`;
}

export async function subscribeMembershipEvents(
  id: string, onUpdate: (events: ChatMembershipEvent[]) => void, actorUid?: string,
) {
  const { db } = await firebase();
  const events = collection(db, "conversations", id, "membershipEvents");
  return onSnapshot(
    actorUid ? query(events, where("actorUid", "==", actorUid)) : query(events, orderBy("createdAt"), limitToLast(250)),
    { includeMetadataChanges: true },
    (snapshot) => {
      if (snapshot.metadata.fromCache) return;
      onUpdate(snapshot.docs.flatMap((row) => {
        const { action, actorUid, actorName, participantUid, participantName, createdAt } = row.data();
        // Actions added by newer servers are skipped instead of breaking the chat.
        if (!membershipActions.includes(action) || typeof actorUid !== "string" ||
            (typeof participantUid !== "string" && !String(action).startsWith("STAFF_")) ||
            !createdAt?.toMillis) return [];
        return [{ id: row.id, action, actorUid, actorName: String(actorName ?? ""),
          participantUid: String(participantUid ?? ""), participantName: String(participantName ?? ""),
          createdAt: createdAt.toMillis() }];
      }));
    },
    () => onUpdate([]),
  );
}

export async function removeTicketFriend(conversationId: string, participantUid: string) {
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  await httpsCallable(functions, "conversationRemoveParticipant")({ conversationId, participantUid });
}

/** Opens a separate support ticket for the people in this chat. Staff never see the chat it came from. */
export async function requestStaffForChat(conversationId: string): Promise<string> {
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  const result = await httpsCallable<{ conversationId: string }, { conversationId: string }>(
    functions, "conversationRequestStaff",
  )({ conversationId });
  return result.data.conversationId;
}

/**
 * Staff and admins: finds the first message that still waits for an answer.
 * Only sender and time are used, so nothing has to be decrypted. Returns 0 when staff or an admin wrote last.
 */
export async function ticketWaitingSince(conversation: Conversation): Promise<number> {
  const fromStaff = (uid: unknown) => Boolean(uid) && (uid === conversation.staffUid || uid === conversation.adminUid);
  if (!conversation.lastMessageId) return conversation.createdAt || conversation.updatedAt;
  if (fromStaff(conversation.lastSenderUid)) return 0;
  const { db } = await firebase();
  const latest = await getDocs(query(
    collection(db, "conversations", conversation.id, "messages"), orderBy("sentAt"), limitToLast(30),
  ));
  let since = 0;
  for (const row of [...latest.docs].reverse()) {
    if (fromStaff(row.get("senderUid"))) break;
    since = row.get("sentAt")?.toMillis?.() ?? since;
  }
  return since || conversation.updatedAt;
}
// Turns encrypted bytes into text so Firebase can store them safely.
const bytesToBase64 = (value: ArrayBuffer | Uint8Array) => {
  const bytes = value instanceof Uint8Array ? value : new Uint8Array(value);
  let binary = "";
  bytes.forEach((byte) => (binary += String.fromCharCode(byte)));
  return btoa(binary);
};
// Turns saved Base64 text back into bytes so the browser can decrypt it.
const base64ToBytes = (value: string) =>
  Uint8Array.from(atob(value), (character) => character.charCodeAt(0));
// Loads this browser's chat keys. A new key pair is made and saved on this device when none exists.
async function messagingKeys(uid: string): Promise<CryptoKeyPair> {
  const db = await database;
  const id = `message-keys:${uid}`;
  const saved = await db.get("device", id);
  if (saved?.publicKey && saved?.privateKey) return saved as CryptoKeyPair;
  const pair = (await crypto.subtle.generateKey(
    {
      name: "RSA-OAEP",
      modulusLength: 2048,
      publicExponent: new Uint8Array([1, 0, 1]),
      hash: "SHA-256",
    },
    false,
    ["encrypt", "decrypt"],
  )) as CryptoKeyPair;
  await db.put("device", pair, id);
  return pair;
}
// Exports the public chat key as text so other devices can use it to share a room key.
async function encodedPublicKey(uid: string) {
  const pair = await messagingKeys(uid);
  return bytesToBase64(await crypto.subtle.exportKey("spki", pair.publicKey));
}
// Builds a safe ID for this browser from its public key, without exposing the private key.
export async function messageDevice(uid: string) {
  const publicKey = await encodedPublicKey(uid);
  const digest = new Uint8Array(
    await crypto.subtle.digest("SHA-256", base64ToBytes(publicKey)),
  );
  const deviceId = bytesToBase64(digest.slice(0, 18))
    .replaceAll("+", "-")
    .replaceAll("/", "_")
    .replaceAll("=", "");
  return { deviceId, publicKey };
}
// Reads another device's public key so this browser can encrypt a room key for it.
async function importPublicKey(value: string, hash = "SHA-256") {
  return crypto.subtle.importKey(
    "spki",
    base64ToBytes(value),
    { name: "RSA-OAEP", hash },
    false,
    ["encrypt"],
  );
}
// Locks a chat room key with one device's public key so only that device can open it.
async function wrapRoomKey(raw: Uint8Array, publicKey: string, hash = "SHA-256") {
  return bytesToBase64(
    await crypto.subtle.encrypt(
      { name: "RSA-OAEP" },
      await importPublicKey(publicKey, hash),
      raw.buffer.slice(
        raw.byteOffset,
        raw.byteOffset + raw.byteLength,
      ) as ArrayBuffer,
    ),
  );
}
// Opens a saved room key with this browser's private key and returns its raw bytes.
export async function unwrapRoomKeyBytes(uid: string, value: string) {
  const pair = await messagingKeys(uid);
  return new Uint8Array(await crypto.subtle.decrypt(
    { name: "RSA-OAEP" },
    pair.privateKey,
    base64ToBytes(value),
  ));
}
let namedKey = "";
// Tells the server that this chat key and this browser's sign-in are one device, so the key is not reported as another one.
async function nameThisBrowser(uid: string, deviceId: string) {
  if (namedKey === deviceId) return;
  namedKey = deviceId;
  await import("./AccountDevicesService").then((devices) => devices.recordThisBrowser(uid, true)).catch(() => undefined);
}
// Registers this account and browser for secure chat. It saves only the public key in Firebase.
export async function register(identity: Identity) {
  const { db } = await firebase();
  const { deviceId, publicKey } = await messageDevice(identity.uid);
  const reference = doc(db, "messageDirectory", identity.username.toLowerCase());
  const existing = await getDoc(reference);
  if (existing.exists() && existing.data().uid !== identity.uid)
    throw new Error("That username belongs to another account.");
  if (!existing.exists())
    await setDoc(reference, {
        uid: identity.uid,
        username: identity.username.toLowerCase(),
        publicKey,
        updatedAt: serverTimestamp(),
      });
  await nameThisBrowser(identity.uid, deviceId);
  await setDoc(doc(reference, "devices", deviceId), {
    uid: identity.uid,
    deviceId,
    publicKey,
    platform: "WEB",
    mgf1Digest: "SHA-256",
    updatedAt: serverTimestamp(),
  }, { merge: true });
}

export async function prepareSupportTickets() {
  const { functions } = await firebase();
  const { httpsCallable } = await import("firebase/functions");
  await httpsCallable(functions, "supportTicketsPrepare")();
}
// Keeps the friends and request lists up to date. Three Firebase listeners are closed when the page leaves.
export async function subscribeSocial(
  uid: string,
  callback: (value: {
    friends: Friend[];
    incoming: Request[];
    outgoing: Request[];
  }) => void,
  onError: (error: Error) => void,
) {
  const { db } = await firebase();
  const value: { friends: Friend[]; incoming: Request[]; outgoing: Request[] } =
    { friends: [], incoming: [], outgoing: [] };
  const cleanups = [
    onSnapshot(
      collection(db, "friendLists", uid, "friends"),
      (s) => {
        value.friends = s.docs.map((d) => d.data() as Friend);
        callback({ ...value });
      },
      onError,
    ),
    ...(["recipientUid", "senderUid"] as const).map((field, index) =>
      onSnapshot(
        query(collection(db, "friendRequests"), where(field, "==", uid)),
        (s) => {
          value[index === 0 ? "incoming" : "outgoing"] = s.docs.map(
            (d) => ({ ...d.data(), id: d.id }) as Request,
          );
          callback({ ...value });
        },
        onError,
      ),
    ),
  ];
  return () => cleanups.forEach((stop) => stop());
}
// Accepts a friend request and starts a blank direct chat. One batch keeps both friend lists in sync.
export async function acceptRequest(current: Identity, request: Request) {
  if (request.recipientUid !== current.uid)
    throw new Error("Only the recipient can accept.");
  await register(current);
  const { db } = await firebase();
  const id = request.friendshipId;
  const participantIds = [current.uid, request.senderUid].sort();
  const participantUsernames = {
    [current.uid]: current.username.toLowerCase(),
    [request.senderUid]: request.senderUsername,
  };
  const batch = writeBatch(db);
  batch.set(doc(db, "friendships", id), {
    participantIds,
    participantUsernames,
    acceptedRequestId: request.id,
    createdAt: serverTimestamp(),
  });
  batch.set(doc(db, "friendLists", current.uid, "friends", id), {
    friendshipId: id,
    friendUid: request.senderUid,
    friendUsername: request.senderUsername,
    createdAt: serverTimestamp(),
  });
  batch.set(doc(db, "friendLists", request.senderUid, "friends", id), {
    friendshipId: id,
    friendUid: current.uid,
    friendUsername: current.username.toLowerCase(),
    createdAt: serverTimestamp(),
  });
  batch.set(doc(db, "conversations", id), {
    friendshipId: id,
    participantIds,
    participantUsernames,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
    lastMessage: "",
    lastMessageId: "",
    lastSenderUid: "",
  });
  batch.delete(doc(db, "friendRequests", request.id));
  await batch.commit();
}
// Removes a friend request that was declined or cancelled.
export async function dismissRequest(request: Request) {
  const { db } = await firebase();
  await deleteDoc(doc(db, "friendRequests", request.id));
}
// Watches the newest chat messages and decrypts each one with the room key before showing it.
export async function subscribeMessages(
  id: string,
  roomKey: CryptoKey,
  callback: (messages: Message[]) => void,
  onError: (error: Error) => void,
) {
  const { db } = await firebase();
  return onSnapshot(
    query(
      collection(db, "conversations", id, "messages"),
      orderBy("sentAt"),
      limitToLast(250),
    ),
    async (snapshot) => {
      const messages = await Promise.all(
        snapshot.docs.map(async (row) => {
          const value = row.data() as Omit<Message, "id" | "body">;
          let body = "";
          // Deleted messages stay blank. All other saved messages are decrypted before they are shown.
          if (!value.deleted && value.ciphertext) {
            // A bad or missing key should not crash the chat, so show a clear message when decryption fails.
            try {
              body = await decryptChatMessage(value.ciphertext, roomKey, value.keyGeneration ?? 0);
            } catch {
              body = "Unable to decrypt this message on this device.";
            }
          }
          return { ...value, id: row.id, body } as Message;
        }),
      );
      callback(messages);
    },
    onError,
  );
}
// Watches every chat that includes this account and keeps the newest chats at the top.
export async function subscribeConversations(
  uid: string,
  callback: (conversations: Conversation[]) => void,
  onError: (error: Error) => void,
) {
  const { db } = await firebase();
  return onSnapshot(
    query(collection(db, "conversations"), where("participantIds", "array-contains", uid)),
    { includeMetadataChanges: true },
    (snapshot) => {
      if (snapshot.metadata.fromCache) return;
      callback(snapshot.docs.map((row) => {
        const data = row.data();
        return {
          id: row.id,
          friendshipId: String(data.friendshipId ?? row.id),
          participantIds: Array.isArray(data.participantIds) ? data.participantIds : [],
          participantUsernames: data.participantUsernames ?? {},
          lastMessage: String(data.lastMessage ?? ""),
          updatedAt: data.updatedAt?.toMillis?.() ?? 0,
          type: data.type === "SUPPORT" ? "SUPPORT" : "DIRECT",
          ownerUid: String(data.ownerUid ?? ""),
          staffUid: String(data.staffUid ?? ""),
          adminUid: String(data.adminUid ?? ""),
          supportOrigin: data.supportOrigin ?? "",
          supportTag: data.supportTag ?? "",
          closedAt: data.closedAt?.toMillis?.() ?? 0,
          createdAt: data.createdAt?.toMillis?.() ?? 0,
          lastMessageId: String(data.lastMessageId ?? ""),
          lastSenderUid: String(data.lastSenderUid ?? ""),
          staffClockedOutAt: Number(data.staffClockedOutAt) || 0,
          staffHandoverChoice: data.staffHandoverChoice === "WAIT" ? "WAIT" : "",
          keyGeneration: Number(data.keyGeneration) || 0,
          roomKeyGeneration: Number(data.roomKeyGeneration) || 0,
          keyHistory: String(data.keyHistory ?? ""),
          ticketNumber: Number.isSafeInteger(data.ticketNumber) && data.ticketNumber >= 0 ? data.ticketNumber : undefined,
        } as Conversation;
      }).sort((a, b) => b.updatedAt - a.updatedAt));
    },
    onError,
  );
}

export async function subscribeChatDeviceKey(id: string, uid: string, onAvailability: (available: boolean) => void) {
  const { db } = await firebase();
  const device = await messageDevice(uid);
  return onSnapshot(
    doc(db, "conversations", id, "deviceKeys", `${uid}--${device.deviceId}`),
    { includeMetadataChanges: true },
    (snapshot) => {
      if (!snapshot.metadata.fromCache) onAvailability(snapshot.exists());
    },
    () => onAvailability(false),
  );
}
// Chooses the chat title. Users see an anonymous Olive Staff label, while staff see the user's name.
export function conversationName(conversation: Conversation, current: Identity) {
  if (conversation.type === "SUPPORT") {
    const label = conversation.supportTag === "NEEDS_ADMIN" ? "Admin Ticket"
      : conversation.supportOrigin === "PLAN_CONSULT" || conversation.supportTag === "PLAN_CONSULT"
        ? "Consult Ticket" : "Support Ticket";
    return conversation.ticketNumber === undefined ? label : `${label} #${conversation.ticketNumber}`;
  }
  // Every other member is named, so a group is never mistaken for the one to one chat with its first member.
  return Object.entries(conversation.participantUsernames)
    .filter(([uid]) => uid !== current.uid).map(([, name]) => name).join(", ") || "Conversation";
}
// Warnings only. Neither one ever stops a person from reading or sending.
export const CHAT_KEYS_CHANGED_WARNING =
  "The encryption keys for this chat changed unexpectedly. Someone may have tampered with them. You can still send messages.";
export const CHAT_NEW_DEVICE_WARNING =
  "A new device that has not been confirmed was added to an account in this chat. It can read the messages here.";

// Remembers hashes of the keys this browser has used, so a change that loses or replaces one can be noticed.
async function keysReplaced(uid: string, id: string, raw: Uint8Array, generation: number, history: string,
  hasMessages: boolean) {
  const keys = (await readChatHistory(raw, generation, history)) ?? new Map<number, Uint8Array>();
  keys.set(generation, raw);
  const now: Record<string, string> = {};
  for (const [epoch, key] of keys) {
    now[epoch] = btoa(String.fromCharCode(...new Uint8Array(await crypto.subtle.digest("SHA-256", key.slice().buffer))));
  }
  try {
    const name = `olive-chat-keys:${uid}:${id}`;
    const saved: Record<string, string> = JSON.parse(localStorage.getItem(name) ?? "{}");
    localStorage.setItem(name, JSON.stringify(now));
    // A chat with no messages may be given a new first key.
    return hasMessages && Object.entries(saved).some(([epoch, hash]) => now[epoch] !== hash);
  } catch {
    return false;
  }
}

/** Watches the members' devices for one that its owner has not confirmed. */
export async function subscribeDeviceWarning(conversation: Conversation, callback: (unconfirmed: boolean) => void) {
  const { db } = await firebase();
  const found = new Set<string>();
  const stops: (() => void)[] = [];
  for (const name of Object.values(conversation.participantUsernames)) {
    const username = name.trim().toLowerCase();
    // One member who cannot be read must not hide the warning for the others.
    await authorizeMessagingPeer(username).then(() => {
      stops.push(onSnapshot(collection(db, "messageDirectory", username, "devices"), (devices) => {
        if (devices.docs.some((device) => device.data().unconfirmed === true)) found.add(username);
        else found.delete(username);
        callback(found.size > 0);
      }, () => undefined));
    }).catch(() => undefined);
  }
  return () => stops.forEach((stop) => stop());
}

// Gets the secure key for a chat. It reuses this browser's key or creates one key for every approved participant.
export async function roomKey(id: string, current: Identity, conversationData: Conversation,
  warn?: (text: string) => void) {
  await register(current);
  const { db, functions } = await firebase();
  if (conversationData.type === "SUPPORT") {
    const { httpsCallable } = await import("firebase/functions");
    const result = await httpsCallable<
      { conversationId: string },
      { participantIds?: string[]; participantUsernames: Record<string, string> }
    >(
      functions, "conversationPrepareKeys",
    )({ conversationId: id });
    const nextNames = result.data.participantUsernames;
    const nextIds = Array.isArray(result.data.participantIds) &&
        result.data.participantIds.includes(current.uid) &&
        result.data.participantIds.length >= 2
      ? result.data.participantIds
      : current.uid in nextNames && Object.keys(nextNames).length >= 2
        ? Object.keys(nextNames)
        : conversationData.participantIds;
    conversationData = { ...conversationData, participantIds: nextIds, participantUsernames: nextNames };
  }
  const {httpsCallable} = await import("firebase/functions");
  await httpsCallable(functions, "conversationPrepareKeyChange")({conversationId: id});
  const device = await messageDevice(current.uid);
  const conversation = doc(db, "conversations", id);
  const snapshot = await getDoc(conversation);
  if (!snapshot.exists()) throw new Error("This conversation is no longer available.");
  let data = snapshot.data();
  const participants: string[] = Array.isArray(data.participantIds) ? data.participantIds : [];
  if (!participants.includes(current.uid)) throw new Error("This conversation is no longer available.");
  conversationData = {...conversationData, participantIds: participants};
  const active = Number(data.roomKeyGeneration ?? 0);
  let required = Number(data.keyGeneration ?? 0);
  if (!Number.isSafeInteger(active) || !Number.isSafeInteger(required) || active < 0 || required < active) throw new Error("Invalid chat key generation");
  const history = String(data.keyHistory ?? "");
  const deviceReference = doc(db, "conversations", id, "deviceKeys", `${current.uid}--${device.deviceId}`);
  let oldRaw: Uint8Array | null = null;
  let selectedRaw: Uint8Array | null = null;
  let known = new Map<number, Uint8Array>();
  try {
    const opened = await openCurrentKey(id, current.uid, device, data, deviceReference);
    oldRaw = opened.raw;
    if (active > 0 && !data.closedAt) known = await readKeyArchive(id, current.uid, device).catch(() => new Map());
    // Damaged means an earlier key that the server kept is missing now, or the copy made for this browser is junk.
    let broken = false;
    let damaged = false;
    if (known.size) {
      if (oldRaw) {
        const readable = await readChatHistory(oldRaw, active, history);
        damaged = [...known].some(([generation, raw]) => generation < active && !sameKey(readable?.get(generation), raw));
      } else {
        const listed = await getDoc(doc(db, "messageDirectory", current.username.toLowerCase()));
        broken = listed.get("publicKey") === device.publicKey && !opened.roomRaw;
        damaged = broken;
      }
    }
    if (damaged) warn?.(CHAT_KEYS_CHANGED_WARNING);
    if (damaged && active === required) {
      // Only the server can start a new key change. If it cannot, the chat opens as it did before.
      await httpsCallable(functions, "conversationRestoreChatKey")({conversationId: id, generation: active}).catch(() => undefined);
      const restarted = await getDoc(conversation);
      data = restarted.data() ?? data;
      if (Number(data.roomKeyGeneration ?? 0) !== active) throw new Error("Conversation changed. Reopen this chat to refresh its key.");
      required = Number(data.keyGeneration ?? 0);
    }
    if (oldRaw && active === required) {
      const key = await restoreChatKey(oldRaw, active, history);
      if (await keysReplaced(current.uid, id, oldRaw, active, history, Boolean(data.lastMessageId))) {
        warn?.(CHAT_KEYS_CHANGED_WARNING);
      }
      await shareRoomKeyWithParticipants(id, conversationData, current.uid, oldRaw, active).catch(() => undefined);
      return key;
    }
    // A pending change keeps every key that can still be opened, from the chat itself and from the archive.
    const usable = required > active && Boolean(oldRaw || (broken && known.size));
    const directory = await Promise.all(participants.map(async uid => {
      const username = conversationData.participantUsernames[uid];
      if (!username) return [uid, ""] as const;
      await authorizeMessagingPeer(username);
      const row = await getDoc(doc(db, "messageDirectory", username.toLowerCase()));
      return [uid, row.get("uid") === uid ? String(row.data()?.publicKey ?? "") : ""] as const;
    }));
    const publicKeys: Record<string, string> = Object.fromEntries(directory);
    if (Object.values(publicKeys).some(key => !key)) throw new Error("Every person in this chat must open the updated app before secure messages can be sent.");
    const messages = usable ? null : await getDocsFromServer(query(collection(conversation, "messages"), limit(1)));
    const result = await runTransaction(db, async transaction => {
      const currentSnapshot = await transaction.get(conversation);
      const value = currentSnapshot.data();
      if (!currentSnapshot.exists() || !value || value.participantIds.length !== participants.length ||
          value.participantIds.some((uid: string) => !participants.includes(uid)) ||
          Number(value.keyGeneration ?? 0) !== required || Number(value.roomKeyGeneration ?? 0) !== active) {
        throw new Error("Conversation changed. Reopen this chat to refresh its key.");
      }
      if (!usable && (!messages?.empty || value.lastMessageId || value.keyHistory)) throw new Error(
        "Open this chat on an existing authorized device to approve this browser.",
      );
      selectedRaw?.fill(0);
      let encryptedHistory = "";
      if (usable) {
        const keys = (oldRaw && await readChatHistory(oldRaw, active, history)) || new Map<number, Uint8Array>();
        known.forEach((raw, generation) => keys.set(generation, raw));
        if (oldRaw) keys.set(active, oldRaw);
        const changed = await changeChatKeyFrom(keys, required);
        selectedRaw = changed.raw;
        encryptedHistory = changed.encryptedHistory;
      } else selectedRaw = crypto.getRandomValues(new Uint8Array(32));
      const raw = selectedRaw;
      const wrapped = Object.fromEntries(await Promise.all(Object.entries(publicKeys).map(async ([uid, key]) => [uid, await wrapRoomKey(raw, key)])));
      const own = await wrapRoomKey(raw, device.publicKey);
      const recovery: Record<string, unknown> = {};
      if (required > active) {
        const entries = await Promise.all(participants.map(async uid => {
          const directory = await transaction.get(doc(db, "accountKeyDirectories", uid));
          if (!directory.exists()) {
            if (value.accountRoomKeys?.[uid]) throw new Error("Account recovery directory unavailable");
            return null;
          }
          return [uid, await accountKeysetWrappers.wrap(uid, raw, directory.data())] as const;
        }));
        recovery.accountRoomKeys = Object.fromEntries(entries.filter(entry => entry !== null));
        recovery.accountRoomKeyGeneration = required;
      }
      transaction.update(conversation, {roomKeys: wrapped, participantPublicKeys: publicKeys,
        roomKeyGeneration: required, keyHistory: encryptedHistory, ...recovery, updatedAt: serverTimestamp()});
      return {own, encryptedHistory};
    });
    await setDoc(deviceReference, {uid: current.uid, deviceId: device.deviceId, publicKey: device.publicKey,
      wrappedKey: result.own, keyGeneration: required, updatedAt: serverTimestamp()});
    const raw = selectedRaw as Uint8Array | null;
    if (!raw) throw new Error("Conversation key unavailable");
    const key = await restoreChatKey(raw, required, result.encryptedHistory);
    if (await keysReplaced(current.uid, id, raw, required, result.encryptedHistory, Boolean(data.lastMessageId))) {
      warn?.(CHAT_KEYS_CHANGED_WARNING);
    }
    await shareRoomKeyWithParticipants(id, conversationData, current.uid, raw, required);
    return key;
  } finally {
    oldRaw?.fill(0);
    (selectedRaw as Uint8Array | null)?.fill(0);
  }
}

type MessageDevice = Awaited<ReturnType<typeof messageDevice>>;

// Opens the current key. Any member can write a well formed junk copy, so a copy is checked before it is trusted.
async function openCurrentKey(id: string, uid: string, device: MessageDevice, data: Record<string, any>,
  deviceReference: ReturnType<typeof doc>) {
  const { db } = await firebase();
  const active = Number(data.roomKeyGeneration ?? 0);
  const history = String(data.keyHistory ?? "");
  const unwrap = (value: unknown) => unwrapRoomKeyBytes(uid, String(value)).catch(() => null);
  const saved = await getDoc(deviceReference);
  const hasDeviceCopy = saved.exists() && Number(saved.data()?.keyGeneration ?? 0) === active;
  const deviceRaw = hasDeviceCopy ? await unwrap(saved.data()?.wrappedKey) : null;
  const roomRaw = data.participantPublicKeys?.[uid] === device.publicKey && data.roomKeys?.[uid]
    ? await unwrap(data.roomKeys[uid]) : null;
  const accountRaw = Number(data.accountRoomKeyGeneration ?? 0) === active
    ? await accountKeysetWrappers.unwrap(uid, data.accountRoomKeys?.[uid], accountKeysetSession.current(uid)).catch(() => null)
    : null;
  // The history bundle proves a key. Before the first change there is none, so the newest messages stand in.
  let samples: string[] = [];
  if (!history && deviceRaw && !sameKey(deviceRaw, roomRaw)) {
    const rows = await getDocs(query(collection(db, "conversations", id, "messages"), orderBy("sentAt"), limitToLast(5)))
      .catch(() => null);
    samples = rows?.docs.map((row) => row.data()).filter((value) => !value.deleted && value.ciphertext &&
      Number(value.keyGeneration ?? 0) === active).map((value) => String(value.ciphertext)) ?? [];
  }
  const proves = async (raw: Uint8Array) => {
    if (history) return Boolean(await readChatHistory(raw, active, history));
    if (!samples.length) return true;
    const key = await restoreChatKey(raw, active, "");
    return (await Promise.allSettled(samples.map((text) => decryptChatMessage(text, key, active))))
      .some((result) => result.status === "fulfilled");
  };
  let verified: Uint8Array | null = null;
  for (const raw of [roomRaw, accountRaw, deviceRaw]) {
    if (raw && await proves(raw)) { verified = raw; break; }
  }
  // Nobody else may overwrite this copy, so remove a bad one and let a member send a new one.
  if (hasDeviceCopy && (!deviceRaw || (verified ? !sameKey(deviceRaw, verified) : Boolean(history)))) {
    await deleteDoc(deviceReference).catch(() => undefined);
  }
  // An unproven device copy is never trusted. The chat's own envelopes still are when the history itself is bad.
  return {raw: verified ?? roomRaw ?? accountRaw, roomRaw};
}

// Reads the keys that earlier changes replaced, as far as this member can still open them.
async function readKeyArchive(id: string, uid: string, device: MessageDevice) {
  const { db } = await firebase();
  const rows = await getDocs(collection(db, "conversations", id, "keyArchive"));
  const conversationCopies: ArchivedChatKey[] = [];
  const deviceCopies: ArchivedChatKey[] = [];
  for (const row of rows.docs) {
    const value = row.data();
    const generation = Number(value.generation);
    if (!Number.isSafeInteger(generation) || generation < 0) continue;
    const candidates: Uint8Array[] = [];
    const tryRoomCopy = async (wrapped: unknown) => {
      const raw = await unwrapRoomKeyBytes(uid, String(wrapped)).catch(() => null);
      if (raw) candidates.push(raw);
    };
    if (value.deviceKeyId !== undefined) {
      if (value.deviceKeyId !== `${uid}--${device.deviceId}`) continue;
      await tryRoomCopy(value.wrappedKey);
      deviceCopies.push({generation, candidates});
      continue;
    }
    if (value.participantPublicKeys?.[uid] === device.publicKey && value.roomKeys?.[uid]) await tryRoomCopy(value.roomKeys[uid]);
    if (Number(value.accountRoomKeyGeneration ?? 0) === generation) {
      const raw = await accountKeysetWrappers.unwrap(uid, value.accountRoomKeys?.[uid], accountKeysetSession.current(uid))
        .catch(() => null);
      if (raw) candidates.push(raw);
    }
    conversationCopies.push({generation, keyHistory: String(value.keyHistory ?? ""), candidates});
  }
  return archivedChatKeys([...conversationCopies, ...deviceCopies]);
}

// Publishes device and account envelopes without ever sending the plaintext room key.
async function shareRoomKeyWithParticipants(id: string, conversation: Conversation, ownUid: string, raw: Uint8Array, generation: number) {
  const { db } = await firebase();
  // A chat with no messages may have just been given a new key, so every copy is sent again. After that the
  // rules refuse overwriting another member's current copy, so those are left alone.
  const empty = !(await getDoc(doc(db, "conversations", id))).data()?.lastMessageId;
  const published = new Map((await getDocs(collection(db, "conversations", id, "deviceKeys"))).docs
    .map((row) => [row.id, row.data()]));
  for (const uid of conversation.participantIds) {
    const username = conversation.participantUsernames[uid]?.trim().toLowerCase();
    if (!username) continue;
    await authorizeMessagingPeer(username);
    const devices = await getDocs(collection(db, "messageDirectory", username, "devices"));
    let batch = writeBatch(db);
    let count = 0;
    for (const device of devices.docs) {
      const value = device.data();
      if (value.uid !== uid || typeof value.publicKey !== "string" || typeof value.deviceId !== "string") continue;
      const saved = published.get(`${uid}--${value.deviceId}`);
      if (!empty && uid !== ownUid && saved && saved.publicKey === value.publicKey && Number(saved.keyGeneration ?? 0) >= generation) continue;
      batch.set(doc(db, "conversations", id, "deviceKeys", `${uid}--${value.deviceId}`), {
        uid, deviceId: value.deviceId, publicKey: value.publicKey, keyGeneration: generation,
        wrappedKey: await wrapRoomKey(raw, value.publicKey, value.mgf1Digest === "SHA-256" ? "SHA-256" : "SHA-1"),
        updatedAt: serverTimestamp(),
      });
      count++;
      if (count === 10) {
        // Another member may have written the same copy a moment ago. The next open fills any gap.
        await batch.commit().catch(() => undefined);
        batch = writeBatch(db);
        count = 0;
      }
    }
    if (count) await batch.commit().catch(() => undefined);
  }
  const wrappers = Object.fromEntries((await Promise.allSettled(
    conversation.participantIds.map(async (uid) => {
      const snapshot = await getDoc(doc(db, "accountKeyDirectories", uid));
      if (!snapshot.exists()) throw new Error("Account recovery is not enrolled.");
      return [uid, await accountKeysetWrappers.wrap(uid, raw, snapshot.data())] as const;
    }),
  )).flatMap((result) => result.status === "fulfilled" ? [result.value] : []));
  if (!Object.keys(wrappers).length) return;
  const reference = doc(db, "conversations", id);
  try {
    await runTransaction(db, async (transaction) => {
      const snapshot = await transaction.get(reference);
      if (!snapshot.exists()) throw new Error("This conversation is no longer available.");
      const currentParticipants = Array.isArray(snapshot.data().participantIds)
        ? snapshot.data().participantIds.filter((uid: unknown): uid is string => typeof uid === "string")
        : [];
      if (currentParticipants.length !== conversation.participantIds.length ||
          currentParticipants.some((uid: string) => !conversation.participantIds.includes(uid))) {
        throw new Error("Conversation membership changed during key distribution.");
      }
      if (Number(snapshot.data().keyGeneration ?? 0) !== generation || Number(snapshot.data().roomKeyGeneration ?? 0) !== generation) throw new Error("Conversation key changed");
      const saved = snapshot.data().accountRoomKeys;
      const retained = Number(snapshot.data().accountRoomKeyGeneration ?? 0) === generation && saved && typeof saved === "object" && !Array.isArray(saved)
        ? Object.fromEntries(Object.entries(saved).filter(([uid]) => currentParticipants.includes(uid)))
        : {};
      // Once a chat has messages, only missing copies can be added for others.
      const added = Object.fromEntries(Object.entries(wrappers)
        .filter(([uid]) => !snapshot.data().lastMessageId || uid === ownUid || !(uid in retained)));
      if (!Object.keys(added).length) return;
      transaction.update(reference, {
        accountRoomKeys: { ...retained, ...added },
        accountRoomKeyGeneration: generation,
        updatedAt: serverTimestamp(),
      });
    });
  } catch {
    // Device access remains usable; a later open can retry optional account recovery publication.
  }
}
// Encrypts a message on this browser, then saves only the locked text in Firebase.
export async function sendMessage(
  id: string,
  current: Identity,
  text: string,
  key: CryptoKey,
  chat?: Pick<Conversation, "participantUsernames">,
) {
  const body = text.trim().replace(/\r\n/g, "\n");
  if (!body || body.length > 2000)
    throw new Error("Messages must contain 1–2,000 characters.");
  const { db } = await firebase();
  const conversation = doc(db, "conversations", id);
  const message = doc(collection(conversation, "messages"));
  const ciphertext = await encryptChatMessage(body, key);
  const batch = writeBatch(db);
  batch.set(message, {
    senderUid: current.uid,
    senderUsername: chat?.participantUsernames[current.uid] || current.username.toLowerCase(),
    ciphertext,
    keyGeneration: chatKeyGeneration(key),
    deleted: false,
    sentAt: serverTimestamp(),
    clientSentAt: Date.now(),
  });
  batch.update(conversation, {
    lastMessage: "Secure message",
    lastMessageId: message.id,
    lastSenderUid: current.uid,
    updatedAt: serverTimestamp(),
  });
  await batch.commit();
}
export async function encryptChatMessage(body: string, key: CryptoKey) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const encrypted = new Uint8Array(
    await crypto.subtle.encrypt(
      { name: "AES-GCM", iv },
      key,
      new TextEncoder().encode(body),
    ),
  );
  const combined = new Uint8Array(iv.length + encrypted.length);
  combined.set(iv);
  combined.set(encrypted, iv.length);
  return bytesToBase64(combined);
}

// Un-sends the account's own message. The locked text is replaced and the chat preview is updated.
export async function unsendMessage(
  id: string,
  message: Message,
  current: Identity,
) {
  if (message.senderUid !== current.uid)
    throw new Error("You can only unsend your own messages.");
  const { db } = await firebase();
  const conversation = doc(db, "conversations", id);
  const messageRef = doc(conversation, "messages", message.id);
  await runTransaction(db, async (tx) => {
    const original = await tx.get(messageRef);
    const chat = await tx.get(conversation);
    if (original.data()?.senderUid !== current.uid || original.data()?.deleted)
      throw new Error("This message cannot be unsent.");
    tx.update(messageRef, {
      ...(original.data()?.ciphertext
        ? { ciphertext: "Message unsent" }
        : { body: "Message unsent" }),
      deleted: true,
      deletedAt: serverTimestamp(),
    });
    if (chat.data()?.lastMessageId === message.id)
      tx.update(conversation, {
        lastMessage: "Secure message",
        updatedAt: serverTimestamp(),
      });
  });
}
