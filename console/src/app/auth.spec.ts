import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { DOCUMENT } from '@angular/common';
import { TestBed } from '@angular/core/testing';

import { AuthService, authInterceptor } from './auth';

describe('AuthService', () => {
  let auth: AuthService;
  let http: HttpTestingController;
  let assign: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    assign = vi.fn();
    // A fake window, so a test never navigates away.
    const fakeDocument = {
      defaultView: { location: { origin: 'https://app.example.test', assign } },
    } as unknown as Document;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: DOCUMENT, useValue: fakeDocument },
      ],
    });
    auth = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('is signed in when /api/me answers', () => {
    auth.check();
    http.expectOne('/api/me').flush({ username: 'u', name: 'U', email: 'u@example.test' });

    expect(auth.state()).toBe('signed-in');
    expect(auth.me()?.email).toBe('u@example.test');
  });

  it('is signed out when /api/me answers 401', () => {
    auth.check();
    http.expectOne('/api/me').flush('', { status: 401, statusText: 'Unauthorized' });

    expect(auth.state()).toBe('signed-out');
    expect(auth.me()).toBeNull();
  });

  it('goes back to the sign-in page when any API call answers 401', () => {
    auth.state.set('signed-in');
    TestBed.inject(HttpClient).get('/api/scans').subscribe({ error: () => undefined });
    http.expectOne('/api/scans').flush('', { status: 401, statusText: 'Unauthorized' });

    expect(auth.state()).toBe('signed-out');
  });

  it('stays signed in on other errors', () => {
    auth.state.set('signed-in');
    TestBed.inject(HttpClient).get('/api/scans').subscribe({ error: () => undefined });
    http.expectOne('/api/scans').flush('', { status: 500, statusText: 'Server Error' });

    expect(auth.state()).toBe('signed-in');
  });

  it('builds the login and sign-up addresses with the language', () => {
    expect(auth.loginUrl('fr')).toBe('/oauth2/authorization/keycloak?lang=fr');
    expect(auth.loginUrl('en', true)).toBe('/oauth2/authorization/keycloak?signup&lang=en');
  });

  it('signs out with a POST, then opens the Keycloak address', () => {
    auth.signOut();
    const request = http.expectOne('/logout');
    expect(request.request.method).toBe('POST');
    request.flush({ redirectUrl: 'https://app.example.test/auth/realms/x/protocol/openid-connect/logout?a=1' });

    expect(assign).toHaveBeenCalledWith(
      'https://app.example.test/auth/realms/x/protocol/openid-connect/logout?a=1',
    );
  });

  it('never follows a sign-out answer to another site', () => {
    auth.signOut();
    http.expectOne('/logout').flush({ redirectUrl: 'https://evil.example/steal' });

    expect(assign).toHaveBeenCalledWith('/');
  });

  it('lets the user try again when the sign-out fails', () => {
    auth.signOut();
    expect(auth.signingOut()).toBe(true);
    http.expectOne('/logout').flush('', { status: 403, statusText: 'Forbidden' });

    expect(auth.signingOut()).toBe(false);
    expect(assign).not.toHaveBeenCalled();
  });
});
