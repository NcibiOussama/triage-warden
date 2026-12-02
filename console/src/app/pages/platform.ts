import { HttpClient } from '@angular/common/http';
import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';

import { MessageKey } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { BenchmarkAdmin } from './benchmark-admin';
import { organisationError } from './organisation-errors';

interface OrganisationUsage {
  id: string;
  name: string;
  createdAt: string;
  suspended: boolean;
  members: number;
  owners: string[];
  reports: number;
  findings: number;
  triages: number;
  llmCalls30Days: number;
  lastActivity: string | null;
  tokensThisMonth: number;
  monthlyTokenLimit: number;
  ownLimit: boolean;
}

interface PlatformSummary {
  organisations: number;
  suspended: number;
  people: number;
  reports: number;
  llmCalls30Days: number;
}

/**
 * The platform admin console: every organisation, as counts only, and
 * suspending or resuming one. The server sends no content of any
 * organisation, and checks the platform-admin role on every call.
 */
@Component({
  selector: 'app-platform-page',
  imports: [DatePipe, DecimalPipe, BenchmarkAdmin],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header>
      <h1>{{ t('platform.title') }}</h1>
      <p class="tw-muted">{{ t('platform.subtitle') }}</p>
    </header>

    @if (error(); as message) {
      <p class="tw-alert tw-alert--danger" role="alert">{{ t(message) }}</p>
    }

    @if (summary(); as totals) {
      <dl class="metrics">
        <div><dt>{{ t('platform.organisations') }}</dt><dd class="tw-num">{{ totals.organisations }}</dd></div>
        <div><dt>{{ t('platform.suspendedCount') }}</dt><dd class="tw-num">{{ totals.suspended }}</dd></div>
        <div><dt>{{ t('platform.people') }}</dt><dd class="tw-num">{{ totals.people }}</dd></div>
        <div><dt>{{ t('platform.reports') }}</dt><dd class="tw-num">{{ totals.reports }}</dd></div>
        <div><dt>{{ t('platform.llmCalls') }}</dt><dd class="tw-num">{{ totals.llmCalls30Days }}</dd></div>
      </dl>
    }

    <section class="tw-card">
      <div class="tw-card__header">
        <h2>{{ t('platform.organisations') }}</h2>
      </div>
      <p class="tw-card__body tw-muted help">{{ t('platform.suspendHelp') }}</p>
      @if (organisations(); as list) {
        <div class="tw-table-wrap">
          <table class="tw-table">
            <thead>
              <tr>
                <th scope="col">{{ t('platform.col.organisation') }}</th>
                <th scope="col">{{ t('platform.col.created') }}</th>
                <th scope="col">{{ t('platform.col.members') }}</th>
                <th scope="col">{{ t('platform.reports') }}</th>
                <th scope="col">{{ t('platform.col.findings') }}</th>
                <th scope="col">{{ t('platform.col.triages') }}</th>
                <th scope="col">{{ t('platform.llmCalls') }}</th>
                <th scope="col">{{ t('platform.col.tokens') }}</th>
                <th scope="col">{{ t('platform.col.lastActivity') }}</th>
                <th scope="col">{{ t('platform.col.status') }}</th>
                <th scope="col"><span class="tw-sr-only">{{ t('org.col.actions') }}</span></th>
              </tr>
            </thead>
            <tbody>
              @for (org of list; track org.id) {
                <tr>
                  <td>
                    <span class="name">{{ org.name }}</span>
                    <span class="tw-muted owners">{{ t('platform.owners', { owners: org.owners.join(', ') }) }}</span>
                  </td>
                  <td class="tw-num">{{ org.createdAt | date: 'mediumDate' : undefined : i18n.lang() }}</td>
                  <td class="tw-num">{{ org.members }}</td>
                  <td class="tw-num">{{ org.reports }}</td>
                  <td class="tw-num">{{ org.findings }}</td>
                  <td class="tw-num">{{ org.triages }}</td>
                  <td class="tw-num">{{ org.llmCalls30Days }}</td>
                  <td class="tw-num tokens">
                    @if (editing() === org.id) {
                      <form class="limit" (submit)="saveLimit($event, org)" novalidate>
                        <input
                          class="tw-input tw-input--sm"
                          type="number"
                          min="0"
                          step="1"
                          [attr.aria-label]="t('platform.limitOf', { name: org.name })"
                          [value]="limitInput()"
                          (input)="limitInput.set($any($event.target).value)"
                        />
                        <button type="submit" class="tw-btn tw-btn--sm">{{ t('platform.saveLimit') }}</button>
                        <button type="button" class="tw-btn tw-btn--ghost tw-btn--sm" (click)="setLimit(org, null)">
                          {{ t('platform.defaultLimit') }}
                        </button>
                      </form>
                    } @else {
                      {{ org.tokensThisMonth | number: '1.0-0' : i18n.lang() }} /
                      {{ org.monthlyTokenLimit | number: '1.0-0' : i18n.lang() }}
                      @if (!org.ownLimit) {
                        <span class="tw-muted">({{ t('platform.default') }})</span>
                      }
                      <button type="button" class="tw-btn tw-btn--ghost tw-btn--sm" (click)="editLimit(org)">
                        {{ t('platform.setLimit') }}
                      </button>
                    }
                  </td>
                  <td class="tw-num">
                    @if (org.lastActivity) {
                      {{ org.lastActivity | date: 'medium' : undefined : i18n.lang() }}
                    } @else {
                      {{ t('platform.never') }}
                    }
                  </td>
                  <td>
                    <span class="tw-badge" [class]="org.suspended ? 'tw-badge--critical' : 'tw-badge--success'">
                      {{ t(org.suspended ? 'platform.suspended' : 'platform.active') }}
                    </span>
                  </td>
                  <td class="actions">
                    @if (org.suspended) {
                      <button type="button" class="tw-btn tw-btn--sm" (click)="act(org, 'resume')">
                        {{ t('platform.resume') }}
                      </button>
                    } @else if (confirming() === org.id) {
                      <button type="button" class="tw-btn tw-btn--danger tw-btn--sm" (click)="act(org, 'suspend')">
                        {{ t('platform.confirmSuspend') }}
                      </button>
                      <button type="button" class="tw-btn tw-btn--sm" (click)="confirming.set(null)">
                        {{ t('findings.cancel') }}
                      </button>
                    } @else {
                      <button type="button" class="tw-btn tw-btn--ghost tw-btn--sm" (click)="confirming.set(org.id)">
                        {{ t('platform.suspend') }}
                      </button>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      } @else if (!error()) {
        <p class="tw-card__body tw-muted">{{ t('findings.loading') }}</p>
      }
    </section>

    <app-benchmark-admin />
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--tw-space-6);
      max-width: 80rem;
    }

    header h1 {
      margin: 0 0 var(--tw-space-2);
    }

    header p,
    .help {
      margin: 0;
    }

    .help {
      font-size: var(--tw-text-sm);
    }

    .metrics {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr));
      gap: var(--tw-space-3);
      margin: 0;
    }

    .metrics div {
      padding: var(--tw-space-4);
      border: 1px solid var(--tw-border);
      border-radius: var(--tw-radius-md);
      background: var(--tw-surface);
    }

    .metrics dt {
      color: var(--tw-text-muted);
      font-size: var(--tw-text-sm);
    }

    .metrics dd {
      margin: var(--tw-space-1) 0 0;
      font-size: var(--tw-text-xl);
      font-weight: 600;
    }

    .name {
      font-weight: 600;
    }

    .owners {
      display: block;
      font-size: var(--tw-text-xs);
    }

    td.tokens {
      white-space: nowrap;
    }

    .limit {
      display: flex;
      gap: var(--tw-space-2);
      align-items: center;
    }

    .limit .tw-input {
      width: 9rem;
    }

    .tw-input--sm {
      min-height: 2rem;
      padding-block: 0;
    }

    td.actions {
      text-align: right;
      white-space: nowrap;
    }

    td.actions .tw-btn + .tw-btn {
      margin-left: var(--tw-space-2);
    }
  `,
})
export class PlatformPage {
  private readonly http = inject(HttpClient);
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;

  protected readonly organisations = signal<OrganisationUsage[] | null>(null);
  protected readonly summary = signal<PlatformSummary | null>(null);
  protected readonly confirming = signal<string | null>(null);
  protected readonly error = signal<MessageKey | null>(null);
  protected readonly editing = signal<string | null>(null);
  protected readonly limitInput = signal('');

  constructor() {
    this.load();
  }

  protected act(org: OrganisationUsage, action: 'suspend' | 'resume'): void {
    this.confirming.set(null);
    this.error.set(null);
    this.http.post<OrganisationUsage>(`/api/platform/organisations/${org.id}/${action}`, null).subscribe({
      next: () => this.load(),
      error: (error: unknown) => this.error.set(organisationError(error)),
    });
  }

  protected editLimit(org: OrganisationUsage): void {
    this.limitInput.set(String(org.monthlyTokenLimit));
    this.editing.set(org.id);
  }

  protected saveLimit(event: Event, org: OrganisationUsage): void {
    event.preventDefault();
    const value = Number(this.limitInput());
    if (!Number.isInteger(value) || value < 0) {
      this.error.set('org.error.limit_invalid');
      return;
    }
    this.setLimit(org, value);
  }

  /** A number of tokens per month, or null to go back to the default limit. */
  protected setLimit(org: OrganisationUsage, monthlyTokens: number | null): void {
    this.error.set(null);
    this.http.put(`/api/platform/organisations/${org.id}/limit`, { monthlyTokens }).subscribe({
      next: () => {
        this.editing.set(null);
        this.load();
      },
      error: (error: unknown) => this.error.set(organisationError(error)),
    });
  }

  private load(): void {
    this.http.get<OrganisationUsage[]>('/api/platform/organisations').subscribe({
      next: (list) => this.organisations.set(list),
      error: () => this.error.set('platform.loadFailed'),
    });
    this.http.get<PlatformSummary>('/api/platform/summary').subscribe({
      next: (totals) => this.summary.set(totals),
      error: () => this.error.set('platform.loadFailed'),
    });
  }
}
