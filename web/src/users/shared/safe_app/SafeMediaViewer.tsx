// Previews decrypted files inside Olive Branch. Audio playback is available in chats.
import { useEffect, useState } from "react";
import { Maximize, ZoomIn, ZoomOut } from "lucide-react";
import { Button, Modal } from "../../../components/SharedComponents";
import type { BrowserDocument } from "../../../services/MediaService";

const maxZoom = 5;

function ImagePreview({ url, name }: { url: string; name: string }) {
  const [zoom, setZoom] = useState(1);
  const size = `${zoom * 100}%`;
  return (
    <>
      <div className="media-stage" tabIndex={0} role="group" aria-label="Picture. Scroll to move around when zoomed in.">
        <img src={url} alt={name} style={{ width: size, height: size }} />
      </div>
      <div className="media-zoom" role="group" aria-label="Zoom">
        <button type="button" className="icon-button" aria-label="Zoom out" disabled={zoom <= 1}
          onClick={() => setZoom((value) => Math.max(1, value - 0.5))}><ZoomOut size={20} aria-hidden="true" /></button>
        <span role="status">{Math.round(zoom * 100)}%</span>
        <button type="button" className="icon-button" aria-label="Zoom in" disabled={zoom >= maxZoom}
          onClick={() => setZoom((value) => Math.min(maxZoom, value + 0.5))}><ZoomIn size={20} aria-hidden="true" /></button>
        <button type="button" className="icon-button" aria-label="Fit to screen" disabled={zoom === 1}
          onClick={() => setZoom(1)}><Maximize size={20} aria-hidden="true" /></button>
      </div>
    </>
  );
}

function TextPreview({ url }: { url: string }) {
  const [text, setText] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    const request = new AbortController();
    void fetch(url, { signal: request.signal })
      .then((response) => {
        if (!response.ok) throw new Error("Unable to read decrypted text");
        return response.text();
      })
      .then((value) => { if (!request.signal.aborted) setText(value); })
      .catch(() => { if (!request.signal.aborted) setFailed(true); });
    return () => request.abort();
  }, [url]);
  if (failed) return <p role="alert">Unable to preview this text file.</p>;
  return text === null ? <p role="status">Loading preview…</p> : <pre>{text}</pre>;
}

export function SafeMediaViewer({
  document,
  url,
  onClose,
  allowAudioPlayback = false,
}: {
  document: BrowserDocument;
  url: string;
  onClose: () => void;
  allowAudioPlayback?: boolean;
}) {
  const mimeType = document.mimeType.toLowerCase().split(";", 1)[0].trim();
  const previewText = mimeType.startsWith("text/") && document.ciphertextSize <= 1024 * 1024;
  return (
    <Modal title={document.name} wide onClose={onClose}>
      <div className="safe-document-viewer">
        {mimeType.startsWith("image/") ? (
          <ImagePreview key={url} url={url} name={document.name} />
        ) : mimeType.startsWith("video/") ? (
          <video src={url} controls aria-label={document.name} />
        ) : allowAudioPlayback && mimeType.startsWith("audio/") ? (
          <audio src={url} controls aria-label={document.name} />
        ) : mimeType === "application/pdf" ? (
          <iframe src={url} title={document.name} />
        ) : previewText ? (
          <TextPreview key={url} url={url} />
        ) : (
          <div className="panel">
            <p>This file cannot be previewed in the browser.</p>
            <a className="button" href={url} download={document.name}>
              Download decrypted file
            </a>
          </div>
        )}
      </div>
    </Modal>
  );
}
