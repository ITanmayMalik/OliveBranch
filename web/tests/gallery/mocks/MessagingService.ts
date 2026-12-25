// Gallery only: made-up friends, chats and tickets.
import type { ChatMembershipEvent, Conversation, Message } from "../../../src/services/MessagingService";
import { DAY, HOUR, MIN, NOW, identity, params } from "./data";
export * from "../../../src/services/MessagingService";

const base = { friendshipId: "", lastMessage: "", type: "SUPPORT" as const, adminUid: "", closedAt: 0 };
const names = { "u-maya": "maya_rivers", "u-sam": "sam_okafor", "u-priya": "priya_nair", "u-staff": "jordan_lee", "u-admin": "alex_admin" };
const room = (value: Partial<Conversation> & Pick<Conversation, "id" | "participantIds">): Conversation => ({
  ...base, updatedAt: NOW, ownerUid: "u-maya", staffUid: "u-staff", supportOrigin: "SUPPORT", supportTag: "SUPPORT",
  participantUsernames: Object.fromEntries(value.participantIds.map((id) => [id, names[id as keyof typeof names] ?? "friend"])), ...value,
});
const direct = (id: string, other: string, lastMessage: string, age: number) => room({
  id, participantIds: [identity.uid, other], type: "DIRECT", friendshipId: `f-${id}`, ownerUid: "", staffUid: "",
  supportOrigin: "", supportTag: "", lastMessage, updatedAt: NOW - age,
});
const otherFriend = identity.uid === "u-sam" ? "u-maya" : "u-sam";
const conversations: Conversation[] = [
  direct("dm1", otherFriend, "See you at four.", 5 * MIN),
  direct("dm2", "u-priya", "I have the spare key.", DAY),
  room({ id: "support", participantIds: ["u-maya", "u-staff"], ticketNumber: 501, lastMessage: "We can talk now.", updatedAt: NOW - HOUR,
    ...(params.has("handover") ? { staffClockedOutAt: NOW - 10 * MIN } : {}) }),
  room({ id: "consult", participantIds: ["u-maya", "u-staff"], ticketNumber: 500, supportOrigin: "PLAN_CONSULT", supportTag: "PLAN_CONSULT", lastMessage: "Plan review", updatedAt: NOW - 3 * HOUR }),
  room({ id: "escalated", participantIds: ["u-maya", "u-staff", "u-admin"], ticketNumber: 498, adminUid: "u-admin", supportTag: "NEEDS_ADMIN", lastMessage: "An admin joined.", updatedAt: NOW - 2 * HOUR }),
  room({ id: "closed", participantIds: ["u-maya", "u-staff"], ticketNumber: 471, closedAt: NOW - 3 * DAY, lastMessage: "Ticket closed.", updatedAt: NOW - 3 * DAY }),
];

export async function register() {}
export async function messageDevice() { return { deviceId: "gallery" }; }
export async function unwrapRoomKeyBytes() { return new Uint8Array(32); }
export async function prepareSupportTickets() {}
export async function subscribeSocial(_uid: string, update: (value: unknown) => void) {
  update({
    friends: [
      { friendshipId: "f-dm1", friendUid: otherFriend, friendUsername: names[otherFriend] },
      { friendshipId: "f-dm2", friendUid: "u-priya", friendUsername: "priya_nair" },
    ],
    incoming: [{ id: "r1", senderUid: "u-rae", senderUsername: "rae_wilson", recipientUid: identity.uid, recipientUsername: identity.username, friendshipId: "f-r1" }],
    outgoing: [],
  });
  return () => {};
}
export async function subscribeConversations(uid: string, update: (rows: Conversation[]) => void) {
  update(conversations.filter((item) => item.participantIds.includes(uid)));
  return () => {};
}
export async function roomKey() { return crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, false, ["encrypt"]); }
export async function subscribeMessages(id: string, _key: CryptoKey, update: (rows: Message[]) => void) {
  const chat = conversations.find((item) => item.id === id)!;
  const other = chat.participantIds.find((uid) => uid !== identity.uid)!;
  const say = (index: number, mine: boolean, body: string): Message => ({
    id: `${id}-${index}`, senderUid: mine ? identity.uid : other,
    senderUsername: mine ? identity.username : chat.participantUsernames[other], body, deleted: false, clientSentAt: NOW - (10 - index) * MIN,
  });
  update([
    say(1, false, "Are you okay to talk?"),
    say(2, true, "Yes, for a few minutes."),
    say(3, true, "SHARED_MEDIA:photo:Front door.png"),
    say(4, false, "Got it. I am here."),
    say(5, false, "See you at four."),
  ]);
  return () => {};
}
export async function subscribeChatDeviceKey(_id: string, _uid: string, update: (available: boolean) => void) {
  update(true);
  return () => {};
}
export async function subscribeMembershipEvents(id: string, update: (rows: ChatMembershipEvent[]) => void) {
  update(id === "escalated" ? [{ id: "m1", action: "ADMIN_HELP_REQUESTED", actorUid: "u-staff", actorName: "Olive Staff", participantUid: "", participantName: "", createdAt: NOW - HOUR }] : []);
  return () => {};
}
export async function acceptRequest() {}
export async function dismissRequest() {}
export async function removeTicketFriend() {}
export async function sendMessage() {}
export async function unsendMessage() {}
export async function encryptChatMessage() { return "gallery"; }
