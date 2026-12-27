import { PDFDocument, rgb } from 'pdf-lib';
import * as pdfjsLib from 'pdfjs-dist';
import pdfjsWorker from 'pdfjs-dist/build/pdf.worker.min.mjs?url';

pdfjsLib.GlobalWorkerOptions.workerSrc = pdfjsWorker;

const A4_SHORT = 595.28;
const A4_LONG = 841.89;

export interface PrintPreflightOptions {
  grayscale: boolean;
  nUp: 1 | 2 | 4;
}

function canvasToJpegBytes(canvas: HTMLCanvasElement, quality = 0.86): Promise<Uint8Array> {
  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (blob) => {
        if (!blob) {
          reject(new Error('Could not encode scanned page image.'));
          return;
        }
        blob
          .arrayBuffer()
          .then((buf) => resolve(new Uint8Array(buf)))
          .catch(reject);
      },
      'image/jpeg',
      quality,
    );
  });
}

function applyInkSaverGrayscale(canvas: HTMLCanvasElement) {
  const ctx = canvas.getContext('2d', { willReadFrequently: true });
  if (!ctx) return;
  const imageData = ctx.getImageData(0, 0, canvas.width, canvas.height);
  const data = imageData.data;

  for (let i = 0; i < data.length; i += 4) {
    const lum = 0.299 * data[i] + 0.587 * data[i + 1] + 0.114 * data[i + 2];
    // Push light paper backgrounds straight to pure white to save printer toner/ink.
    let next: number;
    if (lum >= 212) {
      next = 255;
    } else if (lum <= 58) {
      next = 18;
    } else {
      next = Math.round(((lum - 58) / (212 - 58)) * 237 + 18);
    }
    data[i] = next;
    data[i + 1] = next;
    data[i + 2] = next;
  }
  ctx.putImageData(imageData, 0, 0);
}

export async function canvasesToCleanPdf(
  canvases: HTMLCanvasElement[],
  outputName = 'workpilot-scan.pdf',
  quality = 0.86,
): Promise<File> {
  if (canvases.length === 0) {
    throw new Error('Add at least one scanned page first.');
  }

  const pdfDoc = await PDFDocument.create();
  const margin = 18;

  for (const canvas of canvases) {
    const jpegBytes = await canvasToJpegBytes(canvas, quality);
    const embedded = await pdfDoc.embedJpg(jpegBytes);
    const isLandscape = canvas.width > canvas.height * 1.1;
    const pageWidth = isLandscape ? A4_LONG : A4_SHORT;
    const pageHeight = isLandscape ? A4_SHORT : A4_LONG;
    const page = pdfDoc.addPage([pageWidth, pageHeight]);

    const maxW = pageWidth - margin * 2;
    const maxH = pageHeight - margin * 2;
    const scale = Math.min(maxW / embedded.width, maxH / embedded.height);
    const drawW = embedded.width * scale;
    const drawH = embedded.height * scale;

    page.drawImage(embedded, {
      x: (pageWidth - drawW) / 2,
      y: (pageHeight - drawH) / 2,
      width: drawW,
      height: drawH,
    });
  }

  const bytes = await pdfDoc.save();
  const safeName = outputName.toLowerCase().endsWith('.pdf') ? outputName : `${outputName}.pdf`;
  return new File([new Uint8Array(bytes)], safeName, { type: 'application/pdf' });
}

function slotBoxesForNUp(
  nUp: 1 | 2 | 4,
  sheetW: number,
  sheetH: number,
): { x: number; y: number; w: number; h: number }[] {
  const outer = 16;
  const gap = 12;
  if (nUp === 1) {
    return [{ x: outer, y: outer, w: sheetW - outer * 2, h: sheetH - outer * 2 }];
  }
  if (nUp === 2) {
    const cellW = (sheetW - outer * 2 - gap) / 2;
    const cellH = sheetH - outer * 2;
    return [
      { x: outer, y: outer, w: cellW, h: cellH },
      { x: outer + cellW + gap, y: outer, w: cellW, h: cellH },
    ];
  }
  const cellW = (sheetW - outer * 2 - gap) / 2;
  const cellH = (sheetH - outer * 2 - gap) / 2;
  return [
    { x: outer, y: outer + cellH + gap, w: cellW, h: cellH },
    { x: outer + cellW + gap, y: outer + cellH + gap, w: cellW, h: cellH },
    { x: outer, y: outer, w: cellW, h: cellH },
    { x: outer + cellW + gap, y: outer, w: cellW, h: cellH },
  ];
}

export async function applyPrintPreflight(
  pdfFile: File,
  options: PrintPreflightOptions,
): Promise<File> {
  if (!options.grayscale && options.nUp === 1) {
    return pdfFile;
  }

  const sourceBytes = new Uint8Array(await pdfFile.arrayBuffer());
  const outDoc = await PDFDocument.create();
  const sheetW = options.nUp === 2 ? A4_LONG : A4_SHORT;
  const sheetH = options.nUp === 2 ? A4_SHORT : A4_LONG;
  const slots = slotBoxesForNUp(options.nUp, sheetW, sheetH);

  if (!options.grayscale) {
    // Pure vector N-up so text remains razor sharp and file stays compact.
    const srcDoc = await PDFDocument.load(sourceBytes);
    const srcPages = srcDoc.getPages();
    const embeddedPages = await outDoc.embedPages(srcPages);

    for (let i = 0; i < embeddedPages.length; i += options.nUp) {
      const sheet = outDoc.addPage([sheetW, sheetH]);
      for (let slotIdx = 0; slotIdx < options.nUp && i + slotIdx < embeddedPages.length; slotIdx++) {
        const ep = embeddedPages[i + slotIdx];
        const box = slots[slotIdx];
        const scale = Math.min(box.w / ep.width, box.h / ep.height);
        const drawW = ep.width * scale;
        const drawH = ep.height * scale;
        const x = box.x + (box.w - drawW) / 2;
        const y = box.y + (box.h - drawH) / 2;

        sheet.drawPage(ep, { x, y, width: drawW, height: drawH });
        sheet.drawRectangle({
          x: box.x,
          y: box.y,
          width: box.w,
          height: box.h,
          borderColor: rgb(0.8, 0.8, 0.8),
          borderWidth: 0.6,
        });
      }
    }
  } else {
    // Rasterize with pdf.js and run B&W ink-saver cleanup.
    const loadingTask = pdfjsLib.getDocument({ data: sourceBytes });
    const pdf = await loadingTask.promise;
    const renderScale = options.nUp === 4 ? 1.15 : options.nUp === 2 ? 1.35 : 1.65;
    let currentSheet: ReturnType<PDFDocument['addPage']> | null = null;

    for (let pageNum = 1; pageNum <= pdf.numPages; pageNum++) {
      const slotIdx = (pageNum - 1) % options.nUp;
      if (slotIdx === 0) {
        currentSheet = outDoc.addPage([sheetW, sheetH]);
      }
      const page = await pdf.getPage(pageNum);
      const viewport = page.getViewport({ scale: renderScale });
      const canvas = document.createElement('canvas');
      canvas.width = Math.max(1, Math.floor(viewport.width));
      canvas.height = Math.max(1, Math.floor(viewport.height));
      const ctx = canvas.getContext('2d');
      if (!ctx) continue;

      ctx.fillStyle = '#ffffff';
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      await page.render({ canvasContext: ctx, viewport, canvas }).promise;
      applyInkSaverGrayscale(canvas);

      const jpgBytes = await canvasToJpegBytes(canvas, 0.78);
      const embedded = await outDoc.embedJpg(jpgBytes);
      const box = slots[slotIdx];
      const scale = Math.min(box.w / embedded.width, box.h / embedded.height);
      const drawW = embedded.width * scale;
      const drawH = embedded.height * scale;
      const x = box.x + (box.w - drawW) / 2;
      const y = box.y + (box.h - drawH) / 2;

      currentSheet?.drawImage(embedded, { x, y, width: drawW, height: drawH });
      if (options.nUp > 1) {
        currentSheet?.drawRectangle({
          x: box.x,
          y: box.y,
          width: box.w,
          height: box.h,
          borderColor: rgb(0.75, 0.75, 0.75),
          borderWidth: 0.6,
        });
      }
      canvas.width = 0;
      canvas.height = 0;
    }
    await loadingTask.destroy();
  }

  const outBytes = await outDoc.save();
  const baseName = pdfFile.name.replace(/\.pdf$/i, '');
  const suffixParts: string[] = [];
  if (options.grayscale) suffixParts.push('bw');
  if (options.nUp > 1) suffixParts.push(`${options.nUp}up`);
  const nextName = `${baseName}-${suffixParts.join('-')}.pdf`;
  return new File([new Uint8Array(outBytes)], nextName, { type: 'application/pdf' });
}
