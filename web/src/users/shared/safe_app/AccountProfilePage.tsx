// All safe-app roles: shows profile details for signed-in users.
import { useEffect, useState } from "react";
import { Check, Mail } from "lucide-react";
import { BirthdayField } from "../../../components/BirthdayField";
import { emailNotificationsOn, validEmail } from "../../../domain/DomainModels";
import { useSession } from "../../../session/SessionProvider";
import { accounts } from "../../../services/AccountService";
import { ProfilePhotoPicker } from "../auth/ProfilePhoto";
import { Button, Field, Form, shakeNamedFields } from "../../../components/SharedComponents";
import { ShapeMark } from "./ShapeMark";
export default function Profile() {
  const s = useSession();
  const p = s.profile!;
  const [email, setEmail] = useState(p.email);
  useEffect(() => setEmail(p.email), [p.email]);
  const uid = accounts.identity?.uid;
  const emailsOn = emailNotificationsOn(p);
  const hasEmail = Boolean(p.email.trim());
  // Saves straight away. Turning it on also records that the person agrees to receive email.
  const toggleEmails = () =>
    void s.perform(() =>
      s.saveProfile(
        {
          ...p,
          emailNotificationsEnabled: !emailsOn,
          emailCommunicationConsent: !emailsOn || p.emailCommunicationConsent,
        },
        "Changed email notifications",
      ),
    );
  return (
    <Form
      className="profile-form"
      onSubmit={async (data, form) => {
        await s.perform(async () => {
          const next = { ...p };
          for (const key of [
            "fullName",
            "dob",
            "affectedNames",
            "abuserName",
            "situation",
            "phone",
          ] as const)
            next[key] = String(data.get(key) ?? p[key]);
          const cleanEmail = email.trim().toLowerCase();
          if (cleanEmail && !validEmail(cleanEmail)) {
            shakeNamedFields(form, ["email"]);
            throw new Error("Enter a valid email address.");
          }
          next.email = cleanEmail;
          next.emailCommunicationConsent = Boolean(cleanEmail && p.emailCommunicationConsent);
          for (const key of [
            "line1",
            "line2",
            "city",
            "province",
            "postalCode",
            "country",
          ] as const)
            next.address = {
              ...next.address,
              [key]: String(data.get(key) ?? p.address[key]),
            };
          next.region = next.address.city;
          if (
            !next.fullName.trim() ||
            !next.address.city.trim() ||
            !next.dob
          ) {
            const missing = [
              !next.fullName.trim() ? "fullName" : "",
              !next.dob ? "dob" : "",
              !next.address.city.trim() ? "city" : "",
            ].filter(Boolean);
            shakeNamedFields(form, missing);
            throw new Error("Add a name, valid birth date, and city.");
          }
          await s.saveProfile(next);
        });
      }}
    >
      {uid && <ProfilePhotoPicker uid={uid} name={p.fullName || p.username} />}
      <section className="settings-group" aria-labelledby="profile-details-title">
      <h2 id="profile-details-title">Personal details</h2>
      <div className="settings-card">
      <div className="form-grid">
        <Field
          label="Full name"
          name="fullName"
          defaultValue={p.fullName}
          required
          maxLength={120}
        />
        <BirthdayField defaultValue={p.dob} required />
        <Field
          label="People affected"
          name="affectedNames"
          defaultValue={p.affectedNames}
          maxLength={500}
        />
        <Field
          label="Person causing harm"
          name="abuserName"
          defaultValue={p.abuserName}
          maxLength={120}
        />
        <Field
          label="Email (optional)"
          name="email"
          type="email"
          value={email}
          onChange={(e: React.ChangeEvent<HTMLInputElement>) => setEmail(e.target.value)}
          maxLength={254}
        />
        <Field
          label="Phone (optional)"
          name="phone"
          defaultValue={p.phone}
          maxLength={40}
        />
      </div>
      <label className="settings-item profile-email-switch">
        <ShapeMark shape="flower" tint="sky" solid><Mail size={22} aria-hidden="true" /></ShapeMark>
        <span className="settings-copy">
          <strong id="email-switch-label">Email notifications</strong>
          <small id="email-switch-note">
            {!hasEmail
              ? "Save an email address first."
              : emailsOn
                ? "On. We email you about updates."
                : p.emailCommunicationConsent
                  ? "Off. You still get security emails."
                  : "Off. You get no emails."}
          </small>
        </span>
        <input
          type="checkbox"
          role="switch"
          checked={emailsOn}
          aria-labelledby="email-switch-label"
          aria-describedby="email-switch-note"
          disabled={!hasEmail}
          onChange={toggleEmails}
        />
      </label>
      <label className="field">
        <span>Your situation (optional)</span>
        <textarea
          name="situation"
          defaultValue={p.situation}
          maxLength={2000}
        />
      </label>
      </div>
      </section>
      <section className="settings-group" aria-labelledby="profile-location-title">
      <h3 id="profile-location-title">Your location</h3>
      <div className="settings-card">
      <div className="form-grid profile-address">
        {(
          [
            ["line1", "Street"],
            ["line2", "Apartment / unit"],
            ["city", "City"],
            ["province", "Province / state"],
            ["postalCode", "Postal code"],
            ["country", "Country"],
          ] as const
        ).map(([key, label]) => (
          <Field
            key={key}
            label={label}
            name={key}
            defaultValue={p.address[key]}
            required={key === "city"}
            maxLength={160}
          />
        ))}
      </div>
      </div>
      </section>
      <Button type="submit" disabled={s.busy}>
        Save profile <Check size={17} />
      </Button>
    </Form>
  );
}

