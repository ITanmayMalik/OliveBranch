// Safe-app users: shows the user safe contacts and friends.
import { useEffect, useState } from "react";
import { MessageCircle, Pencil, Phone, Plus, Trash2 } from "lucide-react";
import type { Contact } from "../../../domain/DomainModels";
import { useSession } from "../../../session/SessionProvider";
import { Button, Empty, Field, Form, Modal, shakeNamedFields } from "../../../components/SharedComponents";
import { useWalkthroughAction } from "../../shared/safe_app/WalkthroughCoachmark";

// Builds a contact from whatever was given, or null when every field is empty.
// A missing name uses the best value given, so no list shows a blank row.
export function partialContact(id: string, name: string, relationship: string, details: string): Contact | null {
  const given = [name, details, relationship].map((value) => value.trim()).find(Boolean);
  if (!given) return null;
  return {
    id,
    name: (name.trim() || given).slice(0, 120),
    details: details.trim(),
    relationship: relationship.trim(),
  };
}

// A contact saved without a name shows its number as the title. That title is not a name, so the form leaves it blank
// and it follows the number when the number changes.
const typedName = ({ name, details }: Contact) =>
  name && name === details.trim().slice(0, 120) ? "" : name;

// What a contact's details can be used for: a phone number to call or text, or an email address to write to.
export function reachOf(details: string) {
  const email = details.match(/[^\s@,;:<>]+@[^\s@,;:<>]+\.[^\s@,;:<>]+/)?.[0];
  const number = details.replace(email ?? "", "").match(/\+?\(?\d[\d\s().-]*\d/)?.[0].replace(/[^\d+]/g, "");
  const phone = number && number.replace("+", "").length >= 7 ? number : undefined;
  return {
    call: phone && `tel:${phone}`,
    message: phone ? `sms:${phone}` : email && `mailto:${email}`,
  };
}

const AVATAR_TINTS = ["mint", "sky", "sun", "lilac", "rose", "teal"];
// The same name keeps the same colour.
const avatarTint = (name: string) =>
  AVATAR_TINTS[[...name].reduce((sum, letter) => sum + letter.charCodeAt(0), 0) % AVATAR_TINTS.length];
// First and last word, as on the phone.
function initials(name: string) {
  const words = name.trim().split(/\s+/).filter(Boolean);
  const picked = words.length > 1 ? [words[0], words[words.length - 1]] : words;
  return picked.map((word) => [...word][0].toUpperCase()).join("") || "?";
}

export default function Contacts() {
  const s = useSession();
  const p = s.profile!;
  const [editing, setEditing] = useState<Contact | null>(null);
  const [wtOpened, setWtOpened] = useState(false);
  const [formError, setFormError] = useState("");
  const wt = useWalkthroughAction();
  useEffect(() => {
    if (wt.action === "contacts_open_add_modal") {
      setEditing((cur) => cur ?? { id: crypto.randomUUID(), name: "", details: "" });
      setWtOpened(true);
    } else if (wtOpened) {
      setEditing(null);
      setWtOpened(false);
    }
  }, [wt.stepId, wt.action]);
  return (
    <>
      <div className="page-toolbar contacts-toolbar">
        <p>{p.contacts.length} of 100 contacts</p>
        <Button
          disabled={p.contacts.length >= 100}
          onClick={() => {
            setFormError("");
            setEditing({ id: crypto.randomUUID(), name: "", details: "" });
          }}
        >
          <Plus size={17} aria-hidden="true" /> Add a contact
        </Button>
      </div>
      <div className="contacts-list">
        {p.contacts.map((contact, index) => {
          const reach = reachOf(contact.details);
          return (
            <article className="trusted-contact" key={contact.id} style={{ animationDelay: `${Math.min(index, 6) * 45}ms` }}>
              <div className="trusted-contact-who">
                <span className="contact-avatar" data-tint={avatarTint(contact.name)} aria-hidden="true">
                  {initials(contact.name)}
                </span>
                <div>
                  <h2>{contact.name}</h2>
                  {contact.relationship && contact.relationship !== contact.name && <p>{contact.relationship}</p>}
                  {contact.details && contact.details !== contact.name && <p className="preserve-lines">{contact.details}</p>}
                </div>
              </div>
              <div className="trusted-contact-actions">
                {reach.call && (
                  <a className="button" href={reach.call} aria-label={`Call ${contact.name}`}>
                    <Phone size={17} aria-hidden="true" /> Call
                  </a>
                )}
                {reach.message && (
                  <a className="button outline" href={reach.message} aria-label={`Message ${contact.name}`}>
                    <MessageCircle size={17} aria-hidden="true" /> Message
                  </a>
                )}
                <span className="trusted-contact-manage">
                  <button type="button" className="icon-button" aria-label="Edit" title="Edit"
                    onClick={() => { setFormError(""); setEditing(contact); }}>
                    <Pencil size={18} aria-hidden="true" />
                  </button>
                  <button type="button" className="icon-button remove" aria-label="Remove" title="Remove"
                    onClick={() =>
                      void s.perform(() =>
                        s.saveProfile(
                          {
                            ...p,
                            contacts: p.contacts.filter((c) => c.id !== contact.id),
                          },
                          "Removed a trusted contact",
                        ),
                      )
                    }
                  >
                    <Trash2 size={18} aria-hidden="true" />
                  </button>
                </span>
              </div>
            </article>
          );
        })}
      </div>
      {!p.contacts.length && (
        <Empty title="You don’t have to hold every detail in your head.">
          Add someone you trust.
        </Empty>
      )}
      {editing && (
        <Modal
          title={editing.name ? "Edit contact" : "New contact"}
          nonModal={wtOpened}
          onClose={() => { setEditing(null); setWtOpened(false); }}
        >
          <Form
            onSubmit={async (data, form) => {
              await s.perform(async () => {
                setFormError("");
                const given = partialContact(
                  editing.id,
                  String(data.get("name") ?? ""),
                  String(data.get("relationship") ?? ""),
                  String(data.get("details") ?? ""),
                );
                if (!given) {
                  shakeNamedFields(form, ["name", "relationship", "details"]);
                  setFormError("Fill in at least one box.");
                  throw new Error("Fill in at least one box.");
                }
                // Keeps details the phone app added to this contact, such as a linked account.
                const contact = { ...editing, ...given };
                await s.saveProfile(
                  {
                    ...p,
                    contacts: [
                      ...p.contacts.filter((c) => c.id !== contact.id),
                      contact,
                    ],
                  },
                  "Saved a trusted contact",
                );
                setEditing((current) => (current === editing ? null : current));
              });
            }}
          >
            <p>Saving a contact does not alert or connect them, and they are not told if you send an emergency alert.</p>
            <Field
              label="Name (optional)"
              name="name"
              defaultValue={typedName(editing)}
              maxLength={120}
            />
            <Field
              label="Relationship (optional)"
              name="relationship"
              defaultValue={editing.relationship ?? ""}
              maxLength={120}
            />
            <Field
              label="Phone, email, or other details (optional)"
              name="details"
              defaultValue={editing.details}
              maxLength={200}
            />
            {formError && <p className="form-error" role="alert">{formError}</p>}
            <Button type="submit" disabled={s.busy}>
              Save contact
            </Button>
          </Form>
        </Modal>
      )}
    </>
  );
}

