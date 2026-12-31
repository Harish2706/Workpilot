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

// Canonical primary app routes listed in sitemap.xml (clean, final, 200-status URLs only).
const PRIMARY_ROUTES = [
  {
    path: '/',
    priority: '1.0',
    changefreq: 'weekly',
  },
  {
    path: '/forms',
    heading: 'Form Agent — Free Google Form Autofill from Resume',
    title: 'Form Agent — Free Google Form Autofill from Resume | WorkPilot',
    description:
      'Extract details from your resume, match any public Google Form link automatically, review answers, and copy or autofill in one click. Free and zero login.',
    howTo: [
      'Upload your resume (PDF/Word) or paste plain text locally in your browser.',
      'Paste any public Google Form /viewform link or a list of questions.',
      'Review matched answers, copy in one click, or send to the optional Form Assist extension.',
    ],
    faqs: [],
    priority: '0.9',
    changefreq: 'weekly',
  },
  {
    path: '/toolkit',
    heading: 'WorkPilot Tools — Free PDF, Image, Excel & ZIP Utilities',
    title: 'Tools — Free PDF, Image, Excel & Document Utilities | WorkPilot',
    description:
      'Run everyday PDF, image, Excel, Word, PowerPoint, and ZIP tools free with zero login. Merge, compress, split, rotate, convert, and extract directly online.',
    howTo: [
      'Search or pick a category (PDF, Images, Excel, Docs & Slides, ZIP, Utilities).',
      'Upload your files or run browser-only tools with zero server upload.',
      'Download clean, watermark-free results instantly.',
    ],
    faqs: [],
    priority: '0.9',
    changefreq: 'weekly',
  },
  {
    path: '/studio',
    heading: 'WorkPilot Studio — Edit, Scan, Resize & Sign PDFs',
    title: 'Studio — Edit PDFs, Scan, Resize Photos & Sign | WorkPilot',
    description:
      'Rearrange and zoom PDF pages, scan photos to clean B&W PDFs, resize passport photos and signatures to exact KB limits, and sign PDFs locally in your browser.',
    howTo: [
      'Pick a mode: PDF & Image, Scan to PDF, Photo / Sign, Sign PDF, or Edit Doc.',
      'Drop or paste (Ctrl+V) your file — processing runs privately inside your browser.',
      'Export clean, watermark-free files or send them straight to Quick Drop.',
    ],
    faqs: [],
    priority: '0.9',
    changefreq: 'weekly',
  },
  {
    path: '/drop',
    heading: 'Quick Drop — Free 6-Digit File & Text Sharing',
    title: 'Quick Drop — Share Files & Text by 6-Digit Code | WorkPilot',
    description:
      'Send small files (up to 5 MB) or encrypted text snippets to any desktop or print shop using a 6-digit code, QR scan, and 15-min burn-after-read expiry.',
    howTo: [
      'Paste text or drop a small file (optional AES-256 passphrase & 15-min burn).',
      'Share the generated 6-digit code or scannable QR code on the other device.',
      'Open on workpilotwp.in/drop and download cleanly — files auto-expire.',
    ],
    faqs: [],
    priority: '0.9',
    changefreq: 'weekly',
  },
];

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

function buildRouteHtml(baseHtml, route, allRoutes) {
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

  const appLd = {
    '@context': 'https://schema.org',
    '@type': 'WebApplication',
    name: route.heading || route.title.split(' — ')[0],
    alternateName: 'WorkPilot',
    url: canonicalUrl,
    description: route.description,
    applicationCategory: 'UtilitiesApplication',
    operatingSystem: 'Any',
    offers: {
      '@type': 'Offer',
      price: '0',
      priceCurrency: 'USD',
    },
  };
  const breadcrumbLd = {
    '@context': 'https://schema.org',
    '@type': 'BreadcrumbList',
    itemListElement: [
      {
        '@type': 'ListItem',
        position: 1,
        name: 'WorkPilot',
        item: `${BASE_URL}/`,
      },
      {
        '@type': 'ListItem',
        position: 2,
        name: route.heading || route.title.split(' — ')[0],
        item: canonicalUrl,
      },
    ],
  };

  let scripts = `    <script type="application/ld+json">${JSON.stringify(appLd)}</script>\n`;
  scripts += `    <script type="application/ld+json">${JSON.stringify(breadcrumbLd)}</script>\n`;

  if (Array.isArray(route.faqs) && route.faqs.length > 0) {
    const faqLd = {
      '@context': 'https://schema.org',
      '@type': 'FAQPage',
      mainEntity: route.faqs.map((item) => ({
        '@type': 'Question',
        name: item.q,
        acceptedAnswer: {
          '@type': 'Answer',
          text: item.a,
        },
      })),
    };
    scripts += `    <script type="application/ld+json">${JSON.stringify(faqLd)}</script>\n`;
  }

  const homeSchemaRe = /<!--\s*HOME_SCHEMA_START\s*-->[\s\S]*?<!--\s*HOME_SCHEMA_END\s*-->/i;
  if (homeSchemaRe.test(out)) {
    out = out.replace(homeSchemaRe, scripts.trimEnd());
  } else {
    out = out.replace('</head>', `${scripts}  </head>`);
  }

  const stepsHtml = (route.howTo || [])
    .map((s) => `<li>${escapeHtml(s)}</li>`)
    .join('');
  const faqHtml = (route.faqs || [])
    .map((f) => `<h3>${escapeHtml(f.q)}</h3><p>${escapeHtml(f.a)}</p>`)
    .join('');
  const relatedHtml = allRoutes
    .filter((r) => r.path !== route.path)
    .slice(0, 5)
    .map((r) => `<li><a href="${r.path}">${escapeHtml((r.heading || r.title).split(' (')[0])}</a></li>`)
    .join('');
  const noscriptBlock = `<noscript><main><h1>${escapeHtml(route.heading || route.title)}</h1><p>${escapeHtml(route.description)}</p><ol>${stepsHtml}</ol>${faqHtml}<nav aria-label="Related tools"><ul>${relatedHtml}</ul></nav></main></noscript>`;

  const homeNoscriptRe = /<!--\s*HOME_NOSCRIPT_START\s*-->[\s\S]*?<!--\s*HOME_NOSCRIPT_END\s*-->/i;
  if (homeNoscriptRe.test(out)) {
    out = out.replace(homeNoscriptRe, noscriptBlock);
  } else {
    out = out.replace('<div id="root"></div>', `<div id="root"></div>\n    ${noscriptBlock}`);
  }

  return out;
}

function buildSitemapXml(primaryRoutes) {
  const lastmod = new Date().toISOString().slice(0, 10);
  const lines = [
    '<?xml version="1.0" encoding="UTF-8"?>',
    '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">',
  ];
  for (const r of primaryRoutes) {
    lines.push('  <url>');
    lines.push(`    <loc>${BASE_URL}${r.path}</loc>`);
    lines.push(`    <lastmod>${lastmod}</lastmod>`);
    lines.push(`    <changefreq>${r.changefreq || 'weekly'}</changefreq>`);
    lines.push(`    <priority>${r.priority || '0.8'}</priority>`);
    lines.push('  </url>');
  }
  lines.push('</urlset>', '');
  return lines.join('\n');
}

function buildLlmsTxt(primaryRoutes, seoRoutes) {
  const lines = [
    '# WorkPilot',
    '',
    '> WorkPilot (https://workpilotwp.in) is a free, zero-login, privacy-first web workspace for Google Form autofill and plain-English PDF, image, document, spreadsheet, and short-code file sharing tools.',
    '',
    '## Core Pages',
    `- [Workspace](${BASE_URL}/): Plain-English AI workflow planner for PDFs, Word, Excel, PowerPoint, and images.`,
    ...primaryRoutes
      .filter((r) => r.path !== '/')
      .map((r) => `- [${r.heading || r.title}](${BASE_URL}${r.path}): ${r.description}`),
    '',
    '## Source Code',
    '- GitHub: https://github.com/Harish2706/Workpilot',
    '',
    '## Direct Tools',
    ...seoRoutes.map((r) => `- [${r.heading || r.title}](${BASE_URL}${r.path}): ${r.description}`),
    '',
  ];
  return lines.join('\n');
}

const seoRoutes = JSON.parse(fs.readFileSync(routesPath, 'utf8'));
const baseHtml = fs.readFileSync(path.join(distDir, 'index.html'), 'utf8');

const allPrerenderRoutes = [
  ...PRIMARY_ROUTES.filter((r) => r.path !== '/'),
  ...seoRoutes,
];

for (const route of allPrerenderRoutes) {
  const slug = route.path.replace(/^\/+|\/+$/g, '');
  if (!slug || slug.includes('..') || slug.startsWith('wp-ops-stats')) continue;
  const routeDir = path.join(distDir, slug);
  fs.mkdirSync(routeDir, { recursive: true });
  fs.writeFileSync(
    path.join(routeDir, 'index.html'),
    buildRouteHtml(baseHtml, route, allPrerenderRoutes),
    'utf8',
  );
}

const sitemapXml = buildSitemapXml(PRIMARY_ROUTES);
fs.writeFileSync(path.join(publicDir, 'sitemap.xml'), sitemapXml, 'utf8');
fs.writeFileSync(path.join(distDir, 'sitemap.xml'), sitemapXml, 'utf8');

const llmsTxt = buildLlmsTxt(PRIMARY_ROUTES, seoRoutes);
fs.writeFileSync(path.join(publicDir, 'llms.txt'), llmsTxt, 'utf8');
fs.writeFileSync(path.join(distDir, 'llms.txt'), llmsTxt, 'utf8');

console.log(
  `Generated ${allPrerenderRoutes.length} static SEO pages (with self-referencing canonicals) and clean ${PRIMARY_ROUTES.length}-URL sitemap.xml`,
);
