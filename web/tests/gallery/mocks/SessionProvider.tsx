// Gallery only: a session already in the state named by the address, for example ?as=user&page=Notes.
import { useState, type ReactNode } from "react";
import { SessionContext, useSession, type SessionPhase, type SessionValue } from "../../../src/session/SessionContext";
import type { Page } from "../../../src/domain/DomainModels";
import { as, history as sample, params, profile } from "./data";
export { useSession };

const phases: Record<string, SessionPhase> = {
  public: "public", signin: "public", create: "public", download: "public", "org-signin": "public",
  setup: "setup", link: "link", pin: "pin", user: "safe", contact: "safe", staff: "portal", admin: "portal",
};
const paths: Record<string, string> = { signin: "/account/sign-in", create: "/account/create", "org-signin": "/account/sign-in", download: "/get" };

export function SessionProvider({ children }: { children: ReactNode; mode?: string }) {
  const [path, setPath] = useState(paths[as] ?? "/");
  const [phase, setPhase] = useState<SessionPhase>(phases[as] ?? "public");
  const [page, setPage] = useState<Page>((params.get("page") as Page) || "Home");
  const [history, setHistory] = useState(sample);
  const [message, setMessage] = useState("");
  const [requestedConversation, setRequestedConversation] = useState<{ id: string; uid: string } | null>(null);
  const signedIn = phase === "safe" || phase === "portal";
  const nothing = async () => {};
  const value: SessionValue = {
    path, go: (next) => { setPhase("public"); setPath(next); }, phase,
    personalLink: `${location.origin}/entry#gallery-sample-link-not-a-real-token-000000`,
    hasEntryToken: true, profile: signedIn ? profile : null, history,
    enrollment: { uid: profile.username, username: profile.username, webCover: "GAME", role: profile.role, triggerHash: "gallery", pinKey: { salt: "", box: { iv: "", data: "" } }, pinLength: 4, failures: 0 },
    page, setPage, requestedConversation, setRequestedConversation, busy: false, message, clearMessage: () => setMessage(""),
    perform: async (work) => {
      try { await work(); } catch (error) { setMessage(error instanceof Error ? error.message : "Something went wrong."); }
    },
    authenticate: nothing, completeSetup: nothing, beginEntry: async () => setPhase("pin"), quickExit: () => { setPhase("public"); setPath("/"); },
    unlock: async () => setMessage("That PIN did not match."), recoverEncryptedAccess: nothing, enablePasswordRecovery: nothing,
    refreshPasswordRecoveryStatus: nothing, hasEncryptedAccess: true, passwordRecoveryEnrolled: true, passwordRecoveryKeysetExists: true,
    saveProfile: nothing,
    saveEntry: async (entry) => setHistory((old) => ({ ...old, private_entries: [entry, ...old.private_entries.filter((row) => row.id !== entry.id)] })),
    record: nothing, refresh: nothing, signOut: nothing,
    idleSeconds: params.has("idle") ? 30 : null, idleTimeoutSeconds: 60, setIdleTimeoutSeconds: nothing,
    noteInteraction: () => {}, cloudMode: true,
    onboardingProfile: params.has("step2") ? profile : null,
  };
  return <SessionContext.Provider value={value}>{children}</SessionContext.Provider>;
}
