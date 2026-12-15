/**
 * Auth page (/auth): email → 6-digit OTP → session. Shows the dev-mode code
 * only when the server explicitly returns it (never in production).
 * Turnstile widget is rendered when a site key is configured.
 */
import { el, append, link, clear } from '../lib/dom.ts';
import { apiPost, ApiError } from '../lib/api.ts';
import { t } from '../i18n/index.ts';
import type { AppStore } from '../lib/store.ts';
import type { RouteMatch } from '../lib/router.ts';
import { navigate } from '../lib/router.ts';

declare global {
  interface Window {
    turnstile?: {
      render: (el: HTMLElement, opts: { sitekey: string; callback?: (token: string) => void; theme?: string }) => string;
      remove: (id: string) => void;
      reset: (id?: string) => void;
    };
  }
}

let turnstileScriptPromise: Promise<void> | null = null;
function loadTurnstileScript(): Promise<void> {
  if (window.turnstile) return Promise.resolve();
  if (!turnstileScriptPromise) {
    turnstileScriptPromise = new Promise<void>((resolve, reject) => {
      const s = document.createElement('script');
      s.src = 'https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit';
      s.async = true;
      s.onload = () => resolve();
      s.onerror = () => reject(new Error('turnstile_script_failed'));
      document.head.appendChild(s);
    });
  }
  return turnstileScriptPromise;
}

export async function renderAuth(view: HTMLElement, store: AppStore, route: RouteMatch): Promise<void> {
  clear(view);
  const host = el('div', { class: 'mx-auto max-w-md px-4 py-10' });
  view.appendChild(host);

  if (store.authenticated) {
    append(host, el('section', { class: 'card card-pad text-center py-10' },
      el('div', { class: 'text-4xl mb-3' }, '✅'),
      el('h1', { class: 'text-xl font-bold' }, t('auth.welcomeBack')),
      el('p', { class: 'mt-1 text-sm text-slate-400' }, '@' + (store.user?.username || '')),
      link(`/u/${store.user?.username || ''}`, 'btn-primary mt-5', t('nav.profile')),
    ));
    return;
  }

  // Fetch runtime config (turnstile site key + email mode) from the public ready endpoint.
  let siteKey = '';
  let emailMode = 'dev';
  let anonymousEnabled = store.anonymousEnabled;
  try {
    const ready = await fetch('/api/v1/ready').then((r) => r.json());
    emailMode = ready.emailMode || 'dev';
    const cfg = await fetch('/api/v1/config').then((r) => (r.ok ? r.json() : null)).catch(() => null);
    siteKey = cfg?.turnstileSiteKey || '';
    if (typeof cfg?.anonymousEnabled === 'boolean') { anonymousEnabled = cfg.anonymousEnabled; store.setAnonymousEnabled(anonymousEnabled); }
    if (typeof cfg?.demoSeed === 'boolean') store.setDemoSeed(cfg.demoSeed);
  } catch { /* defaults */ }

  let turnstileToken = '';
  let widgetId: string | null = null;
  const turnstileBox = el('div', { class: 'min-h-0' });
  const turnstileSlot = el('div', {});
  const turnstileNote = el('p', { class: 'text-xs text-slate-500' }, t('auth.optionalTurnstile'));
  turnstileBox.appendChild(turnstileSlot);

  if (siteKey) {
    loadTurnstileScript().then(() => {
      if (!window.turnstile) return;
      widgetId = window.turnstile.render(turnstileSlot, {
        sitekey: siteKey,
        theme: 'dark',
        callback: (token: string) => { turnstileToken = token; },
      });
    }).catch(() => { turnstileBox.replaceChildren(el('p', { class: 'text-xs text-amber-300' }, t('errors.captcha'))); });
  } else {
    turnstileBox.style.display = 'none';
  }

  const nextPath = route.query.get('next') && route.query.get('next')!.startsWith('/') ? route.query.get('next')! : '/';

  /* ---------------- Step 1: email ---------------- */
  const emailInput = el('input', { type: 'email', class: 'input', placeholder: t('auth.emailPlaceholder'), autocomplete: 'email', inputmode: 'email', required: true });
  const sendBtn = el('button', { type: 'submit', class: 'btn-primary w-full mt-4' }, t('auth.sendCode'));
  const errorBox = el('div', { class: 'mt-3 text-sm text-rose-300 hidden', role: 'alert' });
  const showError = (msg: string): void => { errorBox.textContent = msg; errorBox.classList.remove('hidden'); };
  const hideError = (): void => { errorBox.classList.add('hidden'); };

  const step1 = el('form', { class: 'space-y-4', novalidate: true },
    el('div', {}, el('label', { class: 'label', for: 'auth-email' }, t('auth.email')), emailInput),
    siteKey ? turnstileBox : null,
    sendBtn,
    errorBox,
    el('p', { class: 'text-xs text-slate-500 text-center' }, t('auth.agreeTerms'), ' ', link('/rules', 'text-cyan-300', t('nav.rules')), ' · ', link('/privacy', 'text-cyan-300', t('nav.privacy'))),
  );
  (step1.querySelector('input') as HTMLInputElement).id = 'auth-email';

  /* ---------------- Step 2: verify ---------------- */
  let email = '';
  let devCode = '';
  const codeInput = el('input', { class: 'input text-center tracking-[0.4em] text-lg', placeholder: t('auth.codePlaceholder'), inputmode: 'numeric', maxlength: 6, autocomplete: 'one-time-code' });
  const usernameInput = el('input', { class: 'input', placeholder: t('auth.usernamePlaceholder'), maxlength: 24, autocomplete: 'username' });
  const displayNameInput = el('input', { class: 'input', placeholder: t('auth.displayName'), maxlength: 60 });
  const verifyBtn = el('button', { type: 'submit', class: 'btn-primary w-full' }, t('auth.verify'));
  const resendBtn = el('button', { type: 'button', class: 'btn-ghost text-sm w-full' }, t('auth.resend'));
  const changeEmailBtn = el('button', { type: 'button', class: 'btn-secondary w-full' }, t('auth.changeEmail'));
  const step2Error = el('div', { class: 'mt-3 text-sm text-rose-300 hidden', role: 'alert' });
  const showError2 = (msg: string): void => { step2Error.textContent = msg; step2Error.classList.remove('hidden'); };
  const devCodeBox = el('div', { class: 'rounded-xl border border-amber-500/30 bg-amber-500/10 p-3 text-sm hidden' },
    el('div', { class: 'font-semibold text-amber-200' }, t('auth.devCodeTitle')),
    el('div', { class: 'mt-1 text-3xl font-black tracking-[0.35em] text-amber-100', 'data-dev-code': '1' }, ''),
    el('div', { class: 'mt-1 text-xs text-amber-200/80' }, t('auth.devCodeHint')),
  );
  const sentNote = el('div', { class: 'rounded-xl border border-emerald-500/25 bg-emerald-500/10 p-3 text-sm text-emerald-200 hidden' },
    el('div', { class: 'font-semibold' }, t('auth.sentTitle')),
    el('div', { class: 'text-xs mt-0.5 text-emerald-200/80' }, t('auth.sentBody')),
  );
  const step2Title = el('h2', { class: 'text-lg font-bold' }, t('auth.sentTitle'));
  const step2Email = el('p', { class: 'text-sm text-slate-400' }, '');
  const usernameField = el('div', {}, el('label', { class: 'label' }, t('auth.username')), usernameInput, el('p', { class: 'mt-1 text-xs text-slate-500' }, t('auth.usernameHint')));
  const displayField = el('div', {}, el('label', { class: 'label' }, t('auth.displayName')), displayNameInput);

  const step2 = el('form', { class: 'space-y-4 hidden', novalidate: true },
    el('div', {}, step2Title, step2Email),
    sentNote, devCodeBox,
    el('div', {}, el('label', { class: 'label' }, t('auth.code')), codeInput, el('p', { class: 'mt-1 text-xs text-slate-500' }, t('auth.codeExpires'))),
    el('div', { class: 'grid gap-3' },
      usernameField,
      displayField,
    ),
    step2Error,
    verifyBtn,
    el('div', { class: 'grid grid-cols-2 gap-2' }, resendBtn, changeEmailBtn),
  );

  /* ---------------- Flow ---------------- */
  const resetTurnstile = (): void => {
    turnstileToken = '';
    if (window.turnstile && widgetId) { try { window.turnstile.reset(widgetId); } catch { /* ignore */ } }
  };

  const sendCode = async (emailValue: string): Promise<void> => {
    sendBtn.disabled = true; sendBtn.textContent = t('auth.sending');
    resendBtn.disabled = true;
    hideError();
    try {
      const res = await apiPost<any>('/api/v1/auth/start', { email: emailValue, ...(turnstileToken ? { turnstileToken } : {}) });
      email = emailValue;
      devCode = res.devCode || '';
      step1.classList.add('hidden');
      step2.classList.remove('hidden');
      step2Email.textContent = email;
      devCodeBox.classList.toggle('hidden', !devCode);
      (devCodeBox.querySelector('[data-dev-code]') as HTMLElement).textContent = devCode || '';
      sentNote.classList.toggle('hidden', !!devCode || res.sent === false);
      if (res.sent === false && !devCode) {
        sentNote.classList.remove('hidden');
        sentNote.firstElementChild!.textContent = t('auth.notSentTitle');
        sentNote.lastElementChild!.textContent = t('auth.notSentBody');
      }
      codeInput.focus();
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.code === 'captcha_failed') showError(t('errors.captcha'));
        else if (err.code === 'rate_limited') showError(t('auth.rateLimited'));
        else if (err.code === 'validation_error') showError(t('auth.invalidEmail'));
        else showError(err.message || t('errors.server'));
      } else showError(t('errors.network'));
      resetTurnstile();
    } finally {
      sendBtn.disabled = false; sendBtn.textContent = t('auth.sendCode');
      window.setTimeout(() => { resendBtn.disabled = false; }, 1500);
    }
  };

  step1.addEventListener('submit', (ev) => {
    ev.preventDefault();
    const val = emailInput.value.trim().toLowerCase();
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(val)) { showError(t('auth.invalidEmail')); return; }
    void sendCode(val);
  });

  resendBtn.addEventListener('click', () => { if (email) void sendCode(email); });
  changeEmailBtn.addEventListener('click', () => {
    step2.classList.add('hidden'); step1.classList.remove('hidden');
    step2Error.classList.add('hidden');
    emailInput.focus();
  });

  codeInput.addEventListener('input', () => {
    codeInput.value = codeInput.value.replace(/\D/g, '').slice(0, 6);
  });

  step2.addEventListener('submit', async (ev) => {
    ev.preventDefault();
    step2Error.classList.add('hidden');
    const code = codeInput.value.trim();
    if (!/^\d{6}$/.test(code)) { showError2(t('auth.errorCode')); return; }
    const username = usernameInput.value.trim().toLowerCase();
    const displayName = displayNameInput.value.trim();
    if (username && !/^[a-z0-9_]{3,24}$/.test(username)) { showError2(t('auth.invalidUsername')); return; }
    verifyBtn.disabled = true; verifyBtn.textContent = t('auth.verifying');
    try {
      const payload: Record<string, unknown> = { email, code, locale: store.locale };
      if (username) payload.username = username;
      if (displayName) payload.displayName = displayName;
      const res = await apiPost<any>('/api/v1/auth/verify', payload);
      store.toast('success', res.isNewUser ? t('auth.welcomeNew') : t('auth.welcomeBack'));
      await store.refreshMe();
      navigate(nextPath || '/', { replace: true });
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.code === 'username_taken') showError2(t('auth.usernameTaken'));
        else if (err.code === 'invalid_code' || err.code === 'code_expired' || err.code === 'validation_error') showError2(t('auth.errorCode'));
        else if (err.code === 'rate_limited') showError2(t('auth.rateLimited'));
        else showError2(err.message || t('errors.server'));
      } else showError2(t('errors.network'));
    } finally {
      verifyBtn.disabled = false; verifyBtn.textContent = t('auth.verify');
    }
  });

  append(host, el('section', { class: 'card card-pad' },
    el('div', { class: 'text-center mb-5' },
      el('div', { class: 'text-3xl mb-2' }, '🚩'),
      el('h1', { class: 'text-2xl font-extrabold tracking-tight' }, t('auth.signInTitle')),
      !siteKey && emailMode === 'dev' ? el('p', { class: 'mt-1 text-xs text-slate-500' }, t('auth.devCodeHint')) : null,
    ),
    step1,
    step2,
  ));
  emailInput.focus();
}
