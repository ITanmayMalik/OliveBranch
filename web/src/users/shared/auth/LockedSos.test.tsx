// @vitest-environment happy-dom
// Web developers: the PIN screen's leaf raises an SOS only after three quick taps.
import { describe, expect, it, vi } from "vitest";
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";

const raise = vi.hoisted(() => vi.fn(async (_uid: string, _onSent: () => void) => undefined));
const user = vi.hoisted(() => ({ uid: "owner" }));
vi.mock("../../../services/PendingEmergency", () => ({ raiseLockedEmergency: raise }));
vi.mock("../../../services/AccountService", () => ({
  firebase: async () => ({ auth: { currentUser: user, authStateReady: async () => undefined } }),
}));

import LockedSos from "./LockedSos";

describe("LockedSos", () => {
  it("raises only on the third quick tap, and only for the signed-in account", async () => {
    const view = render(<LockedSos uid="owner" />);
    const leaf = screen.getByRole("button", { name: "Leaf" });
    fireEvent.click(leaf);
    fireEvent.click(leaf);
    expect(raise).not.toHaveBeenCalled();
    fireEvent.click(leaf);
    await waitFor(() => expect(raise).toHaveBeenCalledWith("owner", expect.any(Function)));
    await waitFor(() => expect(leaf.dataset.filled).toBe("true"));
    // Saved is not sent: the leaf shakes only once the server has the alert.
    expect(leaf.dataset.sent).toBe("false");
    act(() => raise.mock.calls[0][1]());
    await waitFor(() => expect(leaf.dataset.sent).toBe("true"));
    view.unmount();

    raise.mockClear();
    render(<LockedSos uid="someone-else" />);
    const other = screen.getByRole("button", { name: "Leaf" });
    for (let press = 0; press < 3; press++) fireEvent.click(other);
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(raise).not.toHaveBeenCalled();
  });
});
