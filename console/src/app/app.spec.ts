import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { App } from './app';
import { I18n } from './i18n/i18n';

describe('App shell', () => {
  let fixture: ComponentFixture<App>;
  let element: HTMLElement;
  let http: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    delete document.documentElement.dataset['theme'];
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(App);
    element = fixture.nativeElement as HTMLElement;
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  /** Answers the session check of the shell. */
  async function loggedInAs(me: object | null): Promise<void> {
    const check = http.expectOne('/api/me');
    if (me) {
      check.flush(me);
    } else {
      check.flush('', { status: 401, statusText: 'Unauthorized' });
    }
    await fixture.whenStable();
  }

  const ACME = { id: 'org-1', name: 'Acme', role: 'OWNER' };
  const ADA = {
    username: 'ada@example.test',
    name: 'Ada Lovelace',
    email: 'ada@example.test',
    organisation: ACME,
    organisations: [ACME],
  };

  function navigation(): (string | undefined)[] {
    return Array.from(element.querySelectorAll('nav a')).map((a) => a.textContent?.trim());
  }

  it('shows nothing but a status text while the session is checked', async () => {
    await fixture.whenStable();

    expect(element.querySelector('nav')).toBeNull();
    expect(element.querySelector('[role=status]')?.textContent).toContain('Checking your session');
    http.expectOne('/api/me');
  });

  it('shows the sign-in page to a visitor who is not logged in', async () => {
    await loggedInAs(null);

    expect(element.querySelector('nav')).toBeNull();
    expect(element.querySelector('h1')?.textContent).toContain('Sign in');
    expect(TestBed.inject(Title).getTitle()).toBe('Sign in · Triage Warden');
  });

  it('shows who is logged in and a sign-out button', async () => {
    await loggedInAs(ADA);

    expect(element.querySelector('.user__name')?.textContent).toContain('Ada Lovelace');
    expect(element.querySelector('.user__email')?.textContent).toContain('ada@example.test');
    expect(element.querySelector('.user button')?.textContent).toContain('Sign out');
  });

  it('asks a user without an organisation to create one', async () => {
    await loggedInAs({ ...ADA, organisation: null, organisations: [] });

    expect(element.querySelector('nav')).toBeNull();
    expect(element.querySelector('h1')?.textContent).toContain('Create your organisation');
  });

  it('shows the organisation in the side bar', async () => {
    await loggedInAs(ADA);

    expect(element.querySelector('.user__org')?.textContent).toContain('Acme');
  });

  it('shows the brand and the navigation', async () => {
    await loggedInAs(ADA);
    expect(element.querySelector('.brand')?.textContent).toContain('Triage Warden');
    expect(navigation()).toEqual(['Status', 'Findings', 'Projects', 'How it works', 'Organisation', 'Settings']);
  });

  it('applies the remembered theme at start-up', async () => {
    await loggedInAs(ADA);
    expect(document.documentElement.dataset['theme']).toBeUndefined();
  });

  it('shows the navigation in French when the language changes', async () => {
    await loggedInAs(ADA);
    TestBed.inject(I18n).lang.set('fr');
    await fixture.whenStable();

    expect(navigation()).toEqual(['État', 'Résultats', 'Projets', 'Fonctionnement', 'Organisation', 'Paramètres']);
    expect(element.querySelector('.skip')?.textContent).toContain('Aller au contenu');
  });

  it('shows a suspended organisation as a notice instead of the pages', async () => {
    await loggedInAs({ ...ADA, organisation: { ...ACME, suspended: true }, organisations: [{ ...ACME, suspended: true }] });

    expect(element.querySelector('nav')).toBeNull();
    expect(element.querySelector('h1')?.textContent).toContain('This organisation is suspended');
  });

  it('gives a platform admin without an organisation only the Platform page', async () => {
    await loggedInAs({ ...ADA, organisation: null, organisations: [], platformAdmin: true });

    expect(navigation()).toEqual(['Platform', 'Settings']);
    expect(element.querySelector('.user__platform')?.textContent).toContain('Platform admin');
  });
});
