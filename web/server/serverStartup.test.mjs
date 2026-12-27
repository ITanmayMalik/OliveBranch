// Web server startup: address overrides and failure reporting, with no real listener or notice.
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const server = vi.hoisted(() => ({
  app: { use: vi.fn(), listen: vi.fn() },
  productionHttp: { once: vi.fn(), off: vi.fn() },
  http: { listen: vi.fn(), close: vi.fn() },
  startVite: vi.fn(),
  readFile: vi.fn(),
  live: vi.fn(),
  failure: vi.fn(),
}));

vi.mock("./serverEnvironment.mjs", () => ({}));
vi.mock("node:http", () => ({ createServer: () => server.http }));
vi.mock("vite", () => ({ createServer: server.startVite }));
vi.mock("express", () => ({ default: { static: vi.fn() } }));
vi.mock("node:fs/promises", () => ({ readFile: server.readFile }));
vi.mock("./httpApp.mjs", () => ({ createServerApp: () => server.app }));
vi.mock("./pageSecurity.mjs", () => ({ renderPageHtml: vi.fn() }));
vi.mock("../scripts/deploy-notify.mjs", () => ({
  notifyServerLive: server.live,
  notifyServerFailure: server.failure,
}));

describe("website server startup", () => {
  let signals;

  beforeEach(() => {
    vi.resetModules();
    vi.resetAllMocks();
    for (const name of ["PORT", "HOST", "DEFAULT_APP_PORT", "NGINX_PORT"]) vi.stubEnv(name, undefined);
    vi.spyOn(console, "log").mockImplementation(() => {});
    vi.spyOn(console, "error").mockImplementation(() => {});
    signals = new Map(["SIGINT", "SIGTERM"].map((name) => [name, process.listeners(name)]));
    server.startVite.mockResolvedValue({ middlewares: vi.fn(), close: vi.fn() });
    server.readFile.mockResolvedValue("<html></html>");
    server.app.listen.mockReturnValue(server.productionHttp);
  });

  afterEach(() => {
    for (const [name, before] of signals) {
      for (const listener of process.listeners(name)) {
        if (!before.includes(listener)) process.removeListener(name, listener);
      }
    }
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  it("announces the chosen address only after it is listening", async () => {
    vi.stubEnv("PORT", "8123");
    vi.stubEnv("HOST", "127.0.0.1");
    await import("./productionServer.mjs");
    expect(server.app.listen).toHaveBeenCalledExactlyOnceWith(8123, "127.0.0.1", expect.any(Function));
    expect(server.live).not.toHaveBeenCalled();
    server.app.listen.mock.calls[0][2]();
    expect(server.live).toHaveBeenCalledExactlyOnceWith({ host: "127.0.0.1", port: 8123 });
  });

  it("reports and stops when the site has not been built", async () => {
    const missing = Object.assign(new Error("no index.html"), { code: "ENOENT" });
    server.readFile.mockRejectedValue(missing);
    await expect(import("./productionServer.mjs")).rejects.toThrow("no index.html");
    expect(server.failure).toHaveBeenCalledExactlyOnceWith(missing, "startup");
    expect(server.app.listen).not.toHaveBeenCalled();
  });

  it("reports and exits when the port is taken", async () => {
    const exit = vi.spyOn(process, "exit").mockImplementation(() => {});
    await import("./productionServer.mjs");
    const busy = Object.assign(new Error("in use"), { code: "EADDRINUSE" });
    await server.productionHttp.once.mock.calls[0][1](busy);
    expect(server.failure).toHaveBeenCalledExactlyOnceWith(busy, "startup");
    expect(exit).toHaveBeenCalledExactlyOnceWith(1);
  });

  it.each([
    { name: "PORT and HOST win", env: { PORT: "4321", HOST: "10.0.0.5", NGINX_PORT: "80", DEFAULT_APP_PORT: "3000" }, host: "10.0.0.5", port: 4321 },
    { name: "the hosted default port listens everywhere", env: { DEFAULT_APP_PORT: "3100" }, host: "0.0.0.0", port: 3100 },
  ])("chooses the development address: $name", async ({ env, host, port }) => {
    for (const [name, value] of Object.entries(env)) vi.stubEnv(name, value);
    await import("./developmentServer.mjs");
    expect(server.http.listen).toHaveBeenCalledExactlyOnceWith(port, host, expect.any(Function));
  });
});
