import { HttpClient } from '@angular/common/http';
import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';

import { I18n } from '../i18n/i18n';

/** The token usage of the organisation this month, as /api/usage returns it. */
export interface UsageReport {
  limit: number;
  used: number;
  remaining: number;
  days: {
    day: string;
    model: string;
    inputTokens: number;
    outputTokens: number;
    calls: number;
    estimated: boolean;
  }[];
}

/**
 * The tokens the organisation used this month (UTC), against its monthly
 * limit, per day and model. For admins and owners. Numbers only: no prompt
 * or answer is ever stored.
 */
@Component({
  selector: 'app-usage-card',
  imports: [DatePipe, DecimalPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="tw-card">
      <div class="tw-card__header">
        <h2>{{ t('usage.title') }}</h2>
      </div>
      @if (report(); as usage) {
        <div class="tw-card__body">
          <p class="totals">
            <span class="tw-num big">{{ usage.used | number: '1.0-0' : i18n.lang() }}</span>
            {{ t('usage.of', { limit: (usage.limit | number: '1.0-0' : i18n.lang()) ?? '' }) }}
          </p>
          <div
            class="bar"
            role="meter"
            [attr.aria-label]="t('usage.title')"
            aria-valuemin="0"
            [attr.aria-valuemax]="usage.limit"
            [attr.aria-valuenow]="usage.used"
          >
            <span [style.width.%]="percent()" [class.full]="usage.remaining <= 0"></span>
          </div>
          @if (usage.remaining <= 0) {
            <p class="tw-alert tw-alert--danger" role="alert">{{ t('usage.exhausted') }}</p>
          } @else {
            <p class="tw-muted help">
              {{ t('usage.left', { left: (usage.remaining | number: '1.0-0' : i18n.lang()) ?? '' }) }}
            </p>
          }
        </div>
        @if (usage.days.length > 0) {
          <div class="tw-table-wrap">
            <table class="tw-table">
              <thead>
                <tr>
                  <th scope="col">{{ t('usage.col.day') }}</th>
                  <th scope="col">{{ t('usage.col.model') }}</th>
                  <th scope="col">{{ t('usage.col.input') }}</th>
                  <th scope="col">{{ t('usage.col.output') }}</th>
                  <th scope="col">{{ t('usage.col.calls') }}</th>
                </tr>
              </thead>
              <tbody>
                @for (row of usage.days; track row.day + row.model) {
                  <tr>
                    <td class="tw-num">{{ row.day | date: 'mediumDate' : 'UTC' : i18n.lang() }}</td>
                    <td class="tw-mono">
                      {{ row.model }}
                      @if (row.estimated) {
                        <span class="tw-muted">({{ t('usage.estimated') }})</span>
                      }
                    </td>
                    <td class="tw-num">{{ row.inputTokens | number: '1.0-0' : i18n.lang() }}</td>
                    <td class="tw-num">{{ row.outputTokens | number: '1.0-0' : i18n.lang() }}</td>
                    <td class="tw-num">{{ row.calls }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else {
          <p class="tw-card__body tw-muted">{{ t('usage.none') }}</p>
        }
      } @else if (failed()) {
        <p class="tw-card__body tw-alert tw-alert--danger" role="alert">{{ t('org.error.unknown') }}</p>
      } @else {
        <p class="tw-card__body tw-muted">{{ t('findings.loading') }}</p>
      }
    </section>
  `,
  styles: `
    .totals {
      margin: 0 0 var(--tw-space-3);
      color: var(--tw-text-muted);
    }

    .big {
      color: var(--tw-text);
      font-size: var(--tw-text-xl);
      font-weight: 600;
    }

    .bar {
      height: 0.5rem;
      overflow: hidden;
      border-radius: 999px;
      background: var(--tw-surface-2);
    }

    .bar span {
      display: block;
      height: 100%;
      background: var(--tw-accent);
    }

    .bar span.full {
      background: var(--tw-critical);
    }

    .help {
      margin: var(--tw-space-3) 0 0;
      font-size: var(--tw-text-sm);
    }

    p.tw-alert {
      margin: var(--tw-space-3) 0 0;
    }
  `,
})
export class UsageCard {
  private readonly http = inject(HttpClient);
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;

  protected readonly report = signal<UsageReport | null>(null);
  protected readonly failed = signal(false);

  protected readonly percent = computed(() => {
    const usage = this.report();
    if (!usage || usage.limit <= 0) {
      return 100;
    }
    return Math.min(100, Math.round((usage.used / usage.limit) * 100));
  });

  constructor() {
    this.http.get<UsageReport>('/api/usage').subscribe({
      next: (usage) => this.report.set(usage),
      error: () => this.failed.set(true),
    });
  }
}
