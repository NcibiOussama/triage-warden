import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';

import { I18n } from '../i18n/i18n';

/** How often a model was right on the reviewed findings of the organisation. */
export interface ModelAccuracy {
  model: string;
  providerName: string;
  reviewed: number;
  confirmed: number;
  missedVulnerabilities: number;
  falseAlarms: number;
  undecided: number;
}

/**
 * The accuracy of each model on the organisation's own code, from the
 * verdicts its reviewers confirmed or corrected. The most important number is
 * the missed real vulnerabilities: they are shown apart, in red when not zero.
 */
@Component({
  selector: 'app-model-accuracy',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="tw-card">
      <div class="tw-card__header">
        <h2>{{ t('accuracy.title') }}</h2>
      </div>
      <p class="tw-card__body tw-muted help">{{ t('accuracy.help') }}</p>
      @if (rows(); as list) {
        @if (list.length === 0) {
          <p class="tw-card__body tw-muted">{{ t('accuracy.empty') }}</p>
        } @else {
          <div class="tw-table-wrap">
            <table class="tw-table">
              <thead>
                <tr>
                  <th scope="col">{{ t('accuracy.col.model') }}</th>
                  <th scope="col">{{ t('accuracy.col.reviewed') }}</th>
                  <th scope="col">{{ t('accuracy.col.confirmed') }}</th>
                  <th scope="col">{{ t('accuracy.col.missed') }}</th>
                  <th scope="col">{{ t('accuracy.col.falseAlarms') }}</th>
                  <th scope="col">{{ t('accuracy.col.undecided') }}</th>
                </tr>
              </thead>
              <tbody>
                @for (row of list; track row.model) {
                  <tr>
                    <td>
                      <span class="tw-mono">{{ row.model }}</span>
                      <span class="tw-muted provider">{{ row.providerName }}</span>
                    </td>
                    <td class="tw-num">{{ row.reviewed }}</td>
                    <td class="tw-num">{{ row.confirmed }} ({{ percent(row.confirmed, row.reviewed) }}%)</td>
                    <td class="tw-num" [class.missed]="row.missedVulnerabilities > 0">{{ row.missedVulnerabilities }}</td>
                    <td class="tw-num">{{ row.falseAlarms }}</td>
                    <td class="tw-num">{{ row.undecided }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      } @else if (failed()) {
        <p class="tw-card__body tw-alert tw-alert--danger" role="alert">{{ t('org.error.unknown') }}</p>
      } @else {
        <p class="tw-card__body tw-muted">{{ t('findings.loading') }}</p>
      }
    </section>
  `,
  styles: `
    .help {
      margin: 0;
      font-size: var(--tw-text-sm);
    }

    .provider {
      display: block;
      font-size: var(--tw-text-xs);
    }

    .missed {
      color: var(--tw-critical);
      font-weight: 600;
    }
  `,
})
export class ModelAccuracyCard {
  private readonly http = inject(HttpClient);
  protected readonly t = inject(I18n).t;

  protected readonly rows = signal<ModelAccuracy[] | null>(null);
  protected readonly failed = signal(false);

  constructor() {
    this.http.get<ModelAccuracy[]>('/api/reviews/accuracy').subscribe({
      next: (rows) => this.rows.set(rows),
      error: () => this.failed.set(true),
    });
  }

  protected percent(part: number, whole: number): number {
    return whole === 0 ? 0 : Math.round((part / whole) * 100);
  }
}
