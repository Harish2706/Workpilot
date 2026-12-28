import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.resolve(__dirname, '..');
const extDir = path.join(rootDir, 'extension');
const iconsDir = path.join(extDir, 'icons');

fs.mkdirSync(iconsDir, { recursive: true });

// Minimal pure-Node PNG encoder for crisp neo-brutalist WP icons (16, 48, 128).
function crc32(buf) {
  let crc = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    crc ^= buf[i];
    for (let j = 0; j < 8; j++) {
      crc = (crc >>> 1) ^ (crc & 1 ? 0xedb88320 : 0);
    }
  }
  return (crc ^ 0xffffffff) >>> 0;
}

function pngChunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const typeBuf = Buffer.from(type, 'ascii');
  const crcBuf = Buffer.alloc(4);
  crcBuf.writeUInt32BE(crc32(Buffer.concat([typeBuf, data])), 0);
  return Buffer.concat([len, typeBuf, data, crcBuf]);
}

// 5x7 pixel bitmap for crisp "W" and "P" glyphs
const GLYPH_W = [
  '10001',
  '10001',
  '10001',
  '10101',
  '10101',
  '11011',
  '10001',
];
const GLYPH_P = [
  '11110',
  '10001',
  '10001',
  '11110',
  '10000',
  '10000',
  '10000',
];

function renderIcon(size) {
  const border = Math.max(1, Math.round(size * 0.09));
  const raw = Buffer.alloc(size * (1 + size * 4));
  const bg = [0xff, 0xdf, 0x38, 0xff]; // #ffdf38
  const ink = [0x17, 0x17, 0x17, 0xff]; // #171717

  const scale = Math.max(1, Math.floor((size - border * 4) / 11));
  const glyphW = (5 + 1 + 5) * scale;
  const glyphH = 7 * scale;
  const startX = Math.floor((size - glyphW) / 2);
  const startY = Math.floor((size - glyphH) / 2);

  for (let y = 0; y < size; y++) {
    const rowOff = y * (1 + size * 4);
    raw[rowOff] = 0; // filter none
    for (let x = 0; x < size; x++) {
      let color = bg;
      if (x < border || y < border || x >= size - border || y >= size - border) {
        color = ink;
      } else if (x >= startX && x < startX + glyphW && y >= startY && y < startY + glyphH) {
        const gx = Math.floor((x - startX) / scale);
        const gy = Math.floor((y - startY) / scale);
        if (gx < 5 && GLYPH_W[gy][gx] === '1') color = ink;
        else if (gx >= 6 && gx < 11 && GLYPH_P[gy][gx - 6] === '1') color = ink;
      }
      const px = rowOff + 1 + x * 4;
      raw[px] = color[0];
      raw[px + 1] = color[1];
      raw[px + 2] = color[2];
      raw[px + 3] = color[3];
    }
  }

  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(size, 0);
  ihdr.writeUInt32BE(size, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 6; // RGBA
  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  const idat = zlib.deflateSync(raw);
  return Buffer.concat([sig, pngChunk('IHDR', ihdr), pngChunk('IDAT', idat), pngChunk('IEND', Buffer.alloc(0))]);
}

for (const size of [16, 48, 128]) {
  const out = path.join(iconsDir, `icon${size}.png`);
  fs.writeFileSync(out, renderIcon(size));
  console.log(`Generated ${out}`);
}
