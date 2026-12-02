import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';

import { AuthService } from '../auth';
import { I18n } from '../i18n/i18n';
import { Logo } from '../logo';

/**
 * Shown instead of the shell when the current organisation is suspended by a
 * platform admin. The member can switch to another organisation or sign out.
 */
@Component({
  selector: 'app-suspended',
  imports: [Logo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main id="main" class="lone" tabindex="-1">
      <div class="panel">
        <div class="brand">
          <app-logo [size]="40" />
          <span class="tw-wordmark"><span>Triage</span> Warden</span>
        </div>

        <h1>{{ t('suspended.title') }}</h1>
        <p class="tw-muted" role="alert">
          {{ t('suspended.text', { name: auth.me()?.organisation?.name ?? '' }) }}
        </p>

        @if (others().length > 0) {
          <div class="tw-field others">
            <label for="other-org">{{ t('suspended.other') }}</label>
            <select id="other-org" class="tw-input" (change)="auth.chooseOrganisation($any($event.target).value)">
              <option value="" selected disabled></option>
              @for (org of others(); track org.id) {
                <option [value]="org.id">{{ org.name }}</option>
              }
            </select>
          </div>
        }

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
  styles: `
    .others {
      margin-top: var(--tw-space-6);
    }
  `,
})
export class SuspendedPage {
  protected readonly auth = inject(AuthService);
  protected readonly t = inject(I18n).t;

  /** The other organisations of the user that are not suspended. */
  protected readonly others = computed(() => {
    const me = this.auth.me();
    return (me?.organisations ?? []).filter((org) => org.id !== me?.organisation?.id && !org.suspended);
  });
}
