import { beforeEach, expect, it, vi } from "vitest";
import { accounts } from "./AccountService";
import { activeFriendInvite } from "./ActiveFriendInvite";

const read = vi.hoisted(() => vi.fn());
vi.mock("./AccountService", () => ({ accounts: { identity: null }, firebase: async () => ({ db: "db" }) }));
vi.mock("firebase/firestore", () => ({ doc: (...path: string[]) => path.join("/"), getDocFromServer: read }));

const session = accounts as { identity: { uid: string } | null };
const row = (value: Record<string, unknown>) => ({ get: (field: string) => value[field] });
const valid = { code: "12345678", expiresAt: 2000, claimedBy: "", revokedAt: 0 };

beforeEach(() => {
  read.mockReset();
  session.identity = { uid: "owner" };
});

it("returns only an invite that can still be used", async () => {
  read.mockResolvedValueOnce(row(valid));
  await expect(activeFriendInvite("owner", 1000)).resolves.toEqual({
    code: "12345678", link: "https://yourolivebranch.ca/get/?invite=12345678", expiresAt: 2000,
  });
  expect(read).toHaveBeenCalledWith("db/friendInviteOwners/owner");
  for (const change of [{ code: undefined }, { claimedBy: "friend" }, { revokedAt: 5 }, { expiresAt: 1000 }]) {
    read.mockResolvedValueOnce(row({ ...valid, ...change }));
    await expect(activeFriendInvite("owner", 1000)).resolves.toBeNull();
  }
});

it("never returns a code after the account locks or changes", async () => {
  read.mockImplementationOnce(async () => { session.identity = null; return row(valid); });
  await expect(activeFriendInvite("owner", 1000)).resolves.toBeNull();
  await expect(activeFriendInvite("owner", 1000)).resolves.toBeNull();
  expect(read).toHaveBeenCalledTimes(1);
});
