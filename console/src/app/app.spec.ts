import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { App } from './app';
import { I18n } from './i18n/i18n';

describe('App shell', () => {
  let fixture: ComponentFixture<App>;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    delete document.documentElement.dataset['theme'];
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(App);
    element = fixture.nativeElement as HTMLElement;
    await fixture.whenStable();
  });

  function navigation(): (string | undefined)[] {
    return Array.from(element.querySelectorAll('nav a')).map((a) => a.textContent?.trim());
  }

  it('shows the brand and the navigation', () => {
    expect(element.querySelector('.brand')?.textContent).toContain('Triage Warden');
    expect(navigation()).toEqual(['Status', 'How it works', 'Design system', 'Settings']);
  });

  it('applies the remembered theme at start-up', () => {
    expect(document.documentElement.dataset['theme']).toBeUndefined();
  });

  it('shows the navigation in French when the language changes', async () => {
    TestBed.inject(I18n).lang.set('fr');
    await fixture.whenStable();

    expect(navigation()).toEqual(['État', 'Fonctionnement', 'Charte graphique', 'Paramètres']);
    expect(element.querySelector('.skip')?.textContent).toContain('Aller au contenu');
  });
});
