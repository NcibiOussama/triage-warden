import { TestBed } from '@angular/core/testing';

import { ThemeService } from './theme';

describe('ThemeService', () => {
  beforeEach(() => {
    localStorage.clear();
    delete document.documentElement.dataset['theme'];
  });

  it('starts from the remembered theme', () => {
    localStorage.setItem('tw-theme', 'dark');

    expect(TestBed.inject(ThemeService).theme()).toBe('dark');
  });

  it('ignores a stored value that is not a known theme', () => {
    localStorage.setItem('tw-theme', '"><script>alert(1)</script>');

    expect(TestBed.inject(ThemeService).theme()).toBe('system');
  });
});
