// Signed-in users: loads the account and keeps web session state in sync.
import { useCallback, useEffect, useRef, useState, type ReactNode } from "react";
import { flushSync } from "react-dom";
import {
  accounts, cloudMode, firebase, observeAccountChanges, protectBrowserStorage,
} from "../services/AccountService";
import { database } from "../services/LocalDataStore";
import {
  ensureBrowserEntry, savedEntryLink, verifyEntryLink, validEntryToken,
} from "../services/PrivateEntryLinks";
import {
  canonicalPath, siteDestination, siteMode, webCover, type SiteMode,
} from "../sites/SiteRouting";
import {
  emptyHistory, friendlyError, newEvent,
  type BrowserEntry, type Enrollment, type History, type Profile, type Role,
  type Page, type Entry, type Event, type Category,
} from "../domain/DomainModels";
import { SessionContext, useSession, type SessionValue } from "./SessionContext";
import { RefreshEnrollmentContext, useSessionSecurity } from "./useSessionSecurity";
import { clearKeptWork } from "./useKeptWhileLocked";
import { accountKeysetSession } from "../services/AccountService";
import { clearDocumentPreviewCache } from "../services/DocumentPreviewCache";
import { discardEmergency, resumeSavedEmergencies } from "../services/PendingEmergency";
import {
  enrollBrowserAccountRecovery,
  getBrowserPasswordRecoveryStatus,
  recoverBrowserAccountKeyset,
} from "../services/BrowserAccountKeysetRecovery";
export { useSession };

async function readBrowserEntry(): Promise<BrowserEntry | null> {
  const db = await database;
  const stored: (Enrollment & { cover?: unknown }) | undefined = await db.get("device", "current");
  if (stored) {
    const entry: Enrollment & { cover?: unknown } = { ...stored, webCover: webCover.id };
    delete entry.cover;
    return entry;
  }
  const uid = cloudMode && await db.get("device", "blocked-entry");
  return typeof uid === "string" && uid ? { uid } : null;
}

// Converts Firestore permission errors into a clear user-facing explanation.
function accountSyncError(error: unknown) {
  const code = (error as { code?: string })?.code;
  if (code === "permission-denied" || code === "firestore/permission-denied")
    return "You are signed in, but Firebase is blocking live account sync. Deploy the current Firestore rules to enable it.";
  return error instanceof Error ? error.message : "Account sync is unavailable.";
}

const requestedSavedEntry = location.pathname === "/entry" && location.hash === "#open";
const initialEntryToken =
  (location.pathname === "/" || location.pathname === "/entry") &&
  validEntryToken(location.hash.slice(1))
    ? location.hash.slice(1)
    : null;
if (location.hash || location.pathname === "/entry")
  window.history.replaceState({}, "", "/");

// Keeps sign-in, private-entry, and account data together for every web screen.
export function SessionProvider({
  children,
  mode = "user",
}: {
  children: ReactNode;
  mode?: SiteMode;
}) {
  const [path, setPath] = useState(() =>
    mode === "admin"
      ? "/account/sign-in"
      : mode === "download"
        ? "/get"
        : initialEntryToken || requestedSavedEntry
          ? "/account/sign-in"
          : canonicalPath(location.pathname),
  );
  const [phase, setPhase] = useState<SessionValue["phase"]>("public");
  const [entryAttempt, setEntryAttempt] = useState(0);
  const pendingEntry = useRef(initialEntryToken);
  const entryOwner = useRef<string | null>(null);
  const [profile, setProfile] = useState<Profile | null>(null);
  const [history, setHistory] = useState<History>(emptyHistory);
  const [enrollment, setEnrollment] = useState<BrowserEntry | null>(null);
  const [page, setPage] = useState<Page>("Home");
  const [requestedConversation, setRequestedConversation] = useState<{ id: string; uid: string } | null>(null);
  const [onboardingProfile, setOnboardingProfile] = useState<Profile | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  const [idleSeconds, setIdleSeconds] = useState<number | null>(null);
  const [passwordRecoveryEnrolled, setPasswordRecoveryEnrolled] = useState<boolean | null>(null);
  const [passwordRecoveryKeysetExists, setPasswordRecoveryKeysetExists] = useState(false);
  const epoch = useRef(0);
  const working = useRef(false);
  const restoreAttempt = useRef(0);

  // Reloads account files when another phone or browser changes this account.
  useEffect(() => {
    const identity = accounts.identity;
    if (!cloudMode || !identity || (phase !== "safe" && phase !== "portal")) return;
    let active = true;
    let timer = 0;
    let stop: (() => void) | undefined;
    void observeAccountChanges(
      identity.uid,
      () => {
        window.clearTimeout(timer);
        timer = window.setTimeout(() => {
          void accounts
            .load()
            .then((loaded) => {
              if (!active || accounts.identity?.uid !== identity.uid) return;
              setProfile(loaded.profile);
              setHistory(loaded.history);
            })
            .catch((error) => {
              if (active) setMessage(accountSyncError(error));
            });
        }, 150);
      },
      (error) => {
        if (active) setMessage(accountSyncError(error));
      },
    )
      .then((cleanup) => {
        if (active) stop = cleanup;
        else cleanup();
      })
      .catch((error) => {
        if (active) setMessage(accountSyncError(error));
      });
    return () => {
      active = false;
      window.clearTimeout(timer);
      stop?.();
    };
  }, [phase, accounts.identity?.uid]);

  const refreshPasswordRecoveryStatus = useCallback(async () => {
    const uid = accounts.identity?.uid;
    if (!cloudMode || !uid) {
      setPasswordRecoveryEnrolled(false);
      setPasswordRecoveryKeysetExists(false);
      return;
    }
    const token = epoch.current;
    try {
      const status = await getBrowserPasswordRecoveryStatus(uid);
      if (token === epoch.current && accounts.identity?.uid === uid) {
        setPasswordRecoveryKeysetExists(status.hasKeyset);
        setPasswordRecoveryEnrolled(status.enrolled);
      }
    } catch {
      // Keep status null/unchanged when offline or blocked; Settings lets users retry.
    }
  }, [accounts.identity?.uid]);

  useEffect(() => {
    if (phase === "public" || phase === "lock") clearDocumentPreviewCache();
    if (phase === "public") clearKeptWork();
  }, [phase]);

  useEffect(() => {
    if (!cloudMode || !accounts.identity?.uid || (phase !== "safe" && phase !== "portal")) {
      setPasswordRecoveryEnrolled(null);
      setPasswordRecoveryKeysetExists(false);
      return;
    }
    void refreshPasswordRecoveryStatus();
  }, [phase, accounts.identity?.uid, refreshPasswordRecoveryStatus]);

  const go = useCallback(
    (to: string) => {
      restoreAttempt.current++;
      pendingEntry.current = null;
      entryOwner.current = null;
      const canonical = canonicalPath(to);
      const destination = new URL(siteDestination(canonical, location.origin));
      const destinationMode = siteMode(canonical);
      const internal =
        mode === "admin"
          ? canonical !== "/" && destinationMode !== "download"
          : mode === "download"
            ? destinationMode === "download"
            : destinationMode === "user";
      // Moving between /get, /admin, and the public app reloads the matching app shell.
      if (!internal) {
        accounts.lock();
        window.location.assign(destination.href);
        return;
      }
      const shellPath = mode === "admin" ? "/admin" : mode === "download" ? "/get" : "/";
      window.history.replaceState({}, "", shellPath);
      setPath(canonical);
      window.scrollTo({ top: 0 });
    },
    [mode],
  );

  useEffect(() => {
    const shellPath = mode === "admin" ? "/admin" : mode === "download" ? "/get" : "/";
    const invite = mode === "download" ? new URLSearchParams(location.search).get("invite") : null;
    const publicPath = invite && /^[A-Za-z0-9_-]{8,32}$/.test(invite)
      ? `${shellPath}/?invite=${encodeURIComponent(invite)}` : shellPath;
    if (location.pathname + location.search + location.hash !== publicPath)
      window.history.replaceState({}, "", publicPath);
  }, [mode]);

  // Restores this browser's saved enrollment and continues a pending private entry.
  useEffect(() => {
    const token = epoch.current;
    const attempt = ++restoreAttempt.current;
    const active = () => token === epoch.current && attempt === restoreAttempt.current;
    // An unsent emergency alert continues without unlocking. Nothing about it is shown on the cover.
    if (cloudMode) void resumeSavedEmergencies();
    void readBrowserEntry()
      .then(async (savedEnrollment) => {
        if (!active()) return;
        setEnrollment(savedEnrollment);
        // The PIN still opens the browser if this fails, and it is tried again at the next start.
        void protectBrowserStorage().catch(() => {});
        if (!active()) return;
        // The public cover opens /entry without reading account data in its ad document.
        if (requestedSavedEntry && savedEnrollment && !pendingEntry.current) {
          const saved = await savedEntryLink(savedEnrollment.uid);
          if (!active()) return;
          const linkToken = saved ? new URL(saved).hash.slice(1) : "";
          if (validEntryToken(linkToken)) pendingEntry.current = linkToken;
        }
        // A saved account and a pending link are both needed before showing PIN entry.
        const entryToken = pendingEntry.current;
        if (savedEnrollment && entryToken) {
          let authenticated = true;
          if (cloudMode) {
            const { auth } = await firebase();
            await auth.authStateReady();
            authenticated = auth.currentUser?.uid === savedEnrollment.uid;
          }
          if (authenticated && active() && pendingEntry.current === entryToken) {
            entryOwner.current = savedEnrollment.uid;
            setPhase("pin");
          }
        }
      })
      .catch(() => {
        if (active()) setMessage("Browser storage is unavailable. Enable site storage and try again.");
      });
    return () => {
      restoreAttempt.current++;
    };
  }, [entryAttempt]);

  const quickExit = useCallback(() => {
    const returnPath =
      profile?.role === "SAFE_CONTACT"
        ? "/account/sign-in"
        : mode === "admin"
          ? "/account/sign-in"
          : mode === "download"
            ? "/get"
            : "/";
    epoch.current++;
    entryOwner.current = null;
    pendingEntry.current = null;
    accounts.lock();
    setProfile(null);
    setOnboardingProfile(null);
    setHistory(emptyHistory());
    setPage("Home");
    setRequestedConversation(null);
    setMessage("");
    setIdleSeconds(null);
    setPasswordRecoveryEnrolled(null);
    setPasswordRecoveryKeysetExists(false);
    setBusy(false);
    setPhase("public");
    window.history.replaceState(
      {},
      "",
      mode === "admin" ? "/admin" : mode === "download" ? "/get" : "/",
    );
    setPath(returnPath);
    window.scrollTo({ top: 0 });
  }, [mode, profile?.role]);

  // Hides the workspace behind the app lock at once. Work already being sent still finishes.
  const changingAppLock = useRef(false);
  const lockApp = useCallback(() => {
    changingAppLock.current = false;
    accounts.suspend();
    flushSync(() => {
      setMessage("");
      setPhase("lock");
    });
  }, []);
  function openWorkspace(role: Role) {
    setPhase(role === "SAFE_CONTACT" ? "safe" : "portal");
  }
  /** Opens the app lock. After the current PIN, a new one can be chosen. */
  function changeAppLock() {
    lockApp();
    changingAppLock.current = true;
  }
  async function unlockApp(pin: string) {
    const token = epoch.current;
    await accounts.resume(pin);
    if (token !== epoch.current || !profile) return;
    if (changingAppLock.current) setPhase("lock-setup");
    else openWorkspace(profile.role);
  }
  async function saveAppLock(pin: string) {
    const token = epoch.current;
    await accounts.saveAppLock(pin);
    if (token !== epoch.current || !profile) return;
    changingAppLock.current = false;
    openWorkspace(profile.role);
  }

  const { noteInteraction, idleTimeoutSeconds, setIdleTimeoutSeconds } = useSessionSecurity({
    enrollment, entryOwner, epoch, mode, pendingEntry, phase,
    role: profile?.role ?? null, quickExit, lockApp, setBusy,
    setEnrollmentAttempt: setEntryAttempt, setHistory, setIdleSeconds,
    setMessage, setOnboardingProfile, setPath, setPhase, setProfile,
  });

  // Keeps the browser-tab title matched to the current cover or workspace.
  useEffect(() => {
    document.title =
      mode === "admin"
        ? "Olive Branch Workspace"
        : mode === "download"
          ? "Olive Branch"
          : webCover.name;
  }, [mode]);

  // Runs one account task at a time and keeps loading and error messages consistent.
  async function perform(work: () => Promise<void>) {
    if (working.current) return;
    working.current = true;
    setBusy(true);
    setMessage("");
    const token = epoch.current;
    try {
      await work();
    } catch (error) {
      if (token === epoch.current) setMessage(friendlyError(error));
    } finally {
      working.current = false;
      if (token === epoch.current) setBusy(false);
    }
  }

  // Signs in or creates an account, then opens the screen allowed for its role.
  async function authenticate(username: string, password: string, role: Role, create: boolean) {
    if ((role === "STAFF" || role === "ADMIN") !== (mode === "admin"))
      throw new Error(
        mode === "admin"
          ? "Use a Staff or Administrator account for this organization."
          : "Organization accounts sign in at yourolivebranch.ca/admin.",
      );
    const token = epoch.current;
    restoreAttempt.current++;
    const loaded = await accounts.authenticate(username, password, role, create);
    if (token !== epoch.current) {
      accounts.lock();
      return;
    }
    const p = loaded.profile;
    if (pendingEntry.current) {
      const uid = accounts.identity!.uid;
      const valid = await verifyEntryLink(uid, pendingEntry.current);
      if (token !== epoch.current) return;
      if (!valid) {
        pendingEntry.current = null;
        entryOwner.current = null;
        setPhase("public");
        await accounts.signOut();
        throw new Error(
          "This link is invalid, has been replaced, or belongs to another account.",
        );
      }
      entryOwner.current = uid;
    }
    if (!p || !p.fullName || !p.dob) {
      setOnboardingProfile(p);
      setPhase("setup");
      return;
    }
    if (role !== "USER") {
      // The password was just checked, so a browser without an app lock may choose one now.
      const appLock = await accounts.appLock();
      if (token !== epoch.current) return;
      setProfile(p);
      setHistory(loaded.history);
      setPage("Home");
      if (appLock) openWorkspace(role);
      else setPhase("lock-setup");
      return;
    }
    const current: Enrollment | undefined = await (await database).get("device", "current");
    if (token !== epoch.current) return;
    // "Forgot your PIN?" ends here too: the password was just checked, so a new PIN can be chosen.
    if (path !== "/account/link" && current && current.uid === accounts.identity?.uid) {
      setEnrollment({ ...current, webCover: webCover.id });
      accounts.lock();
      const saved = await ensureBrowserEntry(current.uid);
      if (token !== epoch.current) return;
      pendingEntry.current = new URL(saved).hash.slice(1);
      entryOwner.current = current.uid;
      setPhase("pin");
    } else {
      setOnboardingProfile(p);
      setPhase("setup");
    }
  }

  // Opens PIN entry only when this browser has a valid saved private link.
  async function beginEntry() {
    restoreAttempt.current++;
    const epochAtEntry = epoch.current;
    setMessage("");
    const current = await readBrowserEntry();
    if (epochAtEntry !== epoch.current) return;
    if (!current || current.uid !== enrollment?.uid) {
      setPath("/account/sign-in");
      window.history.replaceState({}, "", "/");
      return;
    }
    const saved = await savedEntryLink(current.uid);
    if (epochAtEntry !== epoch.current) return;
    const token = saved ? new URL(saved).hash.slice(1) : "";
    if (!validEntryToken(token)) {
      setPath("/account/sign-in");
      window.history.replaceState({}, "", "/");
      return;
    }
    pendingEntry.current = token;
    entryOwner.current = current.uid;
    setEnrollment({ ...current, webCover: webCover.id });
    setPhase("pin");
    window.history.replaceState({}, "", "/");
  }

  // Saves the new profile and PIN, then opens the Safe Space. The entry link is kept in this browser without showing it.
  async function completeSetup(p: Profile, pin: string) {
    const token = epoch.current;
    await accounts.saveProfile(p);
    if (token !== epoch.current) return;
    if (p.role !== "USER") {
      setProfile(p);
      setHistory(emptyHistory());
      setPage("Home");
      setPhase("lock-setup");
      return;
    }
    const device = await accounts.enroll(p, pin);
    if (token !== epoch.current) return;
    await ensureBrowserEntry(device.uid);
    const loaded = await accounts.load();
    if (token !== epoch.current) return;
    setEnrollment(device);
    setOnboardingProfile(null);
    setProfile(loaded.profile);
    setHistory(loaded.history);
    setPhase("safe");
    setPage("Home");
    noteInteraction();
  }

  // Verifies the link and PIN before loading private account data.
  async function unlock(pin: string) {
    const token = epoch.current;
    if (
      !enrollment ||
      entryOwner.current !== enrollment.uid ||
      !pendingEntry.current ||
      !(await verifyEntryLink(enrollment.uid, pendingEntry.current, !cloudMode))
    )
      throw new Error("Open your current personal link before unlocking.");
    if (token !== epoch.current) return;
    if (!enrollment.pinKey) throw new Error("This PIN no longer works. Sign in with your password to choose a new one.");
    const loaded = await accounts.unlock(pin);
    if (token !== epoch.current) {
      accounts.lock();
      return;
    }
    const event: Event = {
      id: crypto.randomUUID(),
      timestamp: Date.now(),
      source: "Web cover",
      pinAttempts: 1,
      lastResult: "Accepted",
    };
    await accounts.saveRecord("triggers", event);
    if (token !== epoch.current) return;
    // Another tab is in front, so private pages must not open behind it.
    if (document.hidden) {
      quickExit();
      return;
    }
    setProfile(loaded.profile);
    setHistory({ ...loaded.history, triggers: [event, ...loaded.history.triggers] });
    setPhase("safe");
    setPage("Home");
    noteInteraction();
  }

  // Unlocked account keys can open encrypted notes and convert older readable ones.
  async function reloadEncryptedEntries() {
    const token = epoch.current;
    try {
      const loaded = await accounts.load();
      if (token === epoch.current) setHistory(loaded.history);
    } catch {
      // The next account refresh tries again.
    }
  }

  // A recovered private key remains non-extractable and is kept only in this browser tab.
  async function recoverEncryptedAccess(password: string, verifyCurrentPassword = false) {
    const uid = accounts.identity?.uid;
    if (!cloudMode || !uid) throw new Error("Sign in before recovering encrypted access.");
    await recoverBrowserAccountKeyset(uid, password, verifyCurrentPassword);
    setPasswordRecoveryKeysetExists(true);
    setPasswordRecoveryEnrolled(true);
    setMessage("Encrypted documents and messages are unlocked for this browser tab.");
    await reloadEncryptedEntries();
  }

  // Enrolls ARK and OPAQUE password recovery (Firebase Authentication still receives the sign-in password) for all roles on Web.
  async function enablePasswordRecovery(password: string) {
    const uid = accounts.identity?.uid;
    if (!cloudMode || !uid) throw new Error("Sign in before enabling password recovery.");
    await enrollBrowserAccountRecovery(uid, password);
    setPasswordRecoveryKeysetExists(true);
    setPasswordRecoveryEnrolled(true);
    setMessage("Password recovery enabled.");
    await reloadEncryptedEntries();
  }

  // Saves a note or history entry, then refreshes the screen with the new record.
  async function record(category: Category, value: Event | Entry) {
    const token = epoch.current;
    await accounts.saveRecord(category, value);
    if (token !== epoch.current) return;
    setHistory((old) => ({
      ...old,
      [category]: [value, ...old[category].filter((e) => e.id !== value.id)],
    }));
  }

  // Saves account settings and tells the other signed-in devices to refresh.
  async function saveProfile(p: Profile, action = "Saved profile settings") {
    const token = epoch.current;
    const saved = await accounts.saveProfile(p);
    if (token !== epoch.current) return;
    setProfile(saved);
    await record("settings", newEvent(action));
    setMessage("Changes saved.");
  }

  // Saves a private note, then reloads the list so it appears immediately.
  async function saveEntry(entry: Entry) {
    await record("private_entries", entry);
    setMessage("Entry saved.");
  }

  // Reloads profile, history, and notes changed by another signed-in device.
  async function refresh() {
    const token = epoch.current;
    const loaded = await accounts.load();
    if (token === epoch.current) {
      setProfile(loaded.profile);
      setHistory(loaded.history);
      setMessage("Account is up to date.");
    }
  }

  const refreshEnrollment = useCallback(async () => {
    const token = epoch.current;
    const current: Enrollment | undefined = await (await database).get("device", "current");
    if (token === epoch.current && current && current.uid === accounts.identity?.uid)
      setEnrollment({ ...current, webCover: webCover.id });
  }, []);

  // Ends the web session and returns to the public cover.
  async function signOut() {
    const returnPath =
      profile?.role === "SAFE_CONTACT" || mode === "admin"
        ? "/account/sign-in"
        : mode === "download"
          ? "/get"
          : "/";
    const token = ++epoch.current;
    let storageError: unknown;
    // Signing out deletes this account's unsent emergency alert.
    const leaving = accounts.identity?.uid ?? accounts.lockedIdentity?.uid ?? enrollment?.uid;
    if (leaving) void discardEmergency(leaving);
    try {
      const db = await database;
      await Promise.all([db.delete("device", "current"), db.delete("device", "blocked-entry")]);
    } catch (error) {
      storageError = error;
    }
    setEnrollment(null);
    setOnboardingProfile(null);
    pendingEntry.current = null;
    entryOwner.current = null;
    setRequestedConversation(null);
    setProfile(null);
    setHistory(emptyHistory());
    setPasswordRecoveryEnrolled(null);
    setPasswordRecoveryKeysetExists(false);
    setPhase("public");
    go(returnPath);
    try {
      await accounts.signOut();
      if (storageError) throw storageError;
    } catch (error) {
      if (token === epoch.current) setMessage(friendlyError(error));
      throw error;
    } finally {
      if (token === epoch.current) setBusy(false);
    }
  }

  return (
    <SessionContext.Provider
      value={{
        path, go, phase, hasEntryToken: Boolean(pendingEntry.current),
        profile, history, enrollment, page, setPage, requestedConversation, setRequestedConversation, busy, message,
        clearMessage: () => setMessage(""), perform, authenticate, completeSetup,
        beginEntry, quickExit, unlock, unlockApp, saveAppLock, changeAppLock, recoverEncryptedAccess, enablePasswordRecovery, refreshPasswordRecoveryStatus,
        hasEncryptedAccess: Boolean(accounts.identity && accountKeysetSession.current(accounts.identity.uid)),
        passwordRecoveryEnrolled, passwordRecoveryKeysetExists, saveProfile, saveEntry,
        record, refresh, signOut, idleSeconds, idleTimeoutSeconds, setIdleTimeoutSeconds, noteInteraction, cloudMode, onboardingProfile,
      }}
    >
      <RefreshEnrollmentContext.Provider value={refreshEnrollment}>
        {children}
      </RefreshEnrollmentContext.Provider>
    </SessionContext.Provider>
  );
}
