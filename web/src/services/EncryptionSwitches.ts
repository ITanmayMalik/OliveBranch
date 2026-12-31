// Which parts of the encryption rollout (issue #32) the server has switched on.
import { firebase } from "./AccountService";
import type { EncryptionSwitches } from "./ProfilePrivacy";

/** Null when the server cannot be asked. Writers then keep whatever form the data already has. */
export async function encryptionSwitches(): Promise<EncryptionSwitches | null> {
  try {
    const { functions } = await firebase();
    const { httpsCallable } = await import("firebase/functions");
    const data = (await httpsCallable(functions, "encryptionSwitches")({})).data as Partial<EncryptionSwitches>;
    return {
      encryptProfiles: data.encryptProfiles === true,
      encryptPlans: data.encryptPlans === true,
      cleanupReadable: data.cleanupReadable === true,
      refuseReadable: data.refuseReadable === true,
      now: typeof data.now === "number" ? data.now : Date.now(),
    };
  } catch {
    return null;
  }
}
