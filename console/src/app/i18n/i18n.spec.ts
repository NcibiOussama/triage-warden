import { TestBed } from '@angular/core/testing';

import { en } from './en';
import { fr } from './fr';
import { I18n } from './i18n';

describe('I18n', () => {
  beforeEach(() => localStorage.clear());

  it('translates a key in the current language', () => {
    const i18n = TestBed.inject(I18n);

    expect(i18n.t('nav.settings')).toBe('Settings');

    i18n.lang.set('fr');

    expect(i18n.t('nav.settings')).toBe('Paramètres');
  });

  it('fills in the values of a text', () => {
    const i18n = TestBed.inject(I18n);

    expect(i18n.t('settings.llm.keyEnding', { last4: '9f3a' })).toBe('Ends with 9f3a');
  });

  it('sets the language of the page and remembers it', () => {
    const i18n = TestBed.inject(I18n);

    i18n.lang.set('fr');
    TestBed.tick();

    expect(document.documentElement.lang).toBe('fr');
    expect(localStorage.getItem('tw-lang')).toBe('fr');
  });

  it('starts from the remembered language', () => {
    localStorage.setItem('tw-lang', 'fr');

    expect(TestBed.inject(I18n).lang()).toBe('fr');
  });

  it('ignores a stored value that is not a known language', () => {
    localStorage.setItem('tw-lang', '../../etc/passwd');

    expect(TestBed.inject(I18n).lang()).toBe('en');
  });

  it('keeps the same placeholders in French as in English', () => {
    const placeholders = (text: string) => (text.match(/\{\w+\}/g) ?? []).sort();

    for (const key of Object.keys(en) as (keyof typeof en)[]) {
      expect(placeholders(fr[key]), key).toEqual(placeholders(en[key]));
      expect(fr[key].trim(), key).not.toBe('');
    }
  });
});
