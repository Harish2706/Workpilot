import { useState } from 'react';
import { downloadArtifact, shareArtifactAsDrop } from '../api/artifacts';
import { formatBytes } from '../api/client';
import type { ArtifactDto, CreateDropResponse } from '../types';

interface ArtifactCardProps {
  artifact: ArtifactDto;
  onChain?: (artifact: ArtifactDto) => Promise<void>;
}

function shortType(mime: string, fileName: string): string {
  const dot = fileName.lastIndexOf('.');
  if (dot >= 0 && dot < fileName.length - 1) return fileName.slice(dot + 1).toUpperCase();
  return mime.split('/')[1]?.toUpperCase() ?? 'FILE';
}

export function ArtifactCard({ artifact, onChain }: ArtifactCardProps) {
  const [downloading, setDownloading] = useState(false);
  const [chaining, setChaining] = useState(false);
  const [sharing, setSharing] = useState(false);
  const [sharedDrop, setSharedDrop] = useState<CreateDropResponse | null>(null);
  const [copiedKey, setCopiedKey] = useState<'code' | 'link' | null>(null);
  const [error, setError] = useState<string | null>(null);

  const details: string[] = [shortType(artifact.mimeType, artifact.fileName), formatBytes(artifact.sizeBytes)];
  if (typeof artifact.validation?.pageCount === 'number') details.push(`${artifact.validation.pageCount} pages`);
  if (typeof artifact.validation?.verifiedRowCount === 'number') details.push(`${artifact.validation.verifiedRowCount} rows`);
  if (typeof artifact.validation?.verifiedEntryCount === 'number') details.push(`${artifact.validation.verifiedEntryCount} files`);
  if (typeof artifact.validation?.engine === 'string') details.push(`engine: ${artifact.validation.engine}`);

  const canQuickShare = artifact.sizeBytes <= 5 * 1024 * 1024;

  async function handleDownload() {
    setError(null);
    setDownloading(true);
    try {
      await downloadArtifact(artifact.id, artifact.fileName);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Download failed');
    } finally {
      setDownloading(false);
    }
  }

  async function handleChain() {
    if (!onChain) return;
    setError(null);
    setChaining(true);
    try {
      await onChain(artifact);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not load output for next step');
    } finally {
      setChaining(false);
    }
  }

  async function handleShareCode() {
    setError(null);
    setSharing(true);
    try {
      const created = await shareArtifactAsDrop(artifact.id, { ttl: '24h' });
      setSharedDrop(created);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not create share code');
    } finally {
      setSharing(false);
    }
  }

  async function copyValue(key: 'code' | 'link', value: string) {
    try {
      await navigator.clipboard.writeText(value);
      setCopiedKey(key);
      window.setTimeout(() => setCopiedKey((prev) => (prev === key ? null : prev)), 1600);
    } catch {
      // Clipboard unavailable in restricted contexts
    }
  }

  return (
    <div
      className="space-y-2.5 border-2 border-[#171717] bg-white px-3.5 py-3"
      style={{ boxShadow: '3px 3px 0 #171717' }}
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2">
            <span className="truncate text-sm font-bold">{artifact.fileName}</span>
            {artifact.isFinal && (
              <span className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-1.5 py-0.5 text-[10px] font-bold uppercase">
                Final
              </span>
            )}
            <span
              className={`font-mono-wp border-2 border-[#171717] px-1.5 py-0.5 text-[10px] font-bold uppercase ${
                artifact.validationStatus === 'PASSED' ? 'bg-[#ceff75]' : 'bg-[#ff8d63]'
              }`}
            >
              {artifact.validationStatus}
            </span>
          </div>
          <p className="font-mono-wp mt-1 text-[11px] text-neutral-600">{details.join(' · ')}</p>
          {error && <p className="font-mono-wp mt-1 text-[11px] font-bold text-red-700">{error}</p>}
        </div>

        <div className="flex flex-wrap gap-2">
          {canQuickShare && !sharedDrop && (
            <button
              type="button"
              disabled={sharing}
              onClick={() => void handleShareCode()}
              className="wp-btn wp-btn-lime"
              title="Generate an instant Quick Drop code to send this output to another device without re-uploading"
            >
              {sharing ? 'Generating…' : 'Share Code'}
            </button>
          )}
          {onChain && (
            <button
              type="button"
              disabled={chaining}
              onClick={() => void handleChain()}
              className="wp-btn wp-btn-secondary"
            >
              {chaining ? 'Adding…' : 'Chain Next'}
            </button>
          )}
          <button
            type="button"
            disabled={downloading}
            onClick={() => void handleDownload()}
            className="wp-btn wp-btn-primary"
          >
            {downloading ? 'Saving…' : 'Download'}
          </button>
        </div>
      </div>

      {sharedDrop && (
        <div className="flex flex-wrap items-center justify-between gap-2 border-2 border-[#171717] bg-[#ceff75] px-3 py-2">
          <div className="flex flex-wrap items-center gap-2">
            <span className="font-mono-wp text-[10px] font-bold uppercase">Quick Drop Ready</span>
            <span className="font-mono-wp border-2 border-[#171717] bg-white px-2 py-0.5 text-sm font-bold tracking-widest">
              {sharedDrop.code}
            </span>
            <span className="font-mono-wp text-[10px] text-neutral-800">24h auto-delete</span>
          </div>
          <div className="flex gap-1.5">
            <button
              type="button"
              onClick={() => void copyValue('code', sharedDrop.code)}
              className="font-mono-wp border-2 border-[#171717] bg-white px-2 py-1 text-[10px] font-bold uppercase hover:bg-[#ffdf38]"
            >
              {copiedKey === 'code' ? 'Copied!' : 'Copy Code'}
            </button>
            <button
              type="button"
              onClick={() => void copyValue('link', `${window.location.origin}${sharedDrop.sharePath}`)}
              className="font-mono-wp border-2 border-[#171717] bg-white px-2 py-1 text-[10px] font-bold uppercase hover:bg-[#ffdf38]"
            >
              {copiedKey === 'link' ? 'Copied!' : 'Copy Link'}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
