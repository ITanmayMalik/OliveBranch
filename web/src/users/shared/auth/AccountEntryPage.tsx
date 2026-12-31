// All safe-app roles: handles web account sign-in and registration.
import { useLayoutEffect, useRef, useState } from "react";
import { ThemePullChain } from "../../../components/AppearanceSettings";
import welcomeLogo from "../../../assets/welcome_olive_logo.png";
import { ArrowLeft, ArrowRight, BriefcaseBusiness, ShieldCheck, Leaf, Lock, LogIn, User, UserPlus, Users } from "lucide-react";
import { BranchProgress } from "./BranchProgress";
import { Requirements } from "./Requirement";
import {
  Button,
  Field,
  Form,
  Logo,
  Forward,
  shakeNamedFields,
} from "../../../components/SharedComponents";
import {
  normalizeUsername,
  passwordExcludesUsername,
  reservedUsername,
  validUsername,
  validPassword,
  type Role,
} from "../../../domain/DomainModels";
import { useSession } from "../../../session/SessionProvider";
export { Setup } from "./AccountSetup";
const publicRoles = [
  { id: "USER", name: "User", Icon: User, description: "The person using the private cover and safe app" },
  { id: "SAFE_CONTACT", name: "Safe Contact", Icon: Users, description: "A trusted person helping someone" },
] as const;
const organizationRoles = [
  { id: "STAFF", name: "Staff", Icon: BriefcaseBusiness, description: "Organization staff" },
  { id: "ADMIN", name: "Admin", Icon: ShieldCheck, description: "Organization administrator" },
] as const;

function AccountType({ role, onChange }: { role: Role; onChange: (role: Role) => void }) {
  const roles = role === "STAFF" || role === "ADMIN" ? organizationRoles : publicRoles;
  return (
    <fieldset className="account-type" data-role={role} aria-describedby="role-description">
      <legend>Account type</legend>
      <div className="role-tabs">
        {roles.map(({ id, name, Icon }) => (
          <label key={id}>
            <input type="radio" name="accountType" value={id} checked={role === id} onChange={() => onChange(id)} />
            <Icon size={20} aria-hidden="true" />
            <span data-name={name}>{name}</span>
          </label>
        ))}
      </div>
      <div id="role-description" aria-live="polite">
        {roles.map(({ id, description }) => (
          <span key={id} aria-hidden={role !== id}>{description}</span>
        ))}
      </div>
    </fieldset>
  );
}

// Shows the sign-in or registration form for the selected account role.
export function AuthPage({
  organizationOnly = false,
}: {
  organizationOnly?: boolean;
}) {
  const session = useSession();
  const create = !organizationOnly && session.path === "/account/create";
  const [role, setRole] = useState<Role>(organizationOnly ? "STAFF" : "USER");
  const [signingIn, setSigningIn] = useState(false);
  const welcome = !organizationOnly && session.path === "/account/sign-in" && !signingIn;
  const title = useRef<HTMLHeadingElement>(null);
  const RoleIcon = [...publicRoles, ...organizationRoles].find(({ id }) => id === role)!.Icon;
  const roleName = role === "USER" ? "User" : "Safe Contact";
  useLayoutEffect(() => {
    title.current?.focus({ preventScroll: true });
    window.scrollTo({ top: 0, behavior: "instant" });
  }, [welcome, session.path]);
  const [typed, setTyped] = useState({ username: "", password: "", confirmation: "" });
  const type = (key: keyof typeof typed) => (event: { target: { value: string } }) =>
    setTyped((now) => ({ ...now, [key]: event.target.value }));
  const name = normalizeUsername(typed.username);
  const matching = typed.confirmation !== "" && typed.confirmation === typed.password;
  const filled = create
    ? [validUsername(typed.username) && !reservedUsername(typed.username), validPassword(typed.password) && passwordExcludesUsername(typed.password, typed.username), matching]
    : [name.length >= 4, typed.password !== ""];
  const renewingPin = session.path === "/account/link";
  // The same number of steps as the setup pages that follow.
  const steps = organizationOnly ? 2 : role === "USER" ? (create ? 7 : 2) : create ? 4 : 1;
  const needed = organizationOnly ? 5 : role === "USER" ? (create ? 9 : 4) : 6;
  function switchTo(path: string) {
    setTyped({ username: "", password: "", confirmation: "" });
    session.clearMessage();
    setSigningIn(false);
    if (path !== session.path) session.go(path);
  }
  const usernameField = (
    <>
      <Field
        label={
          role === "STAFF" || role === "ADMIN"
            ? "Username or email"
            : "Username"
        }
        name="username"
        autoComplete="username"
        onChange={type("username")}
        required
        minLength={create ? 8 : 4}
        maxLength={create ? 24 : 254}
      />
      {create && <Requirements typed={typed.username !== ""} rules={[
        ["8–24 characters", name.length >= 8 && name.length <= 24],
        ["Letters, numbers or _", /^[a-z0-9_]+$/.test(name)],
        ["At least 1 letter", /[a-z]/.test(name)],
        ["Does not start with org_", !reservedUsername(name)],
      ]} />}
    </>
  );
  const form = (
    <Form
      key={create ? "create-account" : "sign-in"}
      onSubmit={async (data, form) => {
        const username = String(data.get("username"));
        const password = String(data.get("password"));
        await session.perform(async () => {
          if (create && !validUsername(username)) {
            shakeNamedFields(form, ["username"]);
            throw new Error(
              "Use 8–24 lowercase letters, numbers, or underscores.",
            );
          }
          if (create && reservedUsername(username)) {
            shakeNamedFields(form, ["username"]);
            throw new Error("Usernames starting with org_ are reserved for organization accounts.");
          }
          if (create && !passwordExcludesUsername(password, username)) {
            shakeNamedFields(form, ["password"]);
            throw new Error("Password must not contain your username.");
          }
          if (create && !validPassword(password)) {
            shakeNamedFields(form, ["password"]);
            throw new Error(
              "Use 8–24 characters with a letter, number, and symbol.",
            );
          }
          if (create && password !== data.get("confirmation")) {
            shakeNamedFields(form, ["password", "confirmation"]);
            throw new Error("Passwords do not match.");
          }
          try {
            await session.authenticate(username, password, role, create);
          } catch (failure) {
            const details = failure instanceof Error ? failure.message.toLowerCase() : "";
            if (create && details.includes("username")) {
              shakeNamedFields(form, ["username"]);
            } else if (details.includes("password")) {
              shakeNamedFields(form, ["password"]);
            } else {
              shakeNamedFields(form, ["username", "password"]);
            }
            throw failure;
          }
        });
      }}
    >
      <div className="entry-fields" data-page={create ? "create" : "login"}>
        {create && <div className="setup-group">{usernameField}</div>}
        <div className="setup-group credential-pair">
          {organizationOnly && <AccountType role={role} onChange={setRole} />}
          {!create && <>{usernameField}<hr /></>}
          <Field
            label="Password"
            name="password"
            type="password"
            autoComplete={create ? "new-password" : "current-password"}
            onChange={type("password")}
            required
            minLength={create ? 8 : 1}
            maxLength={create ? 24 : 128}
          />
          {create && <Requirements typed={typed.password !== ""} rules={[
            ["8–24 characters", typed.password.length >= 8 && typed.password.length <= 24],
            ["At least 1 letter", /\p{L}/u.test(typed.password)],
            ["At least 1 number", /\d/.test(typed.password)],
            ["At least 1 special character", /[^\p{L}\p{N}\s]/u.test(typed.password)],
            ["Password must not contain your username.", passwordExcludesUsername(typed.password, typed.username)],
          ]} />}
          {create && <hr />}
          {create && (
            <Field
              label="Confirm password"
              name="confirmation"
              type="password"
              autoComplete="new-password"
              onChange={type("confirmation")}
              required
              maxLength={24}
            />
          )}
          {create && <Requirements typed={typed.password !== "" || typed.confirmation !== ""} rules={[["Passwords match", matching]]} />}
        </div>
        {session.message && (
          <p className="form-error" role="alert">
            {session.message}
          </p>
        )}
      </div>
      {!organizationOnly && !create && !renewingPin && (
        <div className="account-utility-links">
          <button className="text-link" type="button" onClick={() => switchTo("/account/link")}>
            Forgot your PIN? <ArrowRight size={15} aria-hidden="true" />
          </button>
        </div>
      )}
      {!session.cloudMode && (
        <div className="storage-note">
          <Leaf size={18} aria-hidden="true" />
          <span>Local preview. Accounts stay in this browser.</span>
        </div>
      )}
      <div className="setup-controls">
        {!organizationOnly && (
          <Button variant="outline" disabled={session.busy} onClick={() => switchTo("/account/sign-in")}>
            <ArrowLeft size={17} aria-hidden="true" /> Back
          </Button>
        )}
        <Button type="submit" disabled={session.busy}>
          <Forward>
            {session.busy
              ? "Please wait…"
              : create
                ? "Create account"
                : "Sign in"}
          </Forward>
        </Button>
      </div>
    </Form>
  );

  const heading = organizationOnly ? "Organization sign-in" : create
    ? `Create your ${roleName} account` : `${roleName} sign in`;

  return (
    <div className="access-page account-entry">
      <header className="access-header" data-settings-header="true">
        {!welcome && <Logo small />}
        {welcome && (
          <button className="text-link access-back" type="button" onClick={() => session.go("/")}>
            <ArrowLeft size={16} aria-hidden="true" /> Back to Little Grove
          </button>
        )}
        <ThemePullChain />
      </header>
      {welcome ? (
        <main id="main" className="entry-welcome setup-step" data-back="true" key="welcome">
          <div className="welcome-title">
            <span className="entry-cookie"><img src={welcomeLogo} alt="" width={74} height={74} /></span>
            <span>Olive Branch</span>
            <h1 ref={title} tabIndex={-1}>Welcome</h1>
            <p>First, choose what kind of account you use.</p>
          </div>
          <div className="setup-group">
            <AccountType role={role} onChange={setRole} />
            <Button disabled={session.busy} onClick={() => switchTo("/account/create")}>
              <UserPlus size={22} aria-hidden="true" /> Create a new account
            </Button>
            <Button variant="outline" disabled={session.busy} onClick={() => { session.clearMessage(); setSigningIn(true); }}>
              <LogIn size={22} aria-hidden="true" /> Sign in to an existing account
            </Button>
            {session.message && <p className="form-error" role="alert">{session.message}</p>}
          </div>
          <p className="exit-tip" aria-hidden={role !== "USER"}><Lock size={16} aria-hidden="true" /> Quick exit locks and returns to your cover.</p>
        </main>
      ) : (
        <main className="setup-main" id="main">
          {steps > 1 && <BranchProgress step={0} steps={steps} ready={filled.every(Boolean)} filled={filled.filter(Boolean).length} needed={needed} />}
          <div className="step-card">
            <div className="setup-step" key={session.path}>
              <div className="setup-title">
                <span className="entry-cookie"><RoleIcon size={26} aria-hidden="true" /></span>
                <p>{organizationOnly ? "Olive Tree" : "Olive Branch"}</p>
                <h1 ref={title} tabIndex={-1}>{heading}</h1>
                {renewingPin && <p>Then choose a new PIN.</p>}
              </div>
              {form}
            </div>
          </div>
        </main>
      )}
    </div>
  );
}
