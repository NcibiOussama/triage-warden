import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18n } from '../i18n/i18n';
import { SignInPage } from './sign-in';

describe('SignInPage', () => {
  let fixture: ComponentFixture<SignInPage>;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [SignInPage],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    TestBed.inject(I18n).lang.set('en');
    fixture = TestBed.createComponent(SignInPage);
    element = fixture.nativeElement as HTMLElement;
    await fixture.whenStable();
  });

  function links(): (string | null)[] {
    return Array.from(element.querySelectorAll('.actions a')).map((a) => a.getAttribute('href'));
  }

  it('links to the login and the sign-up on Keycloak, with no password field here', () => {
    expect(links()).toEqual([
      '/oauth2/authorization/keycloak?lang=en',
      '/oauth2/authorization/keycloak?signup&lang=en',
    ]);
    expect(element.querySelector('input[type=password]')).toBeNull();
  });

  it('switches to French, also for the Keycloak pages', async () => {
    const french = Array.from(element.querySelectorAll<HTMLButtonElement>('.languages button')).find(
      (button) => button.lang === 'fr',
    )!;
    french.click();
    await fixture.whenStable();

    expect(element.querySelector('h1')?.textContent).toContain('Connexion');
    expect(links()[0]).toBe('/oauth2/authorization/keycloak?lang=fr');
    expect(french.getAttribute('aria-pressed')).toBe('true');
  });
});
