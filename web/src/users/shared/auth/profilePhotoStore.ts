// All roles: keeps one optional profile picture per account, encrypted, in this browser only.
import { openDB } from "idb";

interface SavedPhoto {
  iv: Uint8Array<ArrayBuffer>;
  data: ArrayBuffer;
}

const PHOTO_SIDE = 384;
const changeEvent = "olive-profile-photo-change";

/** Tells open pages in this tab when a picture is saved or removed. The event carries no picture or account id. */
export function onPhotoChange(listener: () => void): () => void {
  window.addEventListener(changeEvent, listener);
  return () => window.removeEventListener(changeEvent, listener);
}
const announceChange = () => window.dispatchEvent(new Event(changeEvent));

const open = () =>
  openDB("olive-profile-photo", 1, {
    upgrade(db) {
      db.createObjectStore("keys");
      db.createObjectStore("photos");
    },
  });

// The key cannot be exported, so the saved bytes are unreadable outside this browser.
async function photoKey(): Promise<CryptoKey> {
  const db = await open();
  const saved: CryptoKey | undefined = await db.get("keys", "photo");
  if (saved) return saved;
  const key = await crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]);
  await db.put("keys", key, "photo");
  return key;
}

export async function savePhoto(uid: string, photo: ArrayBuffer): Promise<void> {
  const key = await photoKey();
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const data = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, photo);
  await (await open()).put("photos", { iv, data } satisfies SavedPhoto, uid);
  announceChange();
}

/** Returns the saved picture as an image address, or null when initials should show. */
export async function readPhoto(uid: string): Promise<string | null> {
  const saved: SavedPhoto | undefined = await (await open()).get("photos", uid);
  if (!saved) return null;
  const plain = await crypto.subtle.decrypt({ name: "AES-GCM", iv: saved.iv }, await photoKey(), saved.data);
  let binary = "";
  for (const byte of new Uint8Array(plain)) binary += String.fromCharCode(byte);
  return `data:image/jpeg;base64,${btoa(binary)}`;
}

export async function removePhoto(uid: string): Promise<void> {
  await (await open()).delete("photos", uid);
  announceChange();
}

/** Crops to a small square and re-encodes in memory, which drops location and camera metadata. */
export async function preparePhoto(file: File): Promise<ArrayBuffer> {
  const image = await createImageBitmap(file);
  const side = Math.min(image.width, image.height);
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = PHOTO_SIDE;
  canvas.getContext("2d")!.drawImage(
    image,
    (image.width - side) / 2, (image.height - side) / 2, side, side,
    0, 0, PHOTO_SIDE, PHOTO_SIDE,
  );
  image.close();
  const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, "image/jpeg", 0.85));
  if (!blob) throw new Error("Could not prepare the picture.");
  return blob.arrayBuffer();
}
