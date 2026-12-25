// Gallery only: a made-up 8 digit invite.
import { DAY, NOW } from "./data";
export async function subscribeFriendInvite() { return () => {}; }
export async function createFriendInvite() { return { code: "48201937", link: `${location.origin}/get/?invite=48201937`, expiresAt: NOW + 2 * DAY }; }
export async function claimFriendInvite() { return { friendshipId: "f-new", username: "new_friend" }; }
export async function authorizeMessagingPeer() {}
