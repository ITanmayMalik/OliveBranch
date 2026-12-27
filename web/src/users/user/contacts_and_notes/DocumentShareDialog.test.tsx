// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { BrowserDocument } from "../../../services/MediaService";
import type { Friend, subscribeSocial as subscribe } from "../../../services/MessagingService";
import { DocumentShareDialog } from "./DocumentShareDialog";

const { identity, session, shareBrowserDocument, subscribeSocial } = vi.hoisted(() => ({
  identity: { uid: "owner-uid" },
  session: { busy: false, setPage: vi.fn(), perform: (work: () => Promise<void>) => work() },
  shareBrowserDocument: vi.fn(),
  subscribeSocial: vi.fn<typeof subscribe>(),
}));
vi.mock("../../../session/SessionProvider", () => ({ useSession: () => session }));
vi.mock("../../../services/AccountService", () => ({ accounts: { identity } }));
vi.mock("../../../services/MediaService", () => ({ shareBrowserDocument }));
vi.mock("../../../services/MessagingService", () => ({ subscribeSocial }));

const file: BrowserDocument = {
  id: "document-one", name: "Afternoon notes.txt", mimeType: "text/plain", ownerUid: identity.uid,
  createdAt: 1, approved: true, approvalMessage: "Internal review detail", ciphertextSize: 100,
  ciphertextSha256: "private-file-fingerprint", evidence: false,
};
const friend = (name: string): Friend => ({
  friendshipId: `friendship-${name}`, friendUid: `uid-${name}`, friendUsername: name,
});
const ada = friend("Ada");
const bea = friend("Bea");
const checkbox = (name: string) => screen.getByRole<HTMLInputElement>("checkbox", { name });
const button = (name: string | RegExp) => screen.getByRole<HTMLButtonElement>("button", { name });

function openDialog(document: BrowserDocument = file) {
  const onClose = vi.fn();
  const onShared = vi.fn();
  const dialog = () => <DocumentShareDialog document={document} onClose={onClose} onShared={onShared} />;
  return { ...render(dialog()), dialog, onClose, onShared };
}

async function showFriends(friends: Friend[]) {
  expect(subscribeSocial).toHaveBeenCalledExactlyOnceWith(identity.uid, expect.any(Function), expect.any(Function));
  const [, receive] = subscribeSocial.mock.calls[0]!;
  await act(async () => { receive({ friends, incoming: [], outgoing: [] }); });
}

describe("document sharing", () => {
  beforeEach(() => {
    session.busy = false;
    session.setPage.mockClear();
    shareBrowserDocument.mockReset();
    subscribeSocial.mockReset().mockResolvedValue(vi.fn());
  });
  afterEach(cleanup);

  it("reports when changing friend access still leaves access through the safety plan", async () => {
    shareBrowserDocument.mockResolvedValue([identity.uid, ada.friendUid, bea.friendUid, "other-uid"]);
    const { onShared } = openDialog({ ...file, allowedUsers: [identity.uid, ada.friendUid, "other-uid"] });
    expect(screen.getByRole("status").textContent).toMatch(/Loading your friends/);
    await showFriends([ada, bea]);
    expect(screen.getByText(file.name)).toBeTruthy();
    expect(screen.getByText(/1 other person can open it too/)).toBeTruthy();
    const dialog = screen.getByRole("dialog", { name: "Share this file" });
    expect(dialog.textContent).not.toMatch(/Internal review detail|private-file-fingerprint|other-uid|uid-Ada/);
    expect(checkbox("Ada").checked).toBe(true);
    expect(checkbox("Bea").checked).toBe(false);
    expect(button("Share").disabled).toBe(true);

    fireEvent.click(checkbox("Ada"));
    expect(button("Stop sharing").disabled).toBe(false);
    fireEvent.click(checkbox("Bea"));
    await act(async () => { fireEvent.click(button("Share")); });

    expect(shareBrowserDocument).toHaveBeenCalledExactlyOnceWith(
      file.id, identity, [{ uid: bea.friendUid, username: "Bea" }], [ada.friendUid],
    );
    expect(onShared).toHaveBeenCalledExactlyOnceWith("File shared. Ada can still open this file through your safety plan.");
  });

  it("caps friend selections at ten and locks sharing changes while busy", async () => {
    const friends = Array.from({ length: 11 }, (_, index) => friend(`Friend ${index + 1}`));
    const view = openDialog();
    await showFriends(friends);
    for (const { friendUsername } of friends.slice(0, 10)) fireEvent.click(checkbox(friendUsername));
    expect(checkbox("Friend 11").disabled).toBe(true);
    expect(checkbox("Friend 10").checked).toBe(true);
    fireEvent.click(checkbox("Friend 10"));
    expect(checkbox("Friend 11").disabled).toBe(false);
    fireEvent.click(checkbox("Friend 11"));
    expect(checkbox("Friend 11").checked).toBe(true);
    expect(checkbox("Friend 10").disabled).toBe(true);

    session.busy = true;
    view.rerender(view.dialog());
    expect(screen.getAllByRole<HTMLInputElement>("checkbox").every((choice) => choice.disabled)).toBe(true);
    const saving = button(/^Saving/);
    expect(saving.disabled).toBe(true);
    fireEvent.click(saving);
    expect(shareBrowserDocument).not.toHaveBeenCalled();
  });

  it("keeps the selected friend after a save error so the person can retry", async () => {
    shareBrowserDocument.mockRejectedValueOnce(new Error("Sharing is temporarily unavailable."));
    shareBrowserDocument.mockResolvedValueOnce([identity.uid, bea.friendUid]);
    const { onShared } = openDialog();
    await showFriends([bea]);
    fireEvent.click(checkbox("Bea"));
    await act(async () => { fireEvent.click(button("Share")); });
    expect(screen.getByRole("alert").textContent).toBe("Sharing is temporarily unavailable.");
    expect(checkbox("Bea").checked).toBe(true);
    expect(onShared).not.toHaveBeenCalled();

    await act(async () => { fireEvent.click(button("Share")); });
    expect(shareBrowserDocument).toHaveBeenCalledTimes(2);
    expect(onShared).toHaveBeenCalledExactlyOnceWith("File shared.");
    expect(screen.queryByRole("alert")).toBeNull();
  });

  it("sends someone with no friends to Messages to add one", async () => {
    const { onClose } = openDialog();
    await showFriends([]);
    expect(screen.getByText(/You need a friend before you can share/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "Share" })).toBeNull();

    fireEvent.click(button("Add a friend"));
    expect(onClose).toHaveBeenCalledTimes(1);
    expect(session.setPage).toHaveBeenCalledExactlyOnceWith("Messages");
    expect(shareBrowserDocument).not.toHaveBeenCalled();
  });
});
