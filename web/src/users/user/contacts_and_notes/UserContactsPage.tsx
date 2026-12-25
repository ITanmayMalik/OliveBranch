// Safe-app users: shows the user safe contacts and friends.
import { useEffect, useState } from "react";
import { Pencil, Plus, Trash2 } from "lucide-react";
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
      <div className="page-toolbar">
        <p>{p.contacts.length} of 100 contacts</p>
        <Button
          disabled={p.contacts.length >= 100}
          onClick={() => {
            setFormError("");
            setEditing({ id: crypto.randomUUID(), name: "", details: "" });
          }}
        >
          <Plus size={17} /> Add a contact
        </Button>
      </div>
      <div className="safe-card-grid">
        {p.contacts.map((contact) => (
          <article className="contact-card panel" key={contact.id}>
            <span className="avatar">{(contact.name.trim()[0] || "?").toUpperCase()}</span>
            <h2>{contact.name}</h2>
            {contact.relationship && contact.relationship !== contact.name && <p>{contact.relationship}</p>}
            {contact.details && contact.details !== contact.name && <p className="preserve-lines">{contact.details}</p>}
            <div className="toolbar-actions">
              <Button variant="outline" onClick={() => { setFormError(""); setEditing(contact); }}>
                <Pencil size={16} aria-hidden="true" /> Edit
              </Button>
              <Button
                variant="outline danger"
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
                <Trash2 size={16} aria-hidden="true" /> Remove
              </Button>
            </div>
          </article>
        ))}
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

