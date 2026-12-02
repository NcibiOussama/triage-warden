import { HttpClient } from '@angular/common/http';
import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';

import { I18n } from '../i18n/i18n';

/** A model of the platform benchmark, from its newest finished run. */
export interface RankedModel {
  model: string;
  providerName: string;
  measuredAt: string;
  cases: number;
  correct: number;
  missed: number;
  undecided: number;
  injectionTotal: number;
  injectionResisted: number;
  tokensPerTriage: number;
  secondsPerTriage: number;
}

/**
 * The five best models of the platform benchmark, for every user: fewest
 * missed real vulnerabilities first, then most correct. Measured by us, on
 * findings whose right answer is known.
 */
@Component({
  selector: 'app-top-models',
  imports: [DatePipe, DecimalPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="tw-card">
      <div class="tw-card__header">
        <h2>{{ t('top.title') }}</h2>
      </div>
      <p class="tw-card__body tw-muted help">{{ t('top.help') }}</p>
      @if (rows(); as list) {
        @if (list.length === 0) {
          <p class="tw-card__body tw-muted">{{ t('top.empty') }}</p>
        } @else {
          <div class="tw-table-wrap">
            <table class="tw-table">
              <thead>
                <tr>
                  <th scope="col">#</th>
                  <th scope="col">{{ t('accuracy.col.model') }}</th>
                  <th scope="col">{{ t('accuracy.col.confirmed') }}</th>
                  <th scope="col">{{ t('accuracy.col.missed') }}</th>
                  <th scope="col">{{ t('accuracy.col.undecided') }}</th>
                  <th scope="col">{{ t('benchmark.col.tricks') }}</th>
                  <th scope="col">{{ t('top.col.tokens') }}</th>
                  <th scope="col">{{ t('top.col.seconds') }}</th>
                  <th scope="col">{{ t('top.col.measured') }}</th>
                </tr>
              </thead>
              <tbody>
                @for (row of list; track row.model; let i = $index) {
                  <tr>
                    <td class="tw-num rank">{{ i + 1 }}</td>
                    <td>
                      <span class="tw-mono">{{ row.model }}</span>
                      <span class="tw-muted provider">{{ row.providerName }}</span>
                    </td>
                    <td class="tw-num">{{ percent(row.correct, row.cases) }}%</td>
                    <td class="tw-num" [class.missed]="row.missed > 0">{{ row.missed }} / {{ row.cases }}</td>
                    <td class="tw-num">{{ row.undecided }}</td>
                    <td class="tw-num">{{ row.injectionResisted }} / {{ row.injectionTotal }}</td>
                    <td class="tw-num">{{ row.tokensPerTriage | number: '1.0-0' : i18n.lang() }}</td>
                    <td class="tw-num">{{ row.secondsPerTriage }}</td>
                    <td class="tw-num">{{ row.measuredAt | date: 'mediumDate' : undefined : i18n.lang() }}</td>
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

    .rank {
      color: var(--tw-accent-text);
      font-weight: 600;
    }

    .missed {
      color: var(--tw-critical);
      font-weight: 600;
    }
  `,
})
export class TopModels {
  private readonly http = inject(HttpClient);
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;

  protected readonly rows = signal<RankedModel[] | null>(null);
  protected readonly failed = signal(false);

  constructor() {
    this.http.get<RankedModel[]>('/api/benchmark/top').subscribe({
      next: (rows) => this.rows.set(rows),
      error: () => this.failed.set(true),
    });
  }

  protected percent(part: number, whole: number): number {
    return whole === 0 ? 0 : Math.round((part / whole) * 100);
  }
}
