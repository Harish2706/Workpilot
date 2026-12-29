export interface SeoFaqItem {
  q: string;
  a: string;
}

export interface SeoRouteGuide {
  path: string;
  heading: string;
  description: string;
  howTo: string[];
  faqs: SeoFaqItem[];
}

interface SeoGuideSectionProps {
  route: SeoRouteGuide;
  relatedRoutes: { path: string; heading: string }[];
}

export function SeoGuideSection({ route, relatedRoutes }: SeoGuideSectionProps) {
  return (
    <section
      aria-label="How it works and FAQs"
      className="mx-auto max-w-5xl space-y-8 border-t border-[var(--wp-border)] px-4 py-10 sm:px-6"
    >
      {/* Compact 3-step How-To */}
      <div className="space-y-4">
        <div>
          <h2 className="text-xl font-semibold tracking-tight">How to use {route.heading}</h2>
          <p className="mt-1 text-sm text-[var(--wp-text-muted)]">{route.description}</p>
        </div>
        <ol className="grid gap-3 md:grid-cols-3">
          {route.howTo.map((step, idx) => (
            <li key={idx} className="wp-card-sm space-y-2 p-5">
              <span className="wp-badge-indigo font-mono-wp inline-flex h-6 w-6 items-center justify-center text-[11px] font-semibold">
                {idx + 1}
              </span>
              <p className="text-xs leading-relaxed text-[var(--wp-text)]">{step}</p>
            </li>
          ))}
        </ol>
      </div>

      {/* Clean collapsible FAQs */}
      {route.faqs.length > 0 && (
        <div className="space-y-3">
          <h2 className="text-lg font-semibold tracking-tight">Frequently Asked Questions</h2>
          <div className="divide-y divide-[var(--wp-border)] overflow-hidden rounded-xl border border-[var(--wp-border)] bg-[var(--wp-surface)]">
            {route.faqs.map((faq, idx) => (
              <details key={idx} className="group px-5 py-3.5">
                <summary className="flex cursor-pointer list-none items-center justify-between gap-3 text-sm font-medium text-[var(--wp-text)]">
                  <span>{faq.q}</span>
                  <span className="font-mono-wp shrink-0 text-xs text-[var(--wp-text-muted)] transition-transform group-open:rotate-45">+</span>
                </summary>
                <p className="mt-2 text-xs leading-relaxed text-[var(--wp-text-muted)]">{faq.a}</p>
              </details>
            ))}
          </div>
        </div>
      )}

      {/* Internal links to related WorkPilot tools */}
      {relatedRoutes.length > 0 && (
        <div className="space-y-2.5">
          <h3 className="font-mono-wp text-[10px] font-semibold uppercase tracking-wider text-[var(--wp-text-subtle)]">
            Related free tools
          </h3>
          <div className="flex flex-wrap gap-2">
            {relatedRoutes.map((item) => (
              <a
                key={item.path}
                href={item.path}
                className="rounded-lg border border-[var(--wp-border)] bg-[var(--wp-surface)] px-3 py-1.5 text-xs font-medium text-[var(--wp-text)] transition hover:bg-[var(--wp-surface-hover)]"
              >
                {item.heading.split(' (')[0]}
              </a>
            ))}
          </div>
        </div>
      )}
    </section>
  );
}
