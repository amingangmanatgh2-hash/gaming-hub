/** Static content pages: about, rules, privacy, terms (localized via t / tSections). */
import { el, append, link, clear, type Child } from '../lib/dom.ts';
import { t, tSections } from '../i18n/index.ts';
import type { AppStore } from '../lib/store.ts';
import type { RouteMatch } from '../lib/router.ts';

type StaticName = 'about' | 'rules' | 'privacy' | 'terms';

export function renderStatic(view: HTMLElement, _store: AppStore, route: RouteMatch): void {
  const name = route.name as StaticName;
  clear(view);
  const host = el('article', { class: 'mx-auto max-w-3xl px-4 py-8' });
  view.appendChild(host);

  append(host, [
    el('div', { class: 'text-xs uppercase tracking-wide text-cyan-400' }, 'FlagHigh'),
    el('h1', { class: 'mt-1 text-3xl font-extrabold tracking-tight' }, t(`${name}.title`)),
  ]);

  if (name === 'about') {
    append(host, [
      el('p', { class: 'mt-4 text-base leading-7 text-slate-200' }, t('about.p1')),
      el('p', { class: 'mt-3 text-sm leading-7 text-slate-300' }, t('about.p2')),
      el('p', { class: 'mt-3 text-sm leading-7 text-slate-300' }, t('about.p3')),
      el('div', { class: 'mt-6 grid gap-4 sm:grid-cols-2' },
        el('section', { class: 'card card-pad' }, el('h2', { class: 'font-bold' }, t('about.principlesTitle')), el('p', { class: 'mt-2 text-sm leading-7 text-slate-300' }, t('about.principles'))),
        el('section', { class: 'card card-pad' }, el('h2', { class: 'font-bold' }, t('about.techTitle')), el('p', { class: 'mt-2 text-sm leading-7 text-slate-300' }, t('about.tech'))),
      ),
      el('section', { class: 'card card-pad mt-4' }, el('h2', { class: 'font-bold' }, t('about.dataTitle')), el('p', { class: 'mt-2 text-sm leading-7 text-slate-300' }, t('about.dataNote'))),
      el('div', { class: 'mt-4 grid gap-3 sm:grid-cols-3 text-sm' },
        link('/rules', 'card p-4 hover:border-cyan-400/40', el('div', { class: 'font-semibold' }, t('nav.rules'))),
        link('/privacy', 'card p-4 hover:border-cyan-400/40', el('div', { class: 'font-semibold' }, t('nav.privacy'))),
        link('/terms', 'card p-4 hover:border-cyan-400/40', el('div', { class: 'font-semibold' }, t('nav.terms'))),
      ),
      el('p', { class: 'mt-6 text-xs leading-6 text-slate-500' }, t('about.disclaimer')),
      el('p', { class: 'mt-2 text-xs leading-6 text-slate-500' }, t('home.attributions')),
    ]);
  } else {
    const intro = t(`${name}.intro`);
    if (intro && intro !== `${name}.intro`) host.appendChild(el('p', { class: 'mt-3 text-sm leading-7 text-slate-300' }, intro));
    const sections = tSections(`${name}.sections`);
    if (sections.length) {
      host.appendChild(el('div', { class: 'mt-6 space-y-4' }, ...sections.map((s) =>
        el('section', { class: 'card card-pad' },
          el('h2', { class: 'text-lg font-bold' }, s.h),
          ...String(s.p || '').split('\n').filter(Boolean).map((line) => el('p', { class: 'mt-2 text-sm leading-7 text-slate-300' }, line)),
        ))));
    } else {
      host.appendChild(el('p', { class: 'mt-6 text-sm text-slate-500' }, t('common.empty')));
    }
    if (name === 'privacy' || name === 'terms') {
      host.appendChild(el('p', { class: 'mt-5 text-xs leading-6 text-slate-500' }, t('footer.legalNote')));
    }
  }
  host.appendChild(el('div', { class: 'mt-8 text-sm' }, link('/', 'text-cyan-300 hover:underline', '← ' + t('nav.home'))));
}
