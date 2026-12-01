import { TestBed } from '@angular/core/testing';

import { ThemeService } from './theme';

describe('ThemeService', () => {
  beforeEach(() => {
    localStorage.clear();
    delete document.documentElement.dataset['theme'];
  });

  it('follows the system theme by default', () => {
    expect(TestBed.inject(ThemeService).theme()).toBe('system');
  });

  it('starts from the remembered theme', () => {
    localStorage.setItem('tw-theme', 'dark');

    expect(TestBed.inject(ThemeService).theme()).toBe('dark');
  });

  it('ignores a stored value that is not a known theme', () => {
    localStorage.setItem('tw-theme', '"><script>alert(1)</script>');

    expect(TestBed.inject(ThemeService).theme()).toBe('system');
  });

  it('applies a new theme to the page and remembers it', () => {
    const themes = TestBed.inject(ThemeService);

    themes.theme.set('dark');
    TestBed.tick();

    expect(document.documentElement.dataset['theme']).toBe('dark');
    expect(localStorage.getItem('tw-theme')).toBe('dark');

    themes.theme.set('system');
    TestBed.tick();

    expect(document.documentElement.dataset['theme']).toBeUndefined();
  });
});
