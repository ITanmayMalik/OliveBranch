// Chats: opens one decrypted file at a time and forgets it when the chat or page closes.
import { useCallback, useEffect, useRef, useState } from "react";
import { openBrowserDocument, type BrowserDocument } from "../../services/MediaService";

/** @param scope The account and chat the file belongs to. A change closes the file. */
export function useDecryptedFile(scope: string) {
  const turn = useRef(0);
  const heldUrl = useRef("");
  const [file, setFile] = useState<{ document: BrowserDocument; url: string } | null>(null);
  const close = useCallback(() => {
    turn.current++;
    if (heldUrl.current) URL.revokeObjectURL(heldUrl.current);
    heldUrl.current = "";
    setFile(null);
  }, []);
  useEffect(() => close, [scope, close]);
  const open = useCallback(async (load: () => Promise<BrowserDocument>) => {
    close();
    const opened = turn.current;
    try {
      const document = await load();
      if (opened !== turn.current) return;
      const url = await openBrowserDocument(document);
      // Decryption can finish after Quick Exit, so a late file is dropped at once.
      if (opened !== turn.current) {
        URL.revokeObjectURL(url);
        return;
      }
      heldUrl.current = url;
      setFile({ document, url });
    } catch (error) {
      if (opened === turn.current) throw error;
    }
  }, [close]);
  return { file, open, close };
}
