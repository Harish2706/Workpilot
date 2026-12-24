/**
 * Zero-latency semantic + synonym + fuzzy matcher so users find the right tool
 * by intent ("transparent signature", "make pdf smaller", "200kb", "hide phone")
 * or typo ("compres", "merg", "rotat") without scrolling.
 */

export interface SearchableTool {
  name: string;
  label: string;
  description: string;
  extensions?: string[];
}

const SYNONYMS: Record<string, string[]> = {
  // PDF
  merge_pdf: ['combine', 'join', 'stitch', 'append', 'attach', 'put together', 'one pdf', 'concat', 'unite', 'add pdf'],
  compress_pdf_target: ['smaller', 'shrink', 'reduce', 'size', 'kb', 'mb', '200kb', '500kb', '1mb', '2mb', 'portal', 'limit', 'upload limit', 'exact', 'compact', 'email size', 'low size'],
  compress_pdf: ['smaller', 'shrink', 'optimize', 'reduce', 'lightweight', 'compact', 'save space', 'lossless'],
  split_pdf: ['separate', 'divide', 'cut', 'break', 'extract pages', 'range', 'single page', 'one by one'],
  delete_pdf_pages: ['remove page', 'drop page', 'blank page', 'empty page', 'cut page', 'erase page', 'trim'],
  pdf_to_word: ['docx', 'editable', 'convert word', 'doc', 'edit text', 'resume to word'],
  pdf_to_images: ['png', 'jpg', 'jpeg', 'photo', 'picture', 'render', 'snapshot', 'screenshot', 'page image'],
  pdf_to_excel: ['xlsx', 'csv', 'table', 'spreadsheet', 'extract table', 'rows', 'columns'],
  protect_pdf: ['password', 'lock', 'encrypt', 'secure', 'aes', 'private', 'restrict'],
  unlock_pdf: ['decrypt', 'remove password', 'unprotect', 'open locked', 'unseal'],
  rotate_pdf: ['turn', 'flip', 'landscape', 'portrait', 'sideways', 'upside down', '90', '180', '270', 'orientation'],
  reorder_pdf: ['rearrange', 'move page', 'sort page', 'reverse', 'swap page', 'sequence', 'drag page', 'organize'],
  nup_pdf: ['2 per page', '4 per page', '6 per page', '9 per page', 'pages per sheet', 'handout', 'print notes', 'grid', 'slides per page', 'booklet'],
  page_numbers_pdf: ['numbering', 'footer', 'index', 'page count', 'label pages', 'paginate'],
  watermark_pdf: ['stamp', 'draft', 'confidential', 'copy', 'logo text', 'overlay', 'mark'],
  extract_pdf_text: ['read text', 'copy text', 'plain text', 'txt', 'scrape text', 'words'],
  redact_pdf: ['black out', 'hide', 'censor', 'cover', 'mask', 'ssn', 'secret', 'privacy', 'remove text'],
  remove_pdf_metadata: ['strip', 'author', 'title', 'xmp', 'clean info', 'properties', 'hidden info', 'privacy', 'anonymous'],
  ocr_pdf: ['scan', 'scanned', 'read image', 'handwriting', 'photo text', 'extract words', 'image to text'],

  // Images
  images_to_pdf: ['jpg to pdf', 'png to pdf', 'photo to pdf', 'picture to pdf', 'screenshots to pdf', 'combine photos', 'album', 'scan to pdf'],
  resize_image: ['scale', 'dimensions', 'width', 'height', '1080', 'passport', 'thumbnail', 'bigger', 'smaller', 'px'],
  compress_image: ['shrink', 'smaller', 'reduce size', 'optimize', 'tiny', 'kb', 'web size', 'lightweight', 'quality'],
  convert_image: ['png', 'jpg', 'jpeg', 'webp', 'change format', 'turn into', 'save as'],
  crop_image: ['trim', 'cut', 'square', '1:1', '4:5', '16:9', 'circle', 'round', 'avatar', 'profile pic', 'instagram', 'dp'],
  remove_white_bg: ['transparent', 'background', 'white bg', 'signature', 'sign', 'logo', 'cutout', 'erase bg', 'png clear', 'no background'],
  extract_signature: ['signature', 'sign', 'autograph', 'cutout', 'despeckle', 'ruled paper', 'ink', 'transparent sign'],
  embed_signature_pdf: ['sign pdf', 'place signature', 'stamp signature', 'esign', 'add signature'],
  blur_redact_image: ['pixelate', 'hide face', 'hide phone', 'blur face', 'censor', 'mask', 'privacy', 'id card', 'pan', 'aadhaar'],
  batch_image_process: ['bulk', 'multiple', 'many', 'all photos', 'zip images', 'resize all', 'compress all', 'folder'],
  image_watermark: ['stamp', 'copyright', 'text on photo', 'draft', 'confidential', 'brand'],
  remove_image_metadata: ['exif', 'gps', 'location', 'camera', 'strip', 'privacy', 'clean photo'],
  rotate_image: ['turn', 'flip', 'sideways', 'upside down', '90', '180', '270', 'orientation'],

  // Spreadsheets & CSV
  spreadsheet_to_pdf: ['excel to pdf', 'xlsx to pdf', 'csv to pdf', 'table to pdf', 'sheet to pdf', 'print excel'],
  clean_csv_excel: ['tidy', 'trim', 'whitespace', 'normalize', 'headers', 'empty rows', 'blank rows', 'fix csv', 'sanitize', 'dedupe'],
  merge_excel: ['combine excel', 'join sheets', 'append xlsx', 'multiple excel', 'combine spreadsheets'],
  remove_duplicates: ['dedup', 'unique', 'duplicate rows', 'repeated', 'distinct', 'clean list', 'students'],
  csv_to_excel: ['xlsx', 'spreadsheet', 'open in excel', 'convert csv', 'sheet'],
  excel_to_csv: ['comma', 'plain table', 'export csv', 'convert xlsx'],
  split_csv_columns: ['separate column', 'full name', 'first last', 'delimiter', 'break column'],
  merge_csv_columns: ['join columns', 'combine columns', 'concat', 'first and last', 'full name'],

  // Word, Text & Slides
  document_to_pdf: ['word to pdf', 'docx to pdf', 'doc to pdf', 'txt to pdf', 'notes to pdf', 'resume to pdf'],
  markdown_to_pdf: ['md to pdf', 'styled pdf', 'readme to pdf', 'notes pdf', 'formatted'],
  word_to_markdown: ['docx to md', 'doc to md', 'github markdown', 'notion', 'convert word'],
  extract_document_text: ['read word', 'docx text', 'plain text', 'txt', 'strip formatting'],
  presentation_to_pdf: ['ppt to pdf', 'pptx to pdf', 'powerpoint to pdf', 'slides to pdf', 'deck to pdf'],
  remove_office_metadata: ['author', 'company', 'comments', 'properties', 'scrub', 'anonymous', 'privacy', 'clean docx'],
  text_redactor: ['mask email', 'hide phone', 'card number', 'privacy', 'anonymize', 'censor text', 'pii', 'scrub'],

  // Archives
  create_zip: ['compress folder', 'bundle', 'archive', 'package', 'pack', 'zip files', 'combine zip'],
  extract_zip: ['unzip', 'unpack', 'open zip', 'decompress'],
  list_archive_contents: ['peek', 'inside zip', 'show files', 'view zip', 'preview zip'],

  // Utilities
  qr_generator: ['qr code', 'wifi', 'url', 'link', 'scan code', 'barcode', 'svg', 'png'],
  file_checksum: ['sha256', 'sha1', 'hash', 'verify download', 'integrity', 'digest', 'md5'],
  gif_maker: ['gif', 'animate', 'animation', 'slideshow', 'frames', 'loop', 'images to gif'],
  flip_image: ['mirror', 'reflect', 'horizontal', 'vertical', 'invert'],
  rounded_corners: ['round', 'radius', 'soft corners', 'border radius'],
  screenshot_frame: ['mockup', 'shadow', 'border', 'tweet frame', 'padding', 'pretty screenshot'],
  favicon_generator: ['icon', 'ico', 'app icon', 'tab icon', '16x16', '32x32', 'pwa'],
  json_formatter: ['beautify', 'pretty print', 'minify', 'validate json', 'lint json'],
  diff_checker: ['compare text', 'difference', 'side by side', 'changes'],
  case_converter: ['uppercase', 'lowercase', 'title case', 'snake_case', 'camelCase', 'capitalize'],
  text_cleaner: ['trim', 'whitespace', 'blank lines', 'remove duplicates', 'unique lines'],
  word_counter: ['character count', 'letters', 'reading time', 'essay length', 'lines'],
  password_generator: ['random password', 'passphrase', 'strong password', 'secure key'],
  pdf_header_footer: ['header', 'footer', 'top text', 'bottom text', 'running head'],
  add_date_to_pdf: ['date', 'timestamp', 'today', 'stamp date'],
  flatten_pdf_form: ['lock form', 'fillable', 'acroform', 'flatten'],
  compare_pdfs: ['diff pdf', 'pdf difference', 'compare two pdfs'],
  remove_pdf_watermark: ['erase watermark', 'delete watermark', 'strip watermark'],
  stitch_images: ['collage', 'side by side', 'stack images', 'combine images', 'strip'],
  csv_to_json: ['convert csv', 'table to json', 'json array'],
  json_to_csv: ['export csv', 'json to excel', 'flatten json'],
  html_to_pdf: ['webpage to pdf', 'html', 'markup to pdf'],
};

function bigrams(str: string): Set<string> {
  const s = ` ${str} `;
  const set = new Set<string>();
  for (let i = 0; i < s.length - 1; i++) {
    set.add(s.slice(i, i + 2));
  }
  return set;
}

function similarity(a: string, b: string): number {
  if (!a || !b) return 0;
  if (a === b) return 1;
  if (b.includes(a)) return 0.9;
  const ba = bigrams(a);
  const bb = bigrams(b);
  let overlap = 0;
  ba.forEach((g) => {
    if (bb.has(g)) overlap++;
  });
  return (2 * overlap) / (ba.size + bb.size);
}

export function smartRankTools<T extends SearchableTool>(items: T[], rawQuery: string): T[] {
  const query = rawQuery.trim().toLowerCase();
  if (!query) return items;

  const tokens = query.split(/\s+/).filter(Boolean);
  const scored: { item: T; score: number }[] = [];

  for (const item of items) {
    const label = item.label.toLowerCase();
    const desc = item.description.toLowerCase();
    const name = item.name.toLowerCase().replace(/_/g, ' ');
    const syns = SYNONYMS[item.name] ?? [];
    const exts = (item.extensions ?? []).map((e) => e.toLowerCase());
    const haystack = `${label} ${name} ${desc} ${syns.join(' ')} ${exts.join(' ')}`;

    let score = 0;

    // Exact / substring full-query boosts
    if (label === query) score += 120;
    else if (label.startsWith(query)) score += 90;
    else if (label.includes(query)) score += 70;
    if (syns.some((s) => s === query)) score += 85;
    else if (syns.some((s) => s.includes(query) || query.includes(s))) score += 55;
    if (exts.includes(query.replace(/^\./, ''))) score += 45;
    if (desc.includes(query)) score += 30;

    // Per-token semantic + fuzzy scoring (handles typos like "compres", "signture", "merg")
    let matchedTokens = 0;
    const words = haystack.split(/[^a-z0-9:]+/).filter(Boolean);
    for (const tok of tokens) {
      if (label.includes(tok)) {
        score += 24;
        matchedTokens++;
      } else if (exts.includes(tok.replace(/^\./, ''))) {
        score += 20;
        matchedTokens++;
      } else if (syns.some((s) => s.includes(tok))) {
        score += 18;
        matchedTokens++;
      } else if (desc.includes(tok) || name.includes(tok)) {
        score += 12;
        matchedTokens++;
      } else if (tok.length >= 3) {
        let best = 0;
        for (const w of words) {
          if (w.length < 3) continue;
          const sim = similarity(tok, w);
          if (sim > best) best = sim;
        }
        if (best >= 0.56) {
          score += best * 16;
          matchedTokens++;
        }
      }
    }

    // Require strong match when user types multi-word intent
    if (score >= 12 || (tokens.length > 0 && matchedTokens === tokens.length)) {
      scored.push({ item, score });
    }
  }

  return scored
    .sort((a, b) => b.score - a.score)
    .map((s) => s.item);
}
