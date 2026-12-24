import { useEffect, useRef, useState } from 'react';
import { Document, HeadingLevel, Packer, Paragraph, TextRun } from 'docx';
import * as pdfjsLib from 'pdfjs-dist';
import pdfjsWorker from 'pdfjs-dist/build/pdf.worker.min.mjs?url';
import { downloadArtifact } from '../api/artifacts';
import { uploadFiles } from '../api/files';
import { getWorkflowStatus, runManualTool } from '../api/workflows';

pdfjsLib.GlobalWorkerOptions.workerSrc = pdfjsWorker;

function downloadBlob(blob: Blob, name: string) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  document.body.appendChild(a);
  a.click();
  a.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function escapeHtml(text: string): string {
  return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

function htmlToDocxParagraphs(root: HTMLElement): Paragraph[] {
  const out: Paragraph[] = [];

  const collectRuns = (el: Node, bold = false, italics = false, underline = false): TextRun[] => {
    const runs: TextRun[] = [];
    for (const child of Array.from(el.childNodes)) {
      if (child.nodeType === Node.TEXT_NODE) {
        const txt = child.textContent ?? '';
        if (txt.length > 0) {
          runs.push(
            new TextRun({
              text: txt,
              bold,
              italics,
              underline: underline ? {} : undefined,
            }),
          );
        }
      } else if (child instanceof HTMLElement) {
        const t = child.tagName.toLowerCase();
        if (t === 'br') {
          runs.push(new TextRun({ text: '', break: 1 }));
        } else {
          runs.push(
            ...collectRuns(
              child,
              bold || t === 'b' || t === 'strong',
              italics || t === 'i' || t === 'em',
              underline || t === 'u',
            ),
          );
        }
      }
    }
    return runs;
  };

  const walk = (el: HTMLElement) => {
    for (const node of Array.from(el.childNodes)) {
      if (node.nodeType === Node.TEXT_NODE) {
        const t = node.textContent?.trim();
        if (t) out.push(new Paragraph({ children: [new TextRun(t)] }));
        continue;
      }
      if (!(node instanceof HTMLElement)) continue;
      const tag = node.tagName.toLowerCase();
      if (tag === 'h1') {
        out.push(new Paragraph({ text: node.innerText?.trim() ?? '', heading: HeadingLevel.HEADING_1 }));
      } else if (tag === 'h2') {
        out.push(new Paragraph({ text: node.innerText?.trim() ?? '', heading: HeadingLevel.HEADING_2 }));
      } else if (tag === 'h3') {
        out.push(new Paragraph({ text: node.innerText?.trim() ?? '', heading: HeadingLevel.HEADING_3 }));
      } else if (tag === 'ul' || tag === 'ol') {
        for (const li of Array.from(node.querySelectorAll('li'))) {
          out.push(
            new Paragraph({
              children: collectRuns(li),
              bullet: tag === 'ul' ? { level: 0 } : undefined,
            }),
          );
        }
      } else if (tag === 'p' || tag === 'div' || tag === 'blockquote') {
        const runs = collectRuns(node);
        out.push(new Paragraph({ children: runs.length > 0 ? runs : [new TextRun('')] }));
      } else if (tag === 'tr') {
        const cells = Array.from(node.querySelectorAll('th,td'))
          .map((c) => (c as HTMLElement).innerText?.trim() ?? '')
          .join(' | ');
        if (cells) out.push(new Paragraph({ children: [new TextRun(cells)] }));
      } else {
        walk(node);
      }
    }
  };

  walk(root);
  return out.length > 0 ? out : [new Paragraph({ text: root.innerText ?? '' })];
}

export function DocxEditorModal() {
  const [docName, setDocName] = useState('edited-document');
  const [loadedFileName, setLoadedFileName] = useState<string | null>(null);
  const [sourceHtml, setSourceHtml] = useState<string | null>(null);
  const [loadVersion, setLoadVersion] = useState(0);
  const [busy, setBusy] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const editorRef = useRef<HTMLDivElement>(null);

  // Write loaded HTML directly into the uncontrolled contentEditable div (avoids React wiping innerHTML!)
  useEffect(() => {
    if (editorRef.current && sourceHtml !== null) {
      editorRef.current.innerHTML = sourceHtml;
    }
  }, [sourceHtml, loadVersion]);

  async function openSourceFile(file: File) {
    setError(null);
    setNotice(null);
    setBusy(`Opening ${file.name}…`);
    try {
      const base = file.name.replace(/\.[^.]+$/, '');
      setDocName(base || 'edited-document');
      const isDocx = /\.docx$/i.test(file.name);
      const isPdf = /\.pdf$/i.test(file.name) || file.type === 'application/pdf';

      let html = '';
      if (isDocx) {
        const mod = (await import('mammoth')) as {
          convertToHtml?: (input: { arrayBuffer: ArrayBuffer }) => Promise<{ value: string }>;
          default?: {
            convertToHtml?: (input: { arrayBuffer: ArrayBuffer }) => Promise<{ value: string }>;
          };
        };
        const convertToHtml = mod.convertToHtml ?? mod.default?.convertToHtml;
        if (!convertToHtml) {
          throw new Error('DOCX parser could not initialize.');
        }
        const buf = await file.arrayBuffer();
        const res = await convertToHtml({ arrayBuffer: buf });
        html = res.value?.trim() || '<p>Document opened, but contained no readable text.</p>';
        setNotice(`Opened "${file.name}" — ready to edit.`);
      } else if (isPdf) {
        const raw = new Uint8Array(await file.arrayBuffer());
        const pdf = await pdfjsLib.getDocument({ data: raw.slice() }).promise;
        const blocks: string[] = [];
        let foundChars = 0;

        for (let p = 1; p <= pdf.numPages; p++) {
          const page = await pdf.getPage(p);
          const content = await page.getTextContent();
          const lines = new Map<number, { x: number; text: string }[]>();

          for (const item of content.items) {
            if (!('str' in item)) continue;
            const str = item.str;
            if (!str || !str.trim()) continue;
            foundChars += str.trim().length;
            const tx = Array.isArray(item.transform) ? item.transform : [1, 0, 0, 1, 0, 0];
            const x = Number(tx[4] ?? 0);
            const yBucket = Math.round(Number(tx[5] ?? 0) / 8) * 8;
            const arr = lines.get(yBucket) ?? [];
            arr.push({ x, text: str });
            lines.set(yBucket, arr);
          }

          if (p > 1) {
            blocks.push('<p style="border-top:1px dashed #ccc;padding-top:8px;color:#777;font-size:11px;">Page ' + p + '</p>');
          }
          const ordered = Array.from(lines.entries()).sort((a, b) => b[0] - a[0]);
          for (const [, parts] of ordered) {
            const line = parts
              .sort((a, b) => a.x - b.x)
              .map((it) => it.text)
              .join(' ')
              .replace(/\s+/g, ' ')
              .trim();
            if (!line) continue;
            if (line.length < 72 && line === line.toUpperCase() && /[A-Z]/.test(line)) {
              blocks.push(`<h2>${escapeHtml(line)}</h2>`);
            } else {
              blocks.push(`<p>${escapeHtml(line)}</p>`);
            }
          }
        }

        if (foundChars === 0) {
          html =
            '<p><strong>No selectable text found.</strong> This PDF looks like a scanned image—try Tools → OCR Scan first.</p>';
          setNotice('Scanned PDF detected (no embedded text layer).');
        } else {
          html = blocks.join('');
          setNotice(`Extracted ${pdf.numPages} page${pdf.numPages === 1 ? '' : 's'} from "${file.name}".`);
        }
      } else {
        const txt = await file.text();
        html = txt
          .split(/\r?\n/)
          .map((l) => `<p>${escapeHtml(l) || '<br>'}</p>`)
          .join('');
        setNotice(`Opened "${file.name}" — ready to edit.`);
      }

      setLoadedFileName(file.name);
      setSourceHtml(html);
      setLoadVersion((v) => v + 1);
    } catch (err) {
      setError(
        err instanceof Error
          ? `Could not open "${file.name}": ${err.message}`
          : `Could not open "${file.name}". Ensure it is a valid, unencrypted file.`,
      );
    } finally {
      setBusy(null);
    }
  }

  async function buildDocxBlob(): Promise<Blob> {
    const el = editorRef.current;
    if (!el) throw new Error('Editor is empty');
    const doc = new Document({
      sections: [{ properties: {}, children: htmlToDocxParagraphs(el) }],
    });
    return Packer.toBlob(doc);
  }

  async function handleDownloadDocx() {
    setError(null);
    setBusy('Building .docx…');
    try {
      const blob = await buildDocxBlob();
      downloadBlob(blob, `${docName.trim() || 'document'}.docx`);
      setNotice('Downloaded Word document (.docx).');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Export failed.');
    } finally {
      setBusy(null);
    }
  }

  async function handleSaveToWorkspace() {
    setError(null);
    setBusy('Saving to workspace…');
    try {
      const blob = await buildDocxBlob();
      const file = new File([blob], `${docName.trim() || 'document'}.docx`, {
        type: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      });
      await uploadFiles([file]);
      setNotice(`Saved "${file.name}" to Workspace.`);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Save failed.');
    } finally {
      setBusy(null);
    }
  }

  async function handleExportPdf() {
    setError(null);
    setNotice(null);
    setBusy('Exporting PDF…');
    try {
      const blob = await buildDocxBlob();
      const file = new File([blob], `${docName.trim() || 'document'}.docx`, {
        type: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      });
      const [uploaded] = await uploadFiles([file]);
      const run = await runManualTool('document_to_pdf', [uploaded.id], {});
      let status = run;
      for (let i = 0; i < 20 && (status.status === 'QUEUED' || status.status === 'RUNNING'); i++) {
        await new Promise((r) => window.setTimeout(r, 1200));
        status = await getWorkflowStatus(run.workflowId);
      }
      if (status.status === 'COMPLETED' && status.artifacts.length > 0) {
        await downloadArtifact(status.artifacts[0].id, status.artifacts[0].fileName);
        setNotice(`Exported PDF: ${status.artifacts[0].fileName}`);
      } else {
        throw new Error(status.errorMessage || 'PDF conversion did not finish.');
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'PDF export failed. You can still download .docx.');
    } finally {
      setBusy(null);
    }
  }

  function exec(cmd: string, value?: string) {
    document.execCommand(cmd, false, value);
    editorRef.current?.focus();
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3 border-b-2 border-[#171717] pb-4">
        <div>
          <h2 className="text-xl font-bold">PDF / Word Editor</h2>
          <p className="mt-0.5 text-xs text-neutral-600">
            {loadedFileName
              ? `Editing: ${loadedFileName}`
              : 'Open a PDF, Word (.docx), or text file to edit and export as Word or PDF.'}
          </p>
        </div>
        <input
          type="file"
          accept=".pdf,.docx,.txt,.md,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
          onChange={(e) => {
            const f = e.target.files?.[0];
            if (f) void openSourceFile(f);
            e.target.value = '';
          }}
          className="wp-input w-auto max-w-xs text-xs"
        />
      </div>

      <div className="border-2 border-[#171717] bg-[#ffdf38]/40 px-3.5 py-2 text-xs font-semibold">
        Complex multi-column PDFs and scanned layouts may shift when round-tripped.
      </div>

      {error && (
        <div role="alert" className="border-2 border-[#171717] bg-[#ff8d63] px-3 py-2 text-xs font-bold">
          {error}
        </div>
      )}
      {notice && (
        <div className="border-2 border-[#171717] bg-[#ceff75] px-3 py-2 text-xs font-bold">
          {notice}
        </div>
      )}

      {/* Clean toolbar */}
      <div className="flex flex-wrap items-center gap-1.5 border-2 border-[#171717] bg-[#fffdf5] p-2">
        <button type="button" onClick={() => exec('undo')} className="border border-[#171717] bg-white px-2.5 py-1 text-xs font-bold hover:bg-neutral-100">Undo</button>
        <button type="button" onClick={() => exec('redo')} className="border border-[#171717] bg-white px-2.5 py-1 text-xs font-bold hover:bg-neutral-100">Redo</button>
        <button type="button" onClick={() => exec('formatBlock', 'h1')} className="border border-[#171717] bg-white px-2.5 py-1 text-xs font-bold hover:bg-neutral-100">H1</button>
        <button type="button" onClick={() => exec('formatBlock', 'h2')} className="border border-[#171717] bg-white px-2.5 py-1 text-xs font-bold hover:bg-neutral-100">H2</button>
        <button type="button" onClick={() => exec('formatBlock', 'p')} className="border border-[#171717] bg-white px-2.5 py-1 text-xs font-bold hover:bg-neutral-100">Text</button>
        <button type="button" onClick={() => exec('bold')} className="border border-[#171717] bg-white px-2.5 py-1 text-xs font-bold hover:bg-neutral-100"><strong>B</strong></button>
        <button type="button" onClick={() => exec('italic')} className="border border-[#171717] bg-white px-2.5 py-1 text-xs font-bold hover:bg-neutral-100"><em>I</em></button>
        <button type="button" onClick={() => exec('underline')} className="border border-[#171717] bg-white px-2.5 py-1 text-xs font-bold hover:bg-neutral-100"><u>U</u></button>
        <button type="button" onClick={() => exec('insertUnorderedList')} className="border border-[#171717] bg-white px-2.5 py-1 text-xs font-bold hover:bg-neutral-100">• List</button>
        <button type="button" onClick={() => exec('insertOrderedList')} className="border border-[#171717] bg-white px-2.5 py-1 text-xs font-bold hover:bg-neutral-100">1. List</button>
      </div>

      {/* Uncontrolled contentEditable so React never wipes innerHTML */}
      <div className="relative">
        {busy && (
          <div className="absolute inset-0 z-10 flex items-center justify-center bg-white/80 font-mono-wp text-xs font-bold">
            {busy}
          </div>
        )}
        <div
          ref={editorRef}
          contentEditable
          suppressContentEditableWarning
          data-placeholder="Choose a PDF, .docx, or .txt file above — or start typing here…"
          className="min-h-[380px] border-2 border-[#171717] bg-white p-6 text-sm leading-relaxed focus:outline-none empty:before:text-neutral-400 empty:before:content-[attr(data-placeholder)] [&_h1]:mb-3 [&_h1]:text-2xl [&_h1]:font-bold [&_h2]:mt-4 [&_h2]:mb-2 [&_h2]:text-lg [&_h2]:font-bold [&_li]:ml-5 [&_ol]:list-decimal [&_p]:mb-2 [&_table]:my-3 [&_table]:w-full [&_table]:border-collapse [&_td]:border [&_td]:border-neutral-300 [&_td]:p-1.5 [&_th]:border [&_th]:border-neutral-400 [&_th]:bg-neutral-100 [&_th]:p-1.5 [&_ul]:list-disc"
        />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3 border-t-2 border-[#171717] pt-4">
        <div className="flex items-center gap-2">
          <label htmlFor="doc-out-name" className="font-mono-wp text-xs font-bold uppercase text-neutral-600">
            Name
          </label>
          <input
            id="doc-out-name"
            value={docName}
            onChange={(e) => setDocName(e.target.value)}
            className="wp-input w-52 py-1.5 text-sm"
          />
        </div>
        <div className="flex flex-wrap gap-2">
          <button type="button" disabled={busy !== null} onClick={() => void handleSaveToWorkspace()} className="wp-btn wp-btn-secondary py-2 text-xs">
            Save to Workspace
          </button>
          <button type="button" disabled={busy !== null} onClick={() => void handleDownloadDocx()} className="wp-btn wp-btn-primary py-2 text-xs">
            Download .docx
          </button>
          <button type="button" disabled={busy !== null} onClick={() => void handleExportPdf()} className="wp-btn wp-btn-lime py-2 text-xs">
            Export as PDF
          </button>
        </div>
      </div>
    </div>
  );
}
