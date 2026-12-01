import { DOCUMENT } from '@angular/common';
import { Injectable, effect, inject, signal } from '@angular/core';

import { MessageKey, en } from './en';
import { fr } from './fr';

export type Lang = 'en' | 'fr';

export const LANGUAGES: readonly { code: Lang; name: string }[] = [
  { code: 'en', name: 'English' },
  { code: 'fr', name: 'Français' },
];

const MESSAGES: Record<Lang, Record<MessageKey, string>> = { en, fr };
const STORAGE_KEY = 'tw-lang';

/**
 * Translations. A component calls t('some.key') in its template; when the
 * language changes, every text updates without reloading the page.
 *
 * To add a language: create a file like fr.ts, then add it to LANGUAGES and
 * MESSAGES above. To add a text: add its key to en.ts, and the compiler will
 * ask for it in every other language.
 */
@Injectable({ providedIn: 'root' })
export class I18n {
  private readonly document = inject(DOCUMENT);

  readonly lang = signal<Lang>(this.initial());

  constructor() {
    effect(() => {
      const lang = this.lang();
      // Screen readers and browsers use this to pick the right pronunciation.
      this.document.documentElement.lang = lang;
      try {
        this.document.defaultView?.localStorage.setItem(STORAGE_KEY, lang);
      } catch {
        // Storage can be blocked by the browser: the choice then lasts one visit.
      }
    });
  }

  /** An arrow function, so components can keep it in a field: t = inject(I18n).t */
  readonly t = (key: MessageKey, values?: Record<string, string | number>): string => {
    const text = MESSAGES[this.lang()][key];
    if (!values) {
      return text;
    }
    return text.replace(/\{(\w+)\}/g, (placeholder, name: string) =>
      name in values ? String(values[name]) : placeholder,
    );
  };

  private initial(): Lang {
    const view = this.document.defaultView;
    let stored: string | null = null;
    try {
      stored = view?.localStorage.getItem(STORAGE_KEY) ?? null;
    } catch {
      // Ignore: fall back to the browser language.
    }
    // The stored value is untrusted input: accept only a known language.
    const known = LANGUAGES.find((language) => language.code === stored);
    if (known) {
      return known.code;
    }
    return view?.navigator.language.toLowerCase().startsWith('fr') ? 'fr' : 'en';
  }
}
