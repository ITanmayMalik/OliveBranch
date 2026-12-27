// Public visitors: download the signed Android release or install the iOS web app.
import {
  ArrowLeft, ArrowUpRight, Download, Globe, PlusSquare, Share, Smartphone,
} from "lucide-react";
import { Logo, External } from "../components/SharedComponents";
import { ThemePullChain } from "../components/AppearanceSettings";
import { siteHref } from "../sites/SiteRouting";
import config from "../../site.config.json";
import { GoldCard } from "../users/shared/safe_app/GoldCard";
import { ShapeMark } from "../users/shared/safe_app/ShapeMark";
import { DownloadInvite } from "./DownloadInvite";

const androidDownload = "/download/android";

export default function DownloadPage() {
  return (
    <div className="access-page get-page">
      <header className="access-header" data-settings-header="true">
        <Logo small />
        <div className="access-header-actions">
          <a className="text-link" href={siteHref("/account/sign-in")}>
            Sign in <ArrowUpRight size={16} aria-hidden="true" />
          </a>
        </div>
        <ThemePullChain />
      </header>
      <main className="get-main" id="main">
        <a className="text-link" href={siteHref("/")}>
          <ArrowLeft size={16} aria-hidden="true" /> Back to Little Grove
        </a>
        <GoldCard className="get-hero">
          <h1>Get Olive Branch</h1>
          <p>On Android, iPhone, iPad or in your browser.</p>
          <div className="get-hero-actions">
            <a className="button" href={androidDownload}>
              <Download size={18} aria-hidden="true" /> Download signed APK
            </a>
            <a className="button outline" href={new URL("/account/sign-in", config.publicOrigin).href}>
              Open the web app <ArrowUpRight size={18} aria-hidden="true" />
            </a>
          </div>
        </GoldCard>
        <DownloadInvite />
        <div className="get-cards">
          <section className="get-card" aria-labelledby="android-install">
            <ShapeMark tint="mint" size="md" solid><Download aria-hidden="true" /></ShapeMark>
            <h2 id="android-install">Android</h2>
            <p>Open the download to install it. Android may ask you to allow installs from your browser.</p>
            <a className="get-qr" href={androidDownload} aria-label="Download signed Android APK">
              <img src="/android-download-qr.svg?v=direct-apk-v2" width={128} height={128}
                loading="lazy" decoding="async"
                alt="QR code for the latest signed Android app" />
            </a>
            <p className="get-note">On another device? Scan this with your Android phone.</p>
          </section>
          <section className="get-card" aria-labelledby="ios-install">
            <ShapeMark tint="lilac" size="md" solid><Smartphone aria-hidden="true" /></ShapeMark>
            <h2 id="ios-install">iPhone and iPad</h2>
            <ol className="get-steps">
              <li><Globe size={20} aria-hidden="true" /><h3>Open <a href={siteHref("/")}>Little Grove</a> in Safari</h3></li>
              <li><Share size={20} aria-hidden="true" /><h3>Tap Share</h3></li>
              <li><PlusSquare size={20} aria-hidden="true" /><div><h3>Choose Add to Home Screen</h3><p>Turn on “Open as Web App” if offered, then tap Add.</p></div></li>
            </ol>
            <External href="https://support.apple.com/guide/iphone/turn-a-website-into-an-app-iphea86e5236/ios">
              Apple’s installation guide
            </External>
          </section>
          <section className="get-card" aria-labelledby="browser-install">
            <ShapeMark tint="sky" size="md" solid><Globe aria-hidden="true" /></ShapeMark>
            <h2 id="browser-install">Use Olive Branch in your browser</h2>
            <p>Nothing to install. Your browser PIN unlocks it.</p>
            <a className="button outline" href={siteHref("/account/create")}>Create an account</a>
          </section>
        </div>
      </main>
    </div>
  );
}
