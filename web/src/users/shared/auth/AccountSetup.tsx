// New accounts: the setup pages after sign-up, in the same order as the phone app.
import { useLayoutEffect, useRef, useState, type ChangeEvent } from "react";
import { ArrowLeft, BriefcaseBusiness, LogOut, Plus, ShieldCheck, User, Users, X } from "lucide-react";
import { ThemePullChain } from "../../../components/AppearanceSettings";
import { BirthdayField } from "../../../components/BirthdayField";
import { Button, Field, Form, Forward, Logo, shakeNamedFields } from "../../../components/SharedComponents";
import { emptyProfile, validEmail, validPin, type Contact, type Profile } from "../../../domain/DomainModels";
import { accounts, triggerHash } from "../../../services/AccountService";
import { useSession } from "../../../session/SessionProvider";
import { InviteCodeEntry } from "../safe_app/FriendInviteControls";
import { BranchProgress } from "./BranchProgress";
import { CityField } from "./CityField";
import { PinSetup } from "./PinSetup";
import { ProfilePhotoPicker } from "./ProfilePhoto";
import { Requirements } from "./Requirement";
import { SafetyQuestions, emptyIntake } from "./SafetyQuestions";

type PageName = "details" | "location" | "entry" | "invite" | "questions" | "pin";
type Typing = ChangeEvent<HTMLInputElement>;

const TITLES: Record<PageName, string> = {
  details: "Personal details", location: "Location", entry: "Safe entry", invite: "Invite code",
  questions: "Safety plan questionnaire", pin: "Protect your safe area",
};
const ADDRESS = [
  ["province", "Province / state (optional)"], ["postalCode", "Postal / ZIP code (optional)"], ["country", "Country (optional)"],
] as const;

const validTrigger = (value: string) => value.trim().length >= 3 && value.trim().length <= 64;
// Contacts are optional and may be partial. Only something typed as an email address is checked.
const validContact = (details: string) => !details.includes("@") || /\s/.test(details.trim()) || validEmail(details);

function AffectedPeopleFields({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  const [people, setPeople] = useState(() => value.split("\n").filter(Boolean).map((line) => {
    const match = /^(.*) \(([0-9]{1,3})\)$/.exec(line);
    return match ? { name: match[1], age: match[2] } : { name: line, age: "" };
  }));
  const rows = people.length ? people : [{ name: "", age: "" }];
  function update(next: typeof rows) {
    const saved = next.filter(({ name }) => name.trim()).map(({ name, age }) =>
      name.trim() + (age ? ` (${age})` : ""),
    ).join("\n");
    if (saved.length <= 500) {
      setPeople(next);
      onChange(saved);
    }
  }
  return <fieldset className="field full">
    <legend>People affected (optional)</legend>
    {rows.map((person, index) => (
      <div className="field" key={index}>
        <Field label={`Person ${index + 1} name`} value={person.name}
          onChange={(event: Typing) =>
            update(rows.map((row, i) => i === index ? { ...row, name: event.target.value } : row))}
        />
        <Field label={`Person ${index + 1} age (optional)`} type="number" min={0} max={130}
          value={person.age} onChange={(event: Typing) => {
            const age = event.target.value;
            if (!age || (/^[0-9]{1,3}$/.test(age) && Number(age) <= 130)) {
              update(rows.map((row, i) => i === index ? { ...row, age } : row));
            }
          }}
        />
        {rows.length > 1 && <button type="button" className="button outline"
          onClick={() => update(rows.filter((_, i) => i !== index))}
        >Remove person {index + 1}</button>}
      </div>
    ))}
    <button type="button" className="button outline" disabled={!rows.at(-1)?.name.trim() || value.length >= 500}
      onClick={() => update([...rows, { name: "", age: "" }])}
    >Add another person</button>
  </fieldset>;
}

const emptyContact = { name: "", relationship: "", details: "" };
/** The contact being typed, or nothing while every box is empty. */
function typedContact(draft: typeof emptyContact): Contact[] {
  const [name, relationship, details] = [draft.name, draft.relationship, draft.details].map((text) => text.trim());
  const label = name || details || relationship;
  return label ? [{ id: crypto.randomUUID(), name: label.slice(0, 120), details, relationship }] : [];
}

function ContactFields({ contacts, draft, onContacts, onDraft }: {
  contacts: Contact[]; draft: typeof emptyContact; onContacts: (next: Contact[]) => void; onDraft: (next: typeof emptyContact) => void;
}) {
  const change = (key: keyof typeof emptyContact) => (event: Typing) => onDraft({ ...draft, [key]: event.target.value });
  return (
    <section className="setup-contacts" aria-labelledby="setup-contacts">
      <h2 id="setup-contacts">Safe contacts</h2>
      <p>Optional. Olive never contacts them by itself.</p>
      {contacts.length > 0 && <ul>{contacts.map((contact) => (
        <li key={contact.id}>
          <span><strong>{contact.name}</strong><small>{[contact.relationship, contact.details].filter((text) => text && text !== contact.name).join(" · ")}</small></span>
          <button type="button" className="icon-button" aria-label={`Remove ${contact.name}`} onClick={() => onContacts(contacts.filter(({ id }) => id !== contact.id))}><X size={18} aria-hidden="true" /></button>
        </li>
      ))}</ul>}
      <div className="setup-group form-grid">
        <Field label="Contact name (optional)" name="contactName" value={draft.name} onChange={change("name")} maxLength={120} autoComplete="off" />
        <Field label="Relationship (optional)" name="contactRelationship" value={draft.relationship} onChange={change("relationship")} maxLength={120} autoComplete="off" />
        <Field label="Phone or email (optional)" name="contactDetails" value={draft.details} onChange={change("details")} maxLength={200} autoComplete="off"
          error={validContact(draft.details) ? undefined : "Enter a valid email address."} />
        <Button variant="outline" disabled={!typedContact(draft).length || !validContact(draft.details) || contacts.length >= 100}
          onClick={() => { onContacts([...contacts, ...typedContact(draft)]); onDraft(emptyContact); }}><Plus size={17} aria-hidden="true" /> Add another contact</Button>
      </div>
    </section>
  );
}

export function Setup() {
  const session = useSession();
  const identity = accounts.identity!;
  const Badge = { USER: User, SAFE_CONTACT: Users, STAFF: BriefcaseBusiness, ADMIN: ShieldCheck }[identity.role];
  const existing = session.onboardingProfile;
  const personal = identity.role === "USER";
  const organization = identity.role === "STAFF" || identity.role === "ADMIN";
  // A finished account only needs a PIN for this browser.
  const [returning] = useState(() => Boolean(personal && existing?.fullName && existing.dob && existing.address.city));
  const [pages] = useState<PageName[]>(() => {
    if (organization) return ["details"];
    if (returning) return existing?.triggerHash ? ["pin"] : ["entry", "pin"];
    return personal ? ["details", "location", "entry", "invite", "questions", "pin"] : ["details", "location", "invite"];
  });
  const [index, setIndex] = useState(0);
  const [back, setBack] = useState(false);
  const [profile, setProfile] = useState<Profile>(existing ?? emptyProfile(identity.username, identity.role));
  const [trigger, setTrigger] = useState("");
  const [contact, setContact] = useState(emptyContact);
  const [pin, setPin] = useState("");
  const [confirmation, setConfirmation] = useState("");
  const [repeating, setRepeating] = useState(false);
  const heading = useRef<HTMLHeadingElement>(null);
  const page = pages[index];
  const last = index === pages.length - 1;

  const named = Boolean(profile.fullName.trim());
  const emailReady = !profile.email.trim() || (validEmail(profile.email) && Boolean(profile.emailCommunicationConsent));
  const city = Boolean(profile.address.city.trim());
  const triggerReady = Boolean(profile.triggerHash) || validTrigger(trigger);
  const pinReady = validPin(pin);
  const pinsMatch = Boolean(confirmation) && pin === confirmation;
  const ready: Record<PageName, boolean> = {
    details: named && Boolean(profile.dob) && emailReady && (!organization || city), location: city,
    entry: triggerReady && validContact(contact.details), invite: true, questions: true, pin: pinReady && pinsMatch,
  };
  const required = [
    ...(returning ? [] : [named, Boolean(profile.dob), city]),
    ...(personal && (!returning || pages.includes("entry")) ? [triggerReady] : []),
    ...(personal ? [pinReady, pinsMatch] : []),
  ];
  // The username and password from the first step are already done.
  const signedIn = returning || organization ? 2 : 3;

  useLayoutEffect(() => {
    window.scrollTo({ top: 0, behavior: "instant" });
    heading.current?.focus({ preventScroll: true });
  }, [index]);

  function move(step: number) {
    session.clearMessage();
    askPin(false);
    setBack(step < 0);
    setIndex(index + step);
  }
  /** Shows "Create a PIN" or "Repeat your PIN". Repeating always starts empty. */
  function askPin(again: boolean) {
    setConfirmation("");
    setRepeating(again);
  }
  function update(key: keyof Profile, value: string) {
    setProfile((p) => ({ ...p, [key]: value }));
  }
  function updateAddress(key: keyof Profile["address"], value: string) {
    setProfile((p) => ({ ...p, ...(key === "city" ? { region: value } : {}), address: { ...p.address, [key]: value } }));
  }

  /** Stops with a message when something on this page is missing. */
  function check(data: FormData, form: HTMLFormElement): Profile {
    const fail = (fields: string[], message: string): never => {
      shakeNamedFields(form, fields);
      throw new Error(message);
    };
    if (page === "details") {
      const email = profile.email.trim().toLowerCase();
      if (email && !validEmail(email)) fail(["email"], "Enter a valid email address.");
      if (email && !profile.emailCommunicationConsent) fail(["emailCommunicationConsent"], "Tick the email box, or clear the email field.");
      const next = { ...profile, dob: String(data.get("dob") ?? ""), email, emailCommunicationConsent: Boolean(email && profile.emailCommunicationConsent) };
      const missing = [!next.fullName.trim() && "fullName", !next.dob && "dob", organization && !city && "city"].filter((name): name is string => Boolean(name));
      if (missing.length) fail(missing, organization ? "Add your name, a valid birth date, and city." : "Add your name and a valid birth date.");
      return next;
    }
    if (page === "location" && !city) fail(["city"], "Add your city.");
    if (page === "entry" && !triggerReady) fail(["trigger"], "Choose a trigger with 3–64 characters.");
    if (page === "entry" && !validContact(contact.details)) fail(["contactDetails"], "Enter a valid email address.");
    if (page === "pin" && !pinReady) fail(["pin"], "Enter 4–6 digits.");
    if (page === "pin" && !(pinReady && pinsMatch)) fail(["confirmation"], "Enter matching PINs with 4–6 digits.");
    return profile;
  }

  async function next(data: FormData, form: HTMLFormElement) {
    if (page === "pin" && pinReady && !repeating) {
      session.clearMessage();
      askPin(true);
      return;
    }
    await session.perform(async () => {
      const checked = check(data, form);
      setProfile(checked);
      if (!last) { move(1); return; }
      try {
        await session.completeSetup({
          ...checked,
          ...(personal && !returning ? { safetyIntake: { ...(checked.safetyIntake ?? emptyIntake()), completed: true } } : {}),
          contacts: personal ? [...checked.contacts, ...typedContact(contact)].slice(0, 100) : checked.contacts,
          triggerHash: personal && trigger ? await triggerHash(trigger) : checked.triggerHash,
        }, pin);
      } catch (failure) {
        if (page === "pin") shakeNamedFields(form, ["confirmation"]);
        throw failure;
      }
    });
  }

  const cityField = <CityField value={profile.address.city} onChange={(value) => updateAddress("city", value)} />;
  return (
    <div className="setup-page access-page">
      <header className="site-header" data-settings-header="true">
        <Logo small />
        <div className="access-header-actions">
          <Button variant="exit floating-quick-exit" onClick={session.quickExit}>
            <LogOut size={17} aria-hidden="true" /> Quick Exit
          </Button>
          <button className="text-link" onClick={() => void session.perform(session.signOut)}>
            Sign out
          </button>
        </div>
        <ThemePullChain />
      </header>
      <main id="main" className="setup-main">
        <BranchProgress step={index + 1} steps={pages.length + 1} ready={ready[page]} pageComplete={[true, ...pages.map((name) => ready[name])]} filled={signedIn + required.filter(Boolean).length} needed={signedIn + required.length} />
        <div className="step-card">
          <div key={page} className="setup-step" data-back={back}>
            <div className="setup-title">
              <span className="entry-cookie">{page === "pin" ? <ShieldCheck size={26} aria-hidden="true" /> : <Badge size={26} aria-hidden="true" />}</span>
              <p>{page === "pin" ? "Olive Branch" : "Your profile"}</p>
              <h1 ref={heading} tabIndex={-1}>{TITLES[page]}</h1>
              {page === "pin" && <p id="pin-only-here">Only for this browser. Do not reuse your phone PIN.</p>}
            </div>
            {/* The invite has a form of its own, so it stays outside this page's form. */}
            {page === "invite" && <div className="entry-fields" data-page="invite"><div className="setup-group"><InviteCodeEntry /></div></div>}
            <Form className="setup-form" onSubmit={next}>
              {page !== "invite" && <div className="entry-fields" data-page={page}>
                {page === "details" && <>
                  {personal && <ProfilePhotoPicker uid={identity.uid} name={profile.fullName || identity.username} />}
                  <div className="setup-group form-grid">
                    <Field label="Full name" name="fullName" value={profile.fullName} onChange={(e: Typing) => update("fullName", e.target.value)} autoComplete="name" required maxLength={120} />
                    <BirthdayField defaultValue={profile.dob} onChange={(dob) => update("dob", dob)} required />
                    {organization && cityField}
                    <Field label="Email (optional)" name="email" type="email" autoComplete="email" value={profile.email}
                      onChange={(e: Typing) => {
                        const email = e.target.value;
                        setProfile((p) => ({ ...p, email, emailCommunicationConsent: email.trim() ? Boolean(p.emailCommunicationConsent) : false }));
                      }}
                      maxLength={254}
                    />
                    {profile.email.trim().length > 0 && (
                      <label className="checkbox-field full">
                        <input type="checkbox" name="emailCommunicationConsent" checked={Boolean(profile.emailCommunicationConsent)}
                          onChange={(e) => setProfile((p) => ({ ...p, emailCommunicationConsent: e.target.checked }))} />
                        <span>I agree to receive email notifications and communications from Olive Branch.</span>
                      </label>
                    )}
                  </div>
                  {personal && <div className="setup-group form-grid">
                    <AffectedPeopleFields value={profile.affectedNames} onChange={(value) => update("affectedNames", value)} />
                    <Field label="Abuser's name (optional)" value={profile.abuserName} onChange={(e: Typing) => update("abuserName", e.target.value)} maxLength={120} />
                    <label className="field description-field">
                      <span>Brief description (optional)</span>
                      <textarea value={profile.situation} onChange={(e) => update("situation", e.target.value)} maxLength={2000} />
                    </label>
                  </div>}
                </>}
                {page === "location" && <>
                  <div className="setup-group form-grid">
                    <Field label="Street address (optional)" name="line1" value={profile.address.line1} onChange={(e: Typing) => updateAddress("line1", e.target.value)} autoComplete="off" maxLength={160} />
                    <Field label="Apartment / unit (optional)" name="line2" value={profile.address.line2} onChange={(e: Typing) => updateAddress("line2", e.target.value)} autoComplete="off" maxLength={160} />
                    {cityField}
                    {ADDRESS.map(([key, label]) => <Field key={key} label={label} name={key} value={profile.address[key]} onChange={(e: Typing) => updateAddress(key, e.target.value)} autoComplete="off" maxLength={160} />)}
                  </div>
                  <p className="help-note">Only your city is required.</p>
                </>}
                {page === "entry" && <>
                  {!profile.triggerHash && <div className="setup-group">
                    <Field label="Trigger word or phrase" name="trigger" type="password" value={trigger} onChange={(e: Typing) => setTrigger(e.target.value)} maxLength={64} required autoComplete="off" />
                    <Requirements typed={trigger.length > 0} rules={[["3–64 characters", validTrigger(trigger)]]} />
                  </div>}
                  <ContactFields contacts={profile.contacts} draft={contact} onDraft={setContact} onContacts={(contacts) => setProfile((p) => ({ ...p, contacts }))} />
                </>}
                {page === "questions" && <SafetyQuestions value={profile.safetyIntake ?? emptyIntake()} onChange={(safetyIntake) => setProfile((p) => ({ ...p, safetyIntake }))} />}
                {page === "pin" && <PinSetup pin={pin} confirmation={confirmation} repeating={repeating} busy={session.busy} onRepeating={askPin}
                  onPin={(value) => { if (session.message) session.clearMessage(); setPin(value); askPin(false); }}
                  onConfirmation={(value) => { if (session.message) session.clearMessage(); setConfirmation(value); setRepeating(true); }} />}
              </div>}
              {session.message && <p role="alert" className="form-error">{session.message}</p>}
              <div className="setup-controls">
                {index > 0 && <Button variant="outline" disabled={session.busy} onClick={() => move(-1)}><ArrowLeft size={17} aria-hidden="true" /> Back</Button>}
                <Button type="submit" disabled={session.busy}>
                  <Forward>{session.busy && last ? "Saving…" : organization ? "Finish setup" : page === "pin" && !repeating ? "Continue" : last ? "Finish" : "Next"}</Forward>
                </Button>
              </div>
            </Form>
          </div>
        </div>
      </main>
    </div>
  );
}
