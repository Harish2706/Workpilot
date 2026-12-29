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
      className="mx-auto max-w-5xl space-y-8 border-t border-neutral-300 px-4 py-10 sm:px-6"
    >
      {/* Compact 3-step How-To */}
      <div className="space-y-4">
        <div>
          <h2 className="text-xl font-bold tracking-tight">How to use {route.heading}</h2>
          <p className="mt-1 text-sm text-neutral-600">{route.description}</p>
        </div>
        <ol className="grid gap-3 md:grid-cols-3">
          {route.howTo.map((step, idx) => (
            <li key={idx} className="wp-card-sm space-y-1.5 p-4">
              <span className="font-mono-wp inline-flex h-6 w-6 items-center justify-center border-2 border-[#171717] bg-[#ffdf38] text-xs font-bold text-[#171717]">
                {idx + 1}
              </span>
              <p className="text-xs leading-relaxed">{step}</p>
            </li>
          ))}
        </ol>
      </div>

      {/* Clean collapsible FAQs */}
      {route.faqs.length > 0 && (
        <div className="space-y-3">
          <h2 className="text-lg font-bold tracking-tight">Frequently Asked Questions</h2>
          <div className="divide-y divide-neutral-300 border-2 border-[#171717] bg-white">
            {route.faqs.map((faq, idx) => (
              <details key={idx} className="group px-4 py-3">
                <summary className="flex cursor-pointer list-none items-center justify-between gap-3 text-sm font-bold">
                  <span>{faq.q}</span>
                  <span className="font-mono-wp shrink-0 text-xs transition group-open:rotate-45">+</span>
                </summary>
                <p className="mt-2 text-xs leading-relaxed text-neutral-600">{faq.a}</p>
              </details>
            ))}
          </div>
        </div>
      )}

      {/* Internal links to related WorkPilot tools */}
      {relatedRoutes.length > 0 && (
        <div className="space-y-2.5">
          <h3 className="font-mono-wp text-[11px] font-bold uppercase tracking-wider text-neutral-500">
            Related free tools
          </h3>
          <div className="flex flex-wrap gap-2">
            {relatedRoutes.map((item) => (
              <a
                key={item.path}
                href={item.path}
                className="font-mono-wp border-2 border-[#171717] bg-white px-3 py-1.5 text-[11px] font-bold hover:bg-[#ffdf38]"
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
