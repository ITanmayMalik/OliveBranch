// All safe-app roles: opens the safe-app entry page from a private link.
import { useState } from "react";
import { Copy, Check, ArrowRight, LogOut } from "lucide-react";
import { ThemePullChain } from "../../../components/AppearanceSettings";
import { Button, Logo, Branch } from "../../../components/SharedComponents";
import { useSession } from "../../../session/SessionProvider";
export default function EntryLink() {
  const session = useSession();
  const [copied, setCopied] = useState(false);
  const [copyError, setCopyError] = useState(false);
  return (
    <div className="access-page access-page-link">
      <header className="access-header" data-settings-header="true">
        <Logo small />
        <div className="access-header-actions">
          <Button variant="exit floating-quick-exit" onClick={session.quickExit}>
            <LogOut size={17} aria-hidden="true" /> Quick Exit
          </Button>
        </div>
        <ThemePullChain />
      </header>
      <main id="main" className="link-page">
      <div className="panel personal-link-panel">
        <Branch />
        <h1>Your own doorway.</h1>
        <p>
          Keep it somewhere you trust. It still asks for your sign-in or PIN.
        </p>
        <label className="field">
          <span>Your personal link</span>
          <input
            value={session.personalLink}
            readOnly
            onFocus={(e) => e.target.select()}
            aria-label="Your personal entry link"
          />
        </label>
        <div className="link-actions">
          <Button
            variant="outline"
            onClick={() =>
              void navigator.clipboard
                .writeText(session.personalLink)
                .then(() => setCopied(true))
                .catch(() => setCopyError(true))
            }
          >
            {copied ? <Check size={17} /> : <Copy size={17} />}{" "}
            {copied ? "Copied" : "Copy link"}
          </Button>
          <a className="button" href={session.personalLink}>
            Open my personal link <ArrowRight size={17} />
          </a>
        </div>
        {copyError && <p role="status">Select and copy the link above.</p>}
        <p className="help-note">
          A new link replaces this one. History, bookmarks or anyone using your
          device may show you visited.
        </p>
        <Button variant="quiet" onClick={session.quickExit}>
          Continue to my cover <ArrowRight size={17} />
        </Button>
      </div>
      </main>
    </div>
  );
}
