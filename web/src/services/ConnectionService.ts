// Users and safe contacts: asks the server to remove, block or unblock a person.
import { callProtected } from "./FriendInviteService";

/** Someone this account is or was connected with. */
export interface ConnectionPerson { uid: string; name: string }
/** `groups` holds the member names of each open group that both people are still in. */
export interface ConnectionEnd { groups: string[][]; checkIn: "" | "nobody" | "fewer" }

/** Everything ends on the server. An error means that it is not certain that everything ended. */
export async function endConnection(uid: string, block: boolean): Promise<ConnectionEnd> {
  const answer = (await callProtected(block ? "connectionBlock" : "connectionRemove", { uid })) as {
    done?: boolean; groups?: { names?: string[] }[]; checkIn?: string;
  } | undefined;
  if (answer?.done !== true) throw new Error("Not finished");
  return {
    groups: (answer.groups ?? []).map((group) => group.names ?? []),
    checkIn: answer.checkIn === "nobody" || answer.checkIn === "fewer" ? answer.checkIn : "",
  };
}

export async function unblockPerson(uid: string): Promise<void> {
  await callProtected("connectionUnblock", { uid });
}

export async function blockedPeople(): Promise<ConnectionPerson[]> {
  const answer = (await callProtected("connectionBlockedPeople", {})) as { people: { uid: string; username: string }[] };
  return answer.people.map(({ uid, username }) => ({ uid, name: username }));
}
