// All roles: shows the optional profile picture, or initials when there is none.
import { useEffect, useState } from "react";
import { Camera, Trash2 } from "lucide-react";
import { Button } from "../../../components/SharedComponents";
import { onPhotoChange, preparePhoto, readPhoto, removePhoto, savePhoto } from "./profilePhotoStore";

export function initials(name: string): string {
  const words = name.trim().split(/[\s_]+/).filter(Boolean);
  return words.slice(0, 2).map((word) => word[0]!.toUpperCase()).join("") || "?";
}

/** Shows the account's picture or initials. The picture leaves memory when the page closes or the account changes. */
export function ProfileAvatar({ uid, name }: { uid?: string; name: string }) {
  const [photo, setPhoto] = useState<string | null>(null);
  useEffect(() => {
    if (!uid) return;
    let latest = 0;
    const refresh = () => {
      const request = ++latest;
      readPhoto(uid)
        .catch(() => null)
        .then((saved) => { if (request === latest) setPhoto(saved); });
    };
    refresh();
    const stop = onPhotoChange(refresh);
    return () => {
      latest++;
      stop();
      setPhoto(null);
    };
  }, [uid]);
  return (
    <span className="avatar" aria-hidden="true">
      {photo ? <img src={photo} alt="" /> : initials(name)}
    </span>
  );
}

/** Lets the user add, change or remove a picture that is never uploaded. */
export function ProfilePhotoPicker({ uid, name }: { uid: string; name: string }) {
  const [photo, setPhoto] = useState<string | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    readPhoto(uid).then((saved) => { if (active) setPhoto(saved); }).catch(() => undefined);
    return () => { active = false; };
  }, [uid]);

  async function change(action: () => Promise<void>) {
    setError("");
    try {
      await action();
      setPhoto(await readPhoto(uid));
    } catch {
      setError("That picture could not be saved.");
    }
  }

  return (
    <fieldset className="profile-photo">
      <legend>Your picture (optional)</legend>
      {photo
        ? <img className="profile-photo-preview" src={photo} alt="Your picture" />
        : <span className="profile-photo-preview" aria-hidden="true">{initials(name)}</span>}
      <div className="profile-photo-actions">
        <label className="button outline">
          <Camera size={17} aria-hidden="true" /> {photo ? "Change picture" : "Choose a picture"}
          <input
            className="sr-only"
            type="file"
            accept="image/*"
            onChange={(event) => {
              const file = event.target.files?.[0];
              event.target.value = "";
              if (file) void change(async () => savePhoto(uid, await preparePhoto(file)));
            }}
          />
        </label>
        {photo && (
          <Button variant="outline" onClick={() => void change(() => removePhoto(uid))}>
            <Trash2 size={17} aria-hidden="true" /> Remove picture
          </Button>
        )}
      </div>
      <small>Stays in this browser.</small>
      {error && <p className="form-error" role="alert">{error}</p>}
    </fieldset>
  );
}
