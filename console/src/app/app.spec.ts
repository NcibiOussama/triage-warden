import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { App } from './app';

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

  it('shows the brand and the navigation', () => {
    expect(element.querySelector('.brand')?.textContent).toContain('Triage Warden');
    const links = Array.from(element.querySelectorAll('nav a')).map((a) => a.textContent?.trim());
    expect(links).toEqual(['Status', 'How it works', 'Design system']);
  });

  it('follows the system theme by default', () => {
    expect(document.documentElement.dataset['theme']).toBeUndefined();
    expect(element.querySelector('.theme')?.textContent).toContain('System');
  });

  it('switches the theme, applies it to the page and remembers it', async () => {
    const button = element.querySelector<HTMLButtonElement>('.theme')!;

    button.click();
    await fixture.whenStable();

    expect(document.documentElement.dataset['theme']).toBe('light');
    expect(localStorage.getItem('tw-theme')).toBe('light');
    expect(button.textContent).toContain('Light');

    button.click();
    await fixture.whenStable();

    expect(document.documentElement.dataset['theme']).toBe('dark');
  });
});
