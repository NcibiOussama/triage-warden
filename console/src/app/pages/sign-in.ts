import { DOCUMENT } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { AuthService } from '../auth';
import { I18n, LANGUAGES } from '../i18n/i18n';
import { Logo } from '../logo';

/**
 * The page for a visitor who is not logged in. The buttons are plain links:
 * the login itself happens on Keycloak, never in this page.
 */
@Component({
  selector: 'app-sign-in',
  imports: [Logo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main id="main" class="sign-in" tabindex="-1">
      <div class="panel">
        <div class="brand">
          <app-logo [size]="40" />
          <span class="tw-wordmark"><span>Triage</span> Warden</span>
        </div>

        <h1>{{ t('signIn.title') }}</h1>
        <p class="tw-muted">{{ t('signIn.subtitle') }}</p>

        <div class="actions">
          <a class="tw-btn tw-btn--primary" [href]="auth.loginUrl(i18n.lang())">{{ t('signIn.button') }}</a>
          <a class="tw-btn tw-btn--ghost" [href]="auth.loginUrl(i18n.lang(), true)">
            {{ t('signIn.create') }}
          </a>
        </div>

        @if (onInvitePage) {
          <p class="tw-alert" role="status">{{ t('signIn.invitation') }}</p>
        }

        <p class="note tw-muted">{{ t('signIn.note') }}</p>

        <div class="languages" role="group" [attr.aria-label]="t('settings.language')">
          @for (language of languages; track language.code) {
            <button
              type="button"
              class="tw-btn tw-btn--ghost tw-btn--sm"
              [attr.aria-pressed]="language.code === i18n.lang()"
              [attr.lang]="language.code"
              (click)="i18n.lang.set(language.code)"
            >
              {{ language.name }}
            </button>
          }
        </div>
      </div>
    </main>
  `,
  styles: `
    .sign-in {
      display: grid;
      place-items: center;
      min-height: 100dvh;
      padding: var(--tw-space-6);
    }

    .sign-in:focus {
      outline: none;
    }

    /* The amber line of the shell stays at the top here too. */
    .sign-in::before {
      content: '';
      position: fixed;
      inset: 0 0 auto 0;
      height: 3px;
      background: var(--tw-accent);
    }

    .panel {
      width: min(100%, 26rem);
      padding: var(--tw-space-8);
      border: 1px solid var(--tw-border);
      border-radius: var(--tw-radius-lg);
      background: var(--tw-surface);
    }

    .brand {
      display: flex;
      align-items: center;
      gap: var(--tw-space-3);
      margin-bottom: var(--tw-space-8);
      color: var(--tw-text);
    }

    h1 {
      margin: 0 0 var(--tw-space-2);
    }

    .actions {
      display: flex;
      flex-direction: column;
      gap: var(--tw-space-3);
      margin-top: var(--tw-space-6);
    }

    .actions a {
      justify-content: center;
      text-decoration: none;
    }

    .note {
      margin: var(--tw-space-6) 0 0;
      font-size: var(--tw-text-sm);
    }

    .languages {
      display: flex;
      gap: var(--tw-space-2);
      margin-top: var(--tw-space-6);
      padding-top: var(--tw-space-4);
      border-top: 1px solid var(--tw-border);
    }

    .languages [aria-pressed='true'] {
      color: var(--tw-text);
      box-shadow: inset 0 -2px 0 var(--tw-accent);
    }
  `,
})
export class SignInPage {
  protected readonly auth = inject(AuthService);
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly languages = LANGUAGES;
  protected readonly onInvitePage = inject(DOCUMENT).location.pathname === '/invite';

  constructor() {
    if (this.onInvitePage) {
      // Not signed in yet: the invitation secret leaves the address bar and the
      // history. The person opens the link again after signing in.
      const view = inject(DOCUMENT).defaultView;
      view?.history.replaceState(null, '', view.location.pathname);
    }
  }
}
