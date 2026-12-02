import { HttpClient } from '@angular/common/http';
import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';

import { MessageKey, en } from '../i18n/en';
import { I18n } from '../i18n/i18n';

/** One line of the audit trail, as the server returns it. */
export interface AuditEntry {
  id: number;
  at: string;
  actor: string;
  action: string;
  target: string | null;
  details: Record<string, string | number | boolean>;
  ip: string | null;
}

const PAGE = 50;
const ROLES = ['OWNER', 'ADMIN', 'REVIEWER', 'VIEWER'];
const AGENT_RUNTIME = 'agent-runtime';

/**
 * The audit trail of the organisation, newest first: who did what, when.
 * For owners. The server keeps it append-only; this card only reads it.
 * Every value comes from the server and is shown as plain text.
 */
@Component({
  selector: 'app-audit-log',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="tw-card">
      <div class="tw-card__header">
        <h2>{{ t('audit.title') }}</h2>
      </div>
      <p class="tw-card__body tw-muted help">{{ t('audit.help') }}</p>
      @if (entries(); as list) {
        @if (list.length === 0) {
          <p class="tw-card__body tw-muted">{{ t('audit.empty') }}</p>
        } @else {
          <div class="tw-table-wrap">
            <table class="tw-table">
              <thead>
                <tr>
                  <th scope="col">{{ t('audit.col.when') }}</th>
                  <th scope="col">{{ t('audit.col.who') }}</th>
                  <th scope="col">{{ t('audit.col.what') }}</th>
                </tr>
              </thead>
              <tbody>
                @for (entry of list; track entry.id) {
                  <tr>
                    <td class="when tw-num">
                      {{ entry.at | date: 'medium' : undefined : i18n.lang() }}
                      @if (entry.ip) {
                        <span class="tw-muted ip">{{ entry.ip }}</span>
                      }
                    </td>
                    <td>{{ entry.actor === agentRuntime ? t('audit.agentRuntime') : entry.actor }}</td>
                    <td>{{ describe(entry) }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
          @if (more()) {
            <div class="tw-card__body">
              <button type="button" class="tw-btn tw-btn--sm" [disabled]="loading()" (click)="older()">
                {{ t('audit.older') }}
              </button>
            </div>
          }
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

    .when {
      white-space: nowrap;
    }

    .ip {
      display: block;
      font-family: var(--tw-font-mono);
      font-size: var(--tw-text-xs);
    }
  `,
})
export class AuditLogCard {
  private readonly http = inject(HttpClient);
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;
  protected readonly agentRuntime = AGENT_RUNTIME;

  protected readonly entries = signal<AuditEntry[] | null>(null);
  protected readonly more = signal(false);
  protected readonly loading = signal(false);
  protected readonly failed = signal(false);

  constructor() {
    this.load(null);
  }

  protected older(): void {
    const list = this.entries();
    if (list && list.length > 0) {
      this.load(list[list.length - 1].id);
    }
  }

  /** The sentence for a line, in the user's language; an unknown action shows its code. */
  protected describe(entry: AuditEntry): string {
    const key = `audit.${entry.action}`;
    if (!(key in en)) {
      return entry.target ? `${entry.action}: ${entry.target}` : entry.action;
    }
    const values: Record<string, string | number> = { target: entry.target ?? '' };
    for (const [name, value] of Object.entries(entry.details)) {
      values[name] =
        typeof value === 'string' && ROLES.includes(value) ? this.t(`role.${value}` as MessageKey) : String(value);
    }
    return this.t(key as MessageKey, values);
  }

  private load(before: number | null): void {
    this.loading.set(true);
    const query = before === null ? '' : `?before=${before}`;
    this.http.get<AuditEntry[]>(`/api/organisation/audit${query}`).subscribe({
      next: (page) => {
        this.entries.set([...(before === null ? [] : (this.entries() ?? [])), ...page]);
        this.more.set(page.length === PAGE);
        this.loading.set(false);
      },
      error: () => {
        this.failed.set(true);
        this.loading.set(false);
      },
    });
  }
}
