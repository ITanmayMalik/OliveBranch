// @vitest-environment happy-dom
import { cleanup, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";

const stores = vi.hoisted(() => new Map<string, unknown>());
vi.mock("idb", () => ({
  openDB: async () => ({
    get: async (store: string, key: string) => stores.get(`${store}/${key}`),
    put: async (store: string, value: unknown, key: string) => { stores.set(`${store}/${key}`, value); },
    delete: async (store: string, key: string) => { stores.delete(`${store}/${key}`); },
  }),
}));

import { CityField } from "./CityField";
import { initials, ProfilePhotoPicker } from "./ProfilePhoto";
import { readPhoto, removePhoto, savePhoto } from "./profilePhotoStore";

afterEach(() => {
  cleanup();
  stores.clear();
  vi.unstubAllGlobals();
});

describe("profile picture", () => {
  it("shows initials until a picture is saved, and stores it encrypted", async () => {
    expect(initials("Alex Rivera")).toBe("AR");
    expect(initials("user_one")).toBe("UO");
    expect(initials("  ")).toBe("?");

    const bytes = new TextEncoder().encode("face");
    await savePhoto("uid-1", bytes.buffer);
    const saved = stores.get("photos/uid-1") as { data: ArrayBuffer };
    expect(new TextDecoder().decode(saved.data)).not.toContain("face");
    expect(await readPhoto("uid-1")).toBe(`data:image/jpeg;base64,${btoa("face")}`);
    expect(await readPhoto("uid-2")).toBeNull();

    render(<ProfilePhotoPicker uid="uid-1" name="Alex Rivera" />);
    await waitFor(() => expect(screen.getByAltText("Your picture")).toBeTruthy());
    fireEvent.click(screen.getByRole("button", { name: "Remove picture" }));
    await waitFor(() => expect(screen.getByText("AR")).toBeTruthy());
    await removePhoto("uid-1");
    expect(await readPhoto("uid-1")).toBeNull();
  });
});

describe("city field", () => {
  it("offers suggestions while typing and fills the chosen one", async () => {
    const fetchMock = vi.fn(async () => new Response(JSON.stringify({ locations: [{ label: "Edmonton, AB" }] })));
    vi.stubGlobal("fetch", fetchMock);
    const onChange = vi.fn();
    const view = render(<CityField value="" onChange={onChange} />);
    expect(fetchMock).not.toHaveBeenCalled();

    fireEvent.change(screen.getByLabelText("City"), { target: { value: "Edm" } });
    view.rerender(<CityField value="Edm" onChange={onChange} />);
    fireEvent.click(await screen.findByRole("button", { name: /Edmonton, AB/ }));
    expect(onChange).toHaveBeenLastCalledWith("Edmonton, AB");
    expect(screen.queryByRole("list", { name: "Address suggestions" })).toBeNull();
  });
});
