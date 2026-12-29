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

  // Static crawlable fallback for non-JS bots (never shown to normal JS users).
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

function buildSitemapXml(routes) {
  const lastmod = new Date().toISOString().slice(0, 10);
  const lines = [
    '<?xml version="1.0" encoding="UTF-8"?>',
    '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">',
    '  <url>',
    `    <loc>${BASE_URL}/</loc>`,
    `    <lastmod>${lastmod}</lastmod>`,
    '    <changefreq>weekly</changefreq>',
    '    <priority>1.0</priority>',
    '  </url>',
  ];
  for (const r of routes) {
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

function buildLlmsTxt(routes) {
  const lines = [
    '# WorkPilot',
    '',
    '> WorkPilot (https://workpilotwp.in) is a free, zero-login, privacy-first web workspace for PDF, image, document, spreadsheet, form-filling, and short-code file sharing tools.',
    '',
    '## Official Links',
    `- Website: ${BASE_URL}/`,
    '- Source Code: https://github.com/Harish2706/Workpilot',
    '',
    '## Free Tools',
  ];
  for (const r of routes) {
    lines.push(`- [${r.heading || r.title}](${BASE_URL}${r.path}): ${r.description}`);
  }
  lines.push('');
  return lines.join('\n');
}

const routes = JSON.parse(fs.readFileSync(routesPath, 'utf8'));
const baseHtml = fs.readFileSync(path.join(distDir, 'index.html'), 'utf8');

for (const route of routes) {
  const slug = route.path.replace(/^\/+|\/+$/g, '');
  if (!slug || slug.includes('..') || slug.startsWith('wp-ops-stats')) continue;
  const routeDir = path.join(distDir, slug);
  fs.mkdirSync(routeDir, { recursive: true });
  fs.writeFileSync(path.join(routeDir, 'index.html'), buildRouteHtml(baseHtml, route, routes), 'utf8');
}

const sitemapXml = buildSitemapXml(routes);
fs.writeFileSync(path.join(publicDir, 'sitemap.xml'), sitemapXml, 'utf8');
fs.writeFileSync(path.join(distDir, 'sitemap.xml'), sitemapXml, 'utf8');

const llmsTxt = buildLlmsTxt(routes);
fs.writeFileSync(path.join(publicDir, 'llms.txt'), llmsTxt, 'utf8');
fs.writeFileSync(path.join(distDir, 'llms.txt'), llmsTxt, 'utf8');

console.log(`Generated ${routes.length} static SEO pages (with WebApplication, BreadcrumbList & FAQPage schema), sitemap.xml, and llms.txt`);
