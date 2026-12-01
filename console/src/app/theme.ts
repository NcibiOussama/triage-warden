import { DOCUMENT } from '@angular/common';
import { Injectable, effect, inject, signal } from '@angular/core';

export type Theme = 'system' | 'light' | 'dark';

const THEMES: readonly Theme[] = ['system', 'light', 'dark'];
const STORAGE_KEY = 'tw-theme';

/** Holds the theme choice, applies it to <html>, and remembers it. */
@Injectable({ providedIn: 'root' })
export class ThemeService {
  private readonly document = inject(DOCUMENT);

  readonly theme = signal<Theme>(this.stored());

  constructor() {
    effect(() => {
      const theme = this.theme();
      const root = this.document.documentElement;
      if (theme === 'system') {
        delete root.dataset['theme'];
      } else {
        root.dataset['theme'] = theme;
      }
      try {
        this.document.defaultView?.localStorage.setItem(STORAGE_KEY, theme);
      } catch {
        // Storage can be blocked by the browser: the choice then lasts one visit.
      }
    });
  }

  next(): void {
    this.theme.update((theme) => THEMES[(THEMES.indexOf(theme) + 1) % THEMES.length]);
  }

  private stored(): Theme {
    try {
      const value = this.document.defaultView?.localStorage.getItem(STORAGE_KEY);
      // The stored value is untrusted input: accept only the three known themes.
      return THEMES.find((theme) => theme === value) ?? 'system';
    } catch {
      return 'system';
    }
  }
}
