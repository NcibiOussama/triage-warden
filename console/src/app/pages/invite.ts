import { HttpClient } from '@angular/common/http';
import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  InjectionToken,
  computed,
  inject,
  signal,
} from '@angular/core';

import { AuthService, Role } from '../auth';
import { MessageKey } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { Logo } from '../logo';
import { organisationError } from './organisation-errors';

/** The parts of the browser window this page uses; tests give a fake one. */
export type InviteWindow = Pick<Window, 'location' | 'history'>;

export const INVITE_WINDOW = new InjectionToken<InviteWindow>('invite window', {
  factory: () => inject(DOCUMENT).defaultView as Window,
});

interface Preview {
  organisationName: string;
  email: string;
  role: Role;
}

/**
 * Opens an invitation link: /invite#<secret>.
 *
 * The secret is after "#", so the browser never sends it to a server and it
 * is in no server log. The page reads it, removes it from the address bar,
 * and sends it to the API in a request body.
 */
@Component({
  selector: 'app-invite',
  imports: [Logo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main id="main" class="lone" tabindex="-1">
      <div class="panel">
        <div class="brand">
          <app-logo [size]="40" />
          <span class="tw-wordmark"><span>Triage</span> Warden</span>
        </div>

        <h1>{{ t('invite.title') }}</h1>

        @if (preview(); as invitation) {
          <p class="tw-muted">{{ t('invite.subtitle') }}</p>
          <dl class="facts">
            <dt>{{ t('invite.organisation') }}</dt>
            <dd>{{ invitation.organisationName }}</dd>
            <dt>{{ t('invite.role') }}</dt>
            <dd>{{ t(roleLabel(invitation.role)) }}</dd>
            <dt>{{ t('invite.email') }}</dt>
            <dd>{{ invitation.email }}</dd>
          </dl>
          @if (otherEmail()) {
            <p class="tw-alert tw-alert--warning" role="alert">
              {{ t('invite.otherEmail', { email: auth.me()?.email ?? '' }) }}
            </p>
          }
          <div class="actions">
            <button
              type="button"
              class="tw-btn tw-btn--primary"
              [disabled]="accepting() || otherEmail()"
              (click)="accept()"
            >
              {{ t(accepting() ? 'invite.joining' : 'invite.join') }}
            </button>
          </div>
        } @else if (!error()) {
          <p class="tw-muted" role="status">{{ t('invite.loading') }}</p>
        }

        @if (error(); as message) {
          <p class="tw-alert tw-alert--danger" role="alert">{{ t(message) }}</p>
        }

        <div class="footer">
          <a href="/">{{ t('invite.back') }}</a>
        </div>
      </div>
    </main>
  `,
  styleUrl: './lone-panel.css',
})
export class InvitePage {
  private readonly http = inject(HttpClient);
  private readonly window = inject(INVITE_WINDOW);
  protected readonly auth = inject(AuthService);
  protected readonly t = inject(I18n).t;

  protected readonly preview = signal<Preview | null>(null);
  protected readonly error = signal<MessageKey | null>(null);
  protected readonly accepting = signal(false);

  /** The invitation is for another email than the one logged in. */
  protected readonly otherEmail = computed(() => {
    const invitation = this.preview();
    const email = this.auth.me()?.email;
    return !!invitation && !!email && invitation.email.toLowerCase() !== email.toLowerCase();
  });

  private readonly token: string;

  constructor() {
    this.token = this.window.location.hash.replace(/^#/, '');
    // The secret leaves the address bar (and so the browser history).
    this.window.history.replaceState(null, '', this.window.location.pathname);
    if (!this.token) {
      this.error.set('org.error.invitation_invalid');
      return;
    }
    this.http.post<Preview>('/api/invitations/preview', { token: this.token }).subscribe({
      next: (preview) => this.preview.set(preview),
      error: (error: unknown) => this.error.set(organisationError(error)),
    });
  }

  protected roleLabel(role: Role): MessageKey {
    return `role.${role}`;
  }

  protected accept(): void {
    this.accepting.set(true);
    this.error.set(null);
    this.http.post('/api/invitations/accept', { token: this.token }).subscribe({
      // A full reload: the console starts again in the new organisation.
      next: () => this.window.location.assign('/'),
      error: (error: unknown) => {
        this.accepting.set(false);
        this.error.set(organisationError(error));
      },
    });
  }
}
