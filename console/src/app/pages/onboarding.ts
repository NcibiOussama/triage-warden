import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';

import { AuthService } from '../auth';
import { MessageKey } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { Logo } from '../logo';
import { organisationError } from './organisation-errors';

/**
 * The first screen of a user who belongs to no organisation: create one (and
 * become its owner), or open the invitation link a colleague sent.
 */
@Component({
  selector: 'app-onboarding',
  imports: [Logo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main id="main" class="lone" tabindex="-1">
      <div class="panel">
        <div class="brand">
          <app-logo [size]="40" />
          <span class="tw-wordmark"><span>Triage</span> Warden</span>
        </div>

        <h1>{{ t('onboarding.title') }}</h1>
        <p class="tw-muted">{{ t('onboarding.subtitle') }}</p>

        <form (submit)="create($event)" novalidate>
          <div class="tw-field">
            <label for="org-name">{{ t('onboarding.name') }}</label>
            <input
              id="org-name"
              class="tw-input"
              maxlength="80"
              autocomplete="organization"
              [value]="name()"
              (input)="name.set($any($event.target).value)"
            />
            <span class="tw-field__help">{{ t('onboarding.nameHelp') }}</span>
          </div>
          <button type="submit" class="tw-btn tw-btn--primary" [disabled]="creating()">
            {{ t(creating() ? 'onboarding.creating' : 'onboarding.create') }}
          </button>
          @if (error(); as message) {
            <p class="tw-alert tw-alert--danger" role="alert">{{ t(message) }}</p>
          }
        </form>

        <p class="note tw-muted">{{ t('onboarding.invited') }}</p>

        <div class="footer">
          <span class="tw-muted">{{ auth.me()?.email }}</span>
          <button
            type="button"
            class="tw-btn tw-btn--ghost tw-btn--sm"
            [disabled]="auth.signingOut()"
            (click)="auth.signOut()"
          >
            {{ t('auth.signOut') }}
          </button>
        </div>
      </div>
    </main>
  `,
  styleUrl: './lone-panel.css',
})
export class OnboardingPage {
  private readonly http = inject(HttpClient);
  protected readonly auth = inject(AuthService);
  protected readonly t = inject(I18n).t;

  protected readonly name = signal('');
  protected readonly creating = signal(false);
  protected readonly error = signal<MessageKey | null>(null);

  protected create(event: Event): void {
    event.preventDefault();
    if (!this.name().trim()) {
      this.error.set('org.error.name_required');
      return;
    }
    this.creating.set(true);
    this.error.set(null);
    this.http.post('/api/organisations', { name: this.name() }).subscribe({
      next: () => this.auth.check(),
      error: (error: unknown) => {
        this.creating.set(false);
        this.error.set(organisationError(error));
      },
    });
  }
}
