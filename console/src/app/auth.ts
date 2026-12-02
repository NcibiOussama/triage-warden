import { HttpClient, HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { DOCUMENT } from '@angular/common';
import { Injectable, computed, inject, signal } from '@angular/core';
import { tap } from 'rxjs';

/** Owner > admin > reviewer > viewer: each role has the rights of the ones after it. */
export type Role = 'OWNER' | 'ADMIN' | 'REVIEWER' | 'VIEWER';

export const ROLES: readonly Role[] = ['OWNER', 'ADMIN', 'REVIEWER', 'VIEWER'];

/** One organisation of the user, with the user's role in it. */
export interface OrganisationSummary {
  id: string;
  name: string;
  role: Role;
  /** Suspended by a platform admin: only a notice is shown. */
  suspended?: boolean;
}

/** Who is logged in, as /api/me returns it. */
export interface Me {
  username: string;
  name: string | null;
  email: string | null;
  /** The organisation the user works in now; null when they have none yet. */
  organisation: OrganisationSummary | null;
  organisations: OrganisationSummary[];
  /** Runs the platform: sees the Platform page, no organisation data. */
  platformAdmin?: boolean;
}

/** unknown: the first check is running. */
export type AuthState = 'unknown' | 'signed-in' | 'signed-out';

/**
 * The login state of the console.
 *
 * The console never sees a token. The control plane keeps the tokens in its
 * session, and the browser only holds a session cookie that scripts cannot
 * read. So the console asks /api/me who is there: 200 means logged in, 401
 * means not.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly document = inject(DOCUMENT);

  readonly state = signal<AuthState>('unknown');
  readonly me = signal<Me | null>(null);
  readonly signingOut = signal(false);

  /** The role in the current organisation, or null. */
  readonly role = computed(() => this.me()?.organisation?.role ?? null);

  /**
   * True when the user's role is at least the given one. The interface uses
   * it to hide what the user may not do; the server checks every request
   * anyway, so hiding is for clarity, not for security.
   */
  can(role: Role): boolean {
    const mine = this.role();
    return mine !== null && ROLES.indexOf(mine) <= ROLES.indexOf(role);
  }

  /** Works in another organisation of the user, then reloads the page. */
  chooseOrganisation(organisationId: string): void {
    this.http.put('/api/me/organisation', { organisationId }).subscribe({
      // A full reload: every page loads the data of the new organisation.
      next: () => this.document.defaultView?.location.assign('/'),
      error: () => this.check(),
    });
  }

  check(): void {
    this.http.get<Me>('/api/me').subscribe({
      next: (me) => {
        this.me.set(me);
        this.state.set('signed-in');
      },
      error: () => this.signedOut(),
    });
  }

  /** Called when the control plane answers 401: the session has ended. */
  signedOut(): void {
    this.me.set(null);
    this.state.set('signed-out');
  }

  /** The address that starts the login, or the sign-up, on Keycloak. */
  loginUrl(lang: string, signUp = false): string {
    const params = new URLSearchParams({ lang });
    return '/oauth2/authorization/keycloak?' + (signUp ? 'signup&' : '') + params.toString();
  }

  /**
   * Ends the session here, then opens the Keycloak address that ends the
   * Keycloak session too. Angular adds the CSRF header to the POST.
   */
  signOut(): void {
    this.signingOut.set(true);
    this.http.post<{ redirectUrl?: string }>('/logout', null).subscribe({
      next: (answer) => this.document.defaultView?.location.assign(safeRedirect(answer, this.document)),
      // The session stays as it was: the button works again.
      error: () => this.signingOut.set(false),
    });
  }
}

/** Only an address on this site: never follow an answer to another site. */
function safeRedirect(answer: { redirectUrl?: string } | null, document: Document): string {
  const origin = document.defaultView?.location.origin ?? '';
  try {
    const url = new URL(answer?.redirectUrl ?? '/', origin);
    return url.origin === origin ? url.href : '/';
  } catch {
    return '/';
  }
}

/** A 401 from the API means the session has ended: show the sign-in page. */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const auth = inject(AuthService);
  return next(request).pipe(
    tap({
      error: (error: unknown) => {
        if (error instanceof HttpErrorResponse && error.status === 401 && request.url.startsWith('/api/')) {
          auth.signedOut();
        }
      },
    }),
  );
};
