import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.resolve(__dirname, '..');
const frontendDir = path.join(rootDir, 'frontend');
const distDir = path.join(frontendDir, 'dist');
const publicDir = path.join(frontendDir, 'public');
const routesPath = path.join(frontendDir, 'seo-routes.json');
const BASE_URL = 'https://workpilotwp.in';

function escapeHtml(str) {
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/"/g, '&quot;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');
}

function replaceMeta(html, attrName, attrVal, content) {
  const safe = escapeHtml(content);
  const re = new RegExp(`<meta\\s+${attrName}="${attrVal}"\\s+content="[^"]*"\\s*/?>`, 'i');
  if (re.test(html)) {
    return html.replace(re, `<meta ${attrName}="${attrVal}" content="${safe}" />`);
  }
  return html.replace('</head>', `  <meta ${attrName}="${attrVal}" content="${safe}" />\n  </head>`);
}

function buildRouteHtml(baseHtml, route) {
  const canonicalUrl = `${BASE_URL}${route.path}`;
  let out = baseHtml;

  out = out.replace(/<title>[^<]*<\/title>/i, `<title>${escapeHtml(route.title)}</title>`);
  out = replaceMeta(out, 'name', 'description', route.description);
  out = replaceMeta(out, 'property', 'og:title', route.title);
  out = replaceMeta(out, 'property', 'og:description', route.description);
  out = replaceMeta(out, 'property', 'og:url', canonicalUrl);
  out = replaceMeta(out, 'name', 'twitter:title', route.title);
  out = replaceMeta(out, 'name', 'twitter:description', route.description);
  out = replaceMeta(out, 'name', 'twitter:url', canonicalUrl);

  const canonicalRe = /<link\s+rel="canonical"\s+href="[^"]*"\s*\/?>/i;
  if (canonicalRe.test(out)) {
    out = out.replace(canonicalRe, `<link rel="canonical" href="${canonicalUrl}" />`);
  } else {
    out = out.replace('</head>', `  <link rel="canonical" href="${canonicalUrl}" />\n  </head>`);
  }

  const ldJson = JSON.stringify({
    '@context': 'https://schema.org',
    '@type': 'WebApplication',
    name: route.title.split(' — ')[0],
    url: canonicalUrl,
    description: route.description,
    applicationCategory: 'UtilitiesApplication',
    operatingSystem: 'Any',
    offers: {
      '@type': 'Offer',
      price: '0',
      priceCurrency: 'USD',
    },
  });
  out = out.replace('</head>', `  <script type="application/ld+json">${ldJson}</script>\n  </head>`);
  return out;
}

function buildSitemapXml(routes) {
  const lines = [
    '<?xml version="1.0" encoding="UTF-8"?>',
    '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">',
    '  <url>',
    `    <loc>${BASE_URL}/</loc>`,
    '    <changefreq>weekly</changefreq>',
    '    <priority>1.0</priority>',
    '  </url>',
  ];
  for (const r of routes) {
    lines.push('  <url>');
    lines.push(`    <loc>${BASE_URL}${r.path}</loc>`);
    lines.push(`    <changefreq>${r.changefreq || 'weekly'}</changefreq>`);
    lines.push(`    <priority>${r.priority || '0.8'}</priority>`);
    lines.push('  </url>');
  }
  lines.push('</urlset>', '');
  return lines.join('\n');
}

const routes = JSON.parse(fs.readFileSync(routesPath, 'utf8'));
const baseHtml = fs.readFileSync(path.join(distDir, 'index.html'), 'utf8');

for (const route of routes) {
  const slug = route.path.replace(/^\/+|\/+$/g, '');
  if (!slug || slug.includes('..') || slug.startsWith('wp-ops-stats')) continue;
  const routeDir = path.join(distDir, slug);
  fs.mkdirSync(routeDir, { recursive: true });
  fs.writeFileSync(path.join(routeDir, 'index.html'), buildRouteHtml(baseHtml, route), 'utf8');
}

const sitemapXml = buildSitemapXml(routes);
fs.writeFileSync(path.join(publicDir, 'sitemap.xml'), sitemapXml, 'utf8');
fs.writeFileSync(path.join(distDir, 'sitemap.xml'), sitemapXml, 'utf8');

console.log(`Generated ${routes.length} static SEO pages and updated sitemap.xml`);
