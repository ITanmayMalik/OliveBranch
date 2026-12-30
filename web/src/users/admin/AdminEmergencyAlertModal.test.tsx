// @vitest-environment happy-dom
import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AdminEmergencyAlertModal } from "./AdminEmergencyAlertModal";
import type { EmergencyReport, AdminLiveLocation } from "../../services/EmergencyResponseService";

vi.mock("../../services/AccountService", () => ({ accounts: { identity: { uid: "admin-1" } } }));
vi.mock("../../services/EmergencyResponseService", () => ({ respondToEmergency: vi.fn() }));

const alert: EmergencyReport = {
  id: "report-1", ownerUid: "user-1", ownerName: "Maya Lee", createdAt: 0,
  mediaId: "document-1", status: "active", resolvedAt: 0, resolvedBy: "",
};
const livePoint: AdminLiveLocation = {
  uid: "user-1", name: "Maya Lee", latitude: 51.50123, longitude: -0.14123,
  accuracy: 14, updatedAt: Date.now(), active: true,
};

describe("admin emergency alert", () => {
  afterEach(() => cleanup());

  it("shows live location and opens its map without exposing the report document", () => {
    render(<AdminEmergencyAlertModal alert={alert} livePoint={livePoint} activeCount={2}
      onDismiss={vi.fn()} onTrack={vi.fn()} onOpenResponse={vi.fn()} />);
    expect(screen.getByRole("heading", { name: "Maya Lee" })).toBeTruthy();
    expect(screen.getByText("1 of 2 active")).toBeTruthy();
    expect(screen.getByText("Live sharing active")).toBeTruthy();
    expect(screen.getByText(/51\.50123, -0\.14123 \(±14 m\)/)).toBeTruthy();
    const map = screen.getByRole("link", { name: /Open in OpenStreetMap/ });
    expect(map.getAttribute("href")).toContain("51.50123");
    expect(map.getAttribute("target")).toBe("_blank");
    expect(map.getAttribute("rel")).toContain("noopener");
    expect(document.body.textContent).not.toContain("document-1");
    expect(document.body.textContent).not.toContain("user-1");
  });

  it("stops calling a position live on a timer, without new data", () => {
    vi.useFakeTimers();
    render(<AdminEmergencyAlertModal alert={alert} livePoint={{ ...livePoint, updatedAt: Date.now() }} activeCount={1}
      onDismiss={vi.fn()} onTrack={vi.fn()} onOpenResponse={vi.fn()} />);
    expect(screen.getByText("Live sharing active")).toBeTruthy();
    act(() => { vi.advanceTimersByTime(130_000); });
    expect(screen.getByText("Last known location")).toBeTruthy();
    expect(screen.getByText(/2 minutes ago/)).toBeTruthy();
    vi.useRealTimers();
  });

  it("explains missing location and calls only the action the administrator selects", () => {
    const onDismiss = vi.fn(), onTrack = vi.fn(), onOpenResponse = vi.fn();
    render(<AdminEmergencyAlertModal alert={alert} livePoint={null} activeCount={1}
      onDismiss={onDismiss} onTrack={onTrack} onOpenResponse={onOpenResponse} />);
    expect(screen.getByText("No live location shared yet for this account.")).toBeTruthy();
    expect(screen.getByText("This workspace does not dispatch emergency services.")).toBeTruthy();
    fireEvent.click(screen.getByRole("button", { name: /Track live location/ }));
    expect(onTrack).toHaveBeenCalledTimes(1);
    expect(onOpenResponse).not.toHaveBeenCalled();
    expect(onDismiss).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole("button", { name: "Dismiss" }));
    expect(onDismiss).toHaveBeenCalledTimes(1);
  });
});
