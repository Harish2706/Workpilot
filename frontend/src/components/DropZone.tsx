import { useEffect, useRef, useState, type DragEvent } from 'react';
import { formatBytes } from '../api/client';
import { downloadFile } from '../api/files';
import type { UploadedFileDto } from '../types';

interface DropZoneProps {
  files: UploadedFileDto[];
  uploading: boolean;
  onUpload: (selected: File[]) => Promise<void>;
  onRemove: (id: number) => Promise<void>;
  onReorder?: (orderedIds: number[]) => void;
  selectedIds?: number[];
  onToggleSelect?: (id: number) => void;
  error?: string | null;
}

const ACCEPTED_EXTENSIONS = new Set([
  'pdf',
  'docx',
  'doc',
  'xlsx',
  'xls',
  'pptx',
  'ppt',
  'csv',
  'tsv',
  'png',
  'jpg',
  'jpeg',
  'webp',
  'txt',
  'md',
  'json',
  'zip',
]);
const ACCEPT_ATTR = Array.from(ACCEPTED_EXTENSIONS)
  .map((ext) => `.${ext}`)
  .join(',');
const MAX_FILE_BYTES = 25 * 1024 * 1024;
const MAX_FILES_PER_DROP = 10;
const ACCEPTED_HINT = 'PDF · Word · Excel · PPT · CSV · Images · TXT/MD/JSON · ZIP (max 25 MB)';

function fileBadge(ext: string): { label: string; color: string; icon: string } {
  const lower = ext.toLowerCase();
  if (lower === 'pdf') return { label: 'PDF', color: 'bg-[#ff8d63]', icon: '📄' };
  if (lower === 'docx' || lower === 'doc') return { label: 'WORD', color: 'bg-[#c4adff]', icon: '📝' };
  if (lower === 'xlsx' || lower === 'xls' || lower === 'csv' || lower === 'tsv') {
    return { label: lower === 'csv' || lower === 'tsv' ? lower.toUpperCase() : 'EXCEL', color: 'bg-[#ceff75]', icon: '📊' };
  }
  if (lower === 'pptx' || lower === 'ppt') return { label: 'PPT', color: 'bg-[#ffdf38]', icon: '📽' };
  if (['png', 'jpg', 'jpeg', 'webp'].includes(lower)) return { label: 'IMG', color: 'bg-[#c4adff]', icon: '🖼' };
  if (lower === 'zip') return { label: 'ZIP', color: 'bg-neutral-200', icon: '🗜' };
  if (lower === 'json') return { label: 'JSON', color: 'bg-[#ffdf38]', icon: '🧾' };
  return { label: 'TEXT', color: 'bg-[#ffdf38]', icon: '📃' };
}

function getExtension(name: string): string {
  const dot = name.lastIndexOf('.');
  return dot >= 0 && dot < name.length - 1 ? name.slice(dot + 1).toLowerCase() : '';
}

function validateDroppedFiles(list: File[]): { valid: File[]; warning: string | null } {
  if (list.length === 0) {
    return { valid: [], warning: 'No readable files were detected in that drop.' };
  }
  const valid: File[] = [];
  const rejected: string[] = [];

  for (const file of list) {
    const ext = getExtension(file.name);
    if (!ACCEPTED_EXTENSIONS.has(ext)) {
      rejected.push(`${file.name} (unsupported .${ext || 'unknown'})`);
      continue;
    }
    if (file.size === 0) {
      rejected.push(`${file.name} (empty file)`);
      continue;
    }
    if (file.size > MAX_FILE_BYTES) {
      rejected.push(`${file.name} (exceeds 25 MB)`);
      continue;
    }
    valid.push(file);
  }

  let warning: string | null = null;
  if (valid.length > MAX_FILES_PER_DROP) {
    warning = `Only the first ${MAX_FILES_PER_DROP} files were kept (max ${MAX_FILES_PER_DROP} per upload).`;
    valid.length = MAX_FILES_PER_DROP;
  }
  if (rejected.length > 0) {
    const reason = `Skipped: ${rejected.join(', ')}.`;
    warning = warning ? `${warning} ${reason}` : reason;
  }
  return { valid, warning };
}

export function DropZone({
  files,
  uploading,
  onUpload,
  onRemove,
  onReorder,
  selectedIds,
  onToggleSelect,
  error,
}: DropZoneProps) {
  const inputRef = useRef<HTMLInputElement>(null);
  const dragDepthRef = useRef(0);
  const [dragging, setDragging] = useState(false);
  const [draggedFileId, setDraggedFileId] = useState<number | null>(null);
  const [localWarning, setLocalWarning] = useState<string | null>(null);

  useEffect(() => {
    const prevent = (event: globalThis.DragEvent) => {
      event.preventDefault();
    };
    window.addEventListener('dragover', prevent);
    window.addEventListener('drop', prevent);
    return () => {
      window.removeEventListener('dragover', prevent);
      window.removeEventListener('drop', prevent);
    };
  }, []);

  function processFiles(rawFiles: File[]) {
    setLocalWarning(null);
    const { valid, warning } = validateDroppedFiles(rawFiles);
    if (warning) setLocalWarning(warning);
    if (valid.length > 0) void onUpload(valid);
  }

  function handleDrop(event: DragEvent<HTMLDivElement>) {
    event.preventDefault();
    event.stopPropagation();
    dragDepthRef.current = 0;
    setDragging(false);
    if (uploading || draggedFileId !== null) return;
    processFiles(Array.from(event.dataTransfer.files));
  }

  function moveFile(fromId: number, toId: number) {
    if (!onReorder || fromId === toId) return;
    const order = files.map((f) => f.id);
    const fromIdx = order.indexOf(fromId);
    const toIdx = order.indexOf(toId);
    if (fromIdx < 0 || toIdx < 0) return;
    order.splice(fromIdx, 1);
    order.splice(toIdx, 0, fromId);
    onReorder(order);
  }

  function nudgeFile(index: number, delta: number) {
    if (!onReorder) return;
    const target = index + delta;
    if (target < 0 || target >= files.length) return;
    const order = files.map((f) => f.id);
    const [moved] = order.splice(index, 1);
    order.splice(target, 0, moved);
    onReorder(order);
  }

  return (
    <div className="space-y-3">
      <div
        role="button"
        tabIndex={0}
        aria-label="Drop files here or press Enter to browse"
        onClick={() => {
          if (!uploading) inputRef.current?.click();
        }}
        onKeyDown={(e) => {
          if (!uploading && (e.key === 'Enter' || e.key === ' ')) {
            e.preventDefault();
            inputRef.current?.click();
          }
        }}
        onDragEnter={(e) => {
          e.preventDefault();
          e.stopPropagation();
          if (draggedFileId !== null) return;
          dragDepthRef.current += 1;
          setDragging(true);
        }}
        onDragOver={(e) => {
          e.preventDefault();
          e.stopPropagation();
          if (draggedFileId !== null) return;
          if (e.dataTransfer) e.dataTransfer.dropEffect = uploading ? 'none' : 'copy';
          if (!dragging) setDragging(true);
        }}
        onDragLeave={(e) => {
          e.preventDefault();
          e.stopPropagation();
          if (draggedFileId !== null) return;
          dragDepthRef.current = Math.max(0, dragDepthRef.current - 1);
          if (dragDepthRef.current === 0) setDragging(false);
        }}
        onDrop={handleDrop}
        className={`wp-drop-hero flex w-full cursor-pointer flex-col items-center px-5 py-6 text-center sm:px-7 sm:py-7 ${
          dragging ? 'wp-drop-hero-active' : ''
        } ${uploading ? 'cursor-wait opacity-85' : ''}`}
      >
        <input
          ref={inputRef}
          type="file"
          multiple
          accept={ACCEPT_ATTR}
          className="hidden"
          onChange={(e) => {
            const list = e.target.files ? Array.from(e.target.files) : [];
            if (list.length > 0) processFiles(list);
            e.target.value = '';
          }}
        />

        <div
          aria-hidden="true"
          className="wp-drop-icon pointer-events-none mb-3 grid h-12 w-12 place-items-center rounded-2xl text-lg"
        >
          ↑
        </div>

        <p className="pointer-events-none text-lg font-bold tracking-tight text-[var(--wp-text)]">
          {uploading
            ? 'Uploading & validating…'
            : dragging
              ? 'Release to upload files'
              : 'Drop your files here'}
        </p>
        <p className="pointer-events-none mt-1 max-w-sm text-[11px] text-[var(--wp-text-muted)]">
          {ACCEPTED_HINT}
        </p>

        <div className="mt-4 flex flex-wrap items-center justify-center gap-2.5">
          <button
            type="button"
            disabled={uploading}
            onClick={(e) => {
              e.stopPropagation();
              inputRef.current?.click();
            }}
            className="wp-btn wp-btn-primary"
          >
            {uploading ? 'Checking headers…' : 'Choose files'}
          </button>
          <span className="pointer-events-none hidden items-center gap-1 text-xs text-[var(--wp-text-muted)] sm:flex">
            <span>or paste</span>
            <kbd className="wp-kbd">Ctrl</kbd>
            <kbd className="wp-kbd">V</kbd>
          </span>
        </div>

        <p className="pointer-events-none mt-3 inline-flex items-center gap-1.5 text-[11px] text-[var(--wp-text-muted)]">
          <span aria-hidden="true" className="h-1.5 w-1.5 rounded-full bg-[#10B981]" />
          <span>Auto-cleaned · Zero login</span>
        </p>
      </div>

      {localWarning && (
        <div
          role="alert"
          className="font-mono-wp border-2 border-[#171717] bg-[#ffdf38] px-3 py-2 text-xs font-bold text-[#171717]"
        >
          {localWarning}
        </div>
      )}

      {error && (
        <div
          role="alert"
          className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold text-[#171717]"
        >
          {error}
        </div>
      )}

      {files.length > 0 && (
        <div className="space-y-1.5">
          {onReorder && files.length > 1 && (
            <p className="font-mono-wp text-[10px] font-bold uppercase text-neutral-700">
              Drag ⋮⋮ (or use ↑↓) to set merge order
            </p>
          )}
          <ul className="space-y-2">
            {files.map((file, idx) => {
              const isSelected = selectedIds ? selectedIds.includes(file.id) : true;
              const badge = fileBadge(file.fileExtension);
              const metaParts: string[] = [formatBytes(file.sizeBytes)];
              if (typeof file.metadata?.pageCount === 'number') metaParts.push(`${file.metadata.pageCount}p`);
              if (typeof file.metadata?.slideCount === 'number') metaParts.push(`${file.metadata.slideCount} slides`);
              if (typeof file.metadata?.sheetCount === 'number') metaParts.push(`${file.metadata.sheetCount} sheets`);
              if (typeof file.metadata?.entryCount === 'number') metaParts.push(`${file.metadata.entryCount} entries`);
              if (typeof file.metadata?.width === 'number' && typeof file.metadata?.height === 'number') {
                metaParts.push(`${file.metadata.width}×${file.metadata.height}`);
              }

              return (
                <li
                  key={file.id}
                  draggable={Boolean(onReorder && files.length > 1)}
                  onDragStart={() => setDraggedFileId(file.id)}
                  onDragOver={(e) => {
                    if (draggedFileId !== null) e.preventDefault();
                  }}
                  onDrop={(e) => {
                    if (draggedFileId !== null) {
                      e.preventDefault();
                      e.stopPropagation();
                      moveFile(draggedFileId, file.id);
                      setDraggedFileId(null);
                    }
                  }}
                  onDragEnd={() => setDraggedFileId(null)}
                  className={`flex flex-wrap items-center justify-between gap-2 border-2 border-[#171717] px-3 py-2 ${
                    draggedFileId === file.id
                      ? 'bg-[#ffdf38] opacity-80'
                      : isSelected
                        ? 'bg-white'
                        : 'bg-neutral-100 opacity-70'
                  }`}
                  style={{ boxShadow: '3px 3px 0 #171717' }}
                >
                  <div className="flex min-w-0 flex-1 items-center gap-2.5">
                    {onReorder && files.length > 1 && (
                      <span
                        title="Drag to reorder"
                        aria-hidden="true"
                        className="cursor-grab select-none font-mono-wp text-sm font-bold text-neutral-500 active:cursor-grabbing"
                      >
                        ⋮⋮
                      </span>
                    )}
                    {onToggleSelect && (
                      <input
                        type="checkbox"
                        checked={isSelected}
                        onChange={() => onToggleSelect(file.id)}
                        aria-label={`Select ${file.originalName}`}
                        className="h-4 w-4 accent-[#171717]"
                      />
                    )}
                    <span aria-hidden="true" className="text-base leading-none">
                      {badge.icon}
                    </span>
                    <span
                      className={`font-mono-wp border-2 border-[#171717] px-1.5 py-0.5 text-[10px] font-bold uppercase ${badge.color}`}
                    >
                      {badge.label}
                    </span>
                    <div className="min-w-0 flex-1">
                      <p className="truncate text-sm font-bold">{file.originalName}</p>
                      <p className="font-mono-wp text-[11px] text-neutral-600">
                        {metaParts.join(' · ')}
                      </p>
                    </div>
                  </div>
                  <div className="flex items-center gap-1">
                    {onReorder && files.length > 1 && (
                      <>
                        <button
                          type="button"
                          disabled={idx === 0}
                          aria-label={`Move ${file.originalName} up`}
                          onClick={() => nudgeFile(idx, -1)}
                          className="font-mono-wp border-2 border-[#171717] bg-white px-1.5 py-0.5 text-[11px] font-bold hover:bg-[#ceff75] disabled:opacity-35"
                        >
                          ↑
                        </button>
                        <button
                          type="button"
                          disabled={idx === files.length - 1}
                          aria-label={`Move ${file.originalName} down`}
                          onClick={() => nudgeFile(idx, 1)}
                          className="font-mono-wp border-2 border-[#171717] bg-white px-1.5 py-0.5 text-[11px] font-bold hover:bg-[#ceff75] disabled:opacity-35"
                        >
                          ↓
                        </button>
                      </>
                    )}
                    <button
                      type="button"
                      title={`Download ${file.originalName}`}
                      aria-label={`Download ${file.originalName}`}
                      onClick={() => void downloadFile(file.id, file.originalName)}
                      className="font-mono-wp border-2 border-[#171717] bg-white px-2 py-0.5 text-xs font-bold hover:bg-[#ceff75]"
                    >
                      ↓
                    </button>
                    <button
                      type="button"
                      aria-label={`Remove ${file.originalName}`}
                      onClick={() => void onRemove(file.id)}
                      className="font-mono-wp border-2 border-[#171717] bg-white px-2 py-0.5 text-xs font-bold hover:bg-[#ff8d63]"
                    >
                      ×
                    </button>
                  </div>
                </li>
              );
            })}
          </ul>
        </div>
      )}
    </div>
  );
}
