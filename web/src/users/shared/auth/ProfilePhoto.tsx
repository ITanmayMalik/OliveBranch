// All roles: shows the optional profile picture, or initials when there is none.
import { useEffect, useState } from "react";
import { Pencil, Trash2 } from "lucide-react";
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

/** The picture with a pencil button on it, which chooses a new one. */
export function ProfilePhotoPicker({ uid, name, bare = false }: { uid: string; name: string; bare?: boolean }) {
  const [photo, setPhoto] = useState<string | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    const refresh = () => void readPhoto(uid).then((saved) => { if (active) setPhoto(saved); }).catch(() => undefined);
    refresh();
    const stop = onPhotoChange(refresh);
    return () => { active = false; stop(); };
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

  const label = photo ? "Change picture" : "Choose a picture";
  const body = (
    <>
      <div className="profile-photo-frame">
        {photo
          ? <img className="profile-photo-preview" src={photo} alt="Your picture" />
          : <span className="profile-photo-preview" aria-hidden="true">{initials(name)}</span>}
        <label className="profile-photo-edit" title={label}>
          <Pencil size={17} aria-hidden="true" />
          <span className="sr-only">{label}</span>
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
      </div>
      {!bare && <div className="photo-caption"><strong>Your picture (optional)</strong><small>Stays in this browser.</small></div>}
      {photo && (
        <button type="button" className="text-link" onClick={() => void change(() => removePhoto(uid))}>
          <Trash2 size={17} aria-hidden="true" /> Remove picture
        </button>
      )}
      {error && <p className="form-error" role="alert">{error}</p>}
    </>
  );
  return bare ? <div className="profile-photo bare">{body}</div> : (
    <div className="profile-photo" role="group" aria-label="Your picture (optional)">
      {body}
    </div>
  );
}
