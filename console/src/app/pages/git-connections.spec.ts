import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';

import { I18n } from '../i18n/i18n';
import { GitConnectionsCard } from './git-connections';

const CONNECTION = {
  id: 'c1',
  provider: 'GITHUB',
  accountLogin: 'acme',
  accountType: 'Organization',
  baseUrl: null,
  tokenExpiresAt: null,
  createdBy: 'ada@example.test',
  createdAt: '2026-12-07T10:00:00Z',
};

const GITLAB = {
  id: 'c2',
  provider: 'GITLAB',
  accountLogin: 'veridocs-bot',
  accountType: 'Bot',
  baseUrl: 'https://gitlab.example.com',
  tokenExpiresAt: '2020-01-31',
  createdBy: 'ada@example.test',
  createdAt: '2026-12-07T10:00:00Z',
};

describe('GitConnectionsCard', () => {
  let fixture: ComponentFixture<GitConnectionsCard>;
  let http: HttpTestingController;
  let element: HTMLElement;

  async function open(git: string | null = null): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [GitConnectionsCard],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(git ? { git } : {}) } } },
      ],
    }).compileComponents();
    TestBed.inject(I18n).lang.set('en');
    fixture = TestBed.createComponent(GitConnectionsCard);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  }

  afterEach(() => http.verify());

  it('says when GitHub is not set up on the platform', async () => {
    await open();
    http.expectOne('/api/git/connections').flush({ githubEnabled: false, connections: [] });
    await fixture.whenStable();

    expect(element.querySelector('.git-disabled')!.textContent).toContain('GitHub is not set up');
    expect(element.querySelector('.git-connect')).toBeNull();
  });

  it('lists the connected accounts and disconnects one after a confirmation', async () => {
    await open();
    http.expectOne('/api/git/connections').flush({ githubEnabled: true, connections: [CONNECTION] });
    await fixture.whenStable();
    expect(element.textContent).toContain('acme');

    element.querySelector<HTMLButtonElement>('.git-disconnect')!.click();
    await fixture.whenStable();
    element.querySelector<HTMLButtonElement>('.git-confirm')!.click();
    http.expectOne({ method: 'DELETE', url: '/api/git/connections/c1' }).flush(null);
    http.expectOne('/api/git/connections').flush({ githubEnabled: true, connections: [] });
    await fixture.whenStable();
    expect(element.querySelector('.git-none')!.textContent).toContain('No Git account connected.');
  });

  it('shows the answer of GitHub after the install, with a safe fallback', async () => {
    await open('connected');
    http.expectOne('/api/git/connections').flush({ githubEnabled: true, connections: [CONNECTION] });
    await fixture.whenStable();
    expect(element.querySelector('.git-result')!.textContent).toContain('GitHub is connected.');
    TestBed.resetTestingModule();

    await open('<script>');
    http.expectOne('/api/git/connections').flush({ githubEnabled: true, connections: [] });
    await fixture.whenStable();
    expect(element.querySelector('.git-result')!.textContent).toContain('The connection to GitHub failed.');
  });

  it('explains a refused install start', async () => {
    await open();
    http.expectOne('/api/git/connections').flush({ githubEnabled: true, connections: [] });
    await fixture.whenStable();

    element.querySelector<HTMLButtonElement>('.git-connect')!.click();
    http
      .expectOne({ method: 'POST', url: '/api/git/github/install' })
      .flush({ code: 'github_disabled' }, { status: 503, statusText: 'Unavailable' });
    await fixture.whenStable();
    expect(element.querySelector('[role=alert]')!.textContent).toContain('GitHub is not set up');
  });

  it('connects GitLab with a token, then forgets the token in the page', async () => {
    await open();
    http.expectOne('/api/git/connections').flush({ githubEnabled: false, connections: [] });
    await fixture.whenStable();
    const token = element.querySelector<HTMLInputElement>('#gitlab-token')!;
    expect(token.type).toBe('password');
    const address = element.querySelector<HTMLInputElement>('#gitlab-address')!;
    address.value = 'https://gitlab.example.com ';
    address.dispatchEvent(new Event('input'));
    token.value = ' glpat-abc ';
    token.dispatchEvent(new Event('input'));
    await fixture.whenStable();

    element.querySelector<HTMLButtonElement>('.git-gitlab-connect')!.click();
    const request = http.expectOne({ method: 'POST', url: '/api/git/gitlab' });
    expect(request.request.body).toEqual({ baseUrl: 'https://gitlab.example.com', token: 'glpat-abc' });
    request.flush(GITLAB, { status: 201, statusText: 'Created' });
    http.expectOne('/api/git/connections').flush({ githubEnabled: false, connections: [GITLAB] });
    await fixture.whenStable();

    expect(element.querySelector('.git-result')!.textContent).toContain('GitLab is connected.');
    expect(element.querySelector<HTMLInputElement>('#gitlab-token')!.value).toBe('');
    expect(element.textContent).toContain('GitLab · gitlab.example.com · Bot');
    expect(element.querySelector('.git-expiry')!.textContent).toContain('Token expired on');
    expect(element.textContent).toContain('also revoke the token on GitLab');
  });

  it('explains why GitLab refused a token', async () => {
    await open();
    http.expectOne('/api/git/connections').flush({ githubEnabled: false, connections: [] });
    await fixture.whenStable();
    const token = element.querySelector<HTMLInputElement>('#gitlab-token')!;
    token.value = 'glpat-writer';
    token.dispatchEvent(new Event('input'));
    await fixture.whenStable();

    element.querySelector<HTMLButtonElement>('.git-gitlab-connect')!.click();
    http
      .expectOne({ method: 'POST', url: '/api/git/gitlab' })
      .flush({ code: 'token_too_powerful' }, { status: 400, statusText: 'Bad Request' });
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('could change things on GitLab');
  });
});
