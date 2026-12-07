import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { DOCUMENT, DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { MessageKey, en } from '../i18n/en';
import { I18n } from '../i18n/i18n';

/** A Git host account connected to the organisation (roadmap B4a). */
export interface GitConnection {
  id: string;
  provider: string;
  accountLogin: string;
  accountType: string;
  createdBy: string;
  createdAt: string;
}

export interface GitOverview {
  githubEnabled: boolean;
  connections: GitConnection[];
}

/**
 * The GitHub accounts connected to the organisation, for admins. "Connect
 * GitHub" opens GitHub's install page for our App; GitHub sends the admin
 * back to /api/git/github/callback, which returns here with ?git=<result>.
 */
@Component({
  selector: 'app-git-connections',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="tw-card">
      <div class="tw-card__header">
        <h2>{{ t('git.title') }}</h2>
        @if (overview()?.githubEnabled) {
          <button type="button" class="tw-btn tw-btn--primary tw-btn--sm git-connect" [disabled]="opening()"
                  (click)="connect()">
            {{ t('git.connect') }}
          </button>
        }
      </div>
      <div class="tw-card__body">
        <p class="tw-muted">{{ t('git.help') }}</p>
        @if (result(); as message) {
          <p class="tw-alert git-result" [class.tw-alert--danger]="!connected()" role="status">{{ t(message) }}</p>
        }
        @if (error(); as message) {
          <p class="tw-alert tw-alert--danger" role="alert">{{ t(message) }}</p>
        }
        @if (overview(); as view) {
          @if (!view.githubEnabled) {
            <p class="tw-muted git-disabled">{{ t('git.disabled') }}</p>
          } @else if (view.connections.length === 0) {
            <p class="tw-muted git-none">{{ t('git.none') }}</p>
          }
        }
      </div>
      @if (overview()?.connections?.length) {
        <div class="tw-table-wrap">
          <table class="tw-table">
            <thead>
              <tr>
                <th scope="col">{{ t('git.col.account') }}</th>
                <th scope="col">{{ t('git.col.by') }}</th>
                <th scope="col"><span class="tw-sr-only">{{ t('git.col.actions') }}</span></th>
              </tr>
            </thead>
            <tbody>
              @for (connection of overview()!.connections; track connection.id) {
                <tr>
                  <td>
                    <code>{{ connection.accountLogin }}</code>
                    <span class="tw-muted small"> GitHub · {{ connection.accountType }}</span>
                  </td>
                  <td class="tw-muted small">
                    {{ connection.createdBy }}, {{ connection.createdAt | date: 'mediumDate' : undefined : i18n.lang() }}
                  </td>
                  <td>
                    @if (confirming() === connection.id) {
                      <button type="button" class="tw-btn tw-btn--danger tw-btn--sm git-confirm"
                              (click)="disconnect(connection)">
                        {{ t('git.confirmDisconnect') }}
                      </button>
                      <button type="button" class="tw-btn tw-btn--sm" (click)="confirming.set(null)">
                        {{ t('findings.cancel') }}
                      </button>
                    } @else {
                      <button type="button" class="tw-btn tw-btn--ghost tw-btn--sm git-disconnect"
                              (click)="confirming.set(connection.id)">
                        {{ t('git.disconnect') }}
                      </button>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
        <p class="tw-card__body tw-muted small">{{ t('git.uninstallHint') }}</p>
      }
    </section>
  `,
})
export class GitConnectionsCard {
  private readonly http = inject(HttpClient);
  private readonly document = inject(DOCUMENT);
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;

  protected readonly overview = signal<GitOverview | null>(null);
  protected readonly error = signal<MessageKey | null>(null);
  protected readonly result = signal<MessageKey | null>(null);
  protected readonly connected = signal(false);
  protected readonly opening = signal(false);
  protected readonly confirming = signal<string | null>(null);

  constructor() {
    // The answer of the GitHub install, passed back in the address.
    const git = inject(ActivatedRoute).snapshot.queryParamMap.get('git');
    if (git) {
      this.connected.set(git === 'connected' || git === 'updated');
      const key = `git.result.${git}`;
      this.result.set(key in en ? (key as MessageKey) : 'git.result.failed');
    }
    this.load();
  }

  protected connect(): void {
    this.opening.set(true);
    this.error.set(null);
    this.http.post<{ url: string }>('/api/git/github/install', {}).subscribe({
      next: ({ url }) => {
        // Only GitHub's own install page: the address comes from our server, checked anyway.
        if (/^https:\/\/github\.com\//.test(url) || /^http:\/\/(localhost|127\.0\.0\.1)[:/]/.test(url)) {
          this.document.location.assign(url);
        } else {
          this.opening.set(false);
          this.error.set('git.error.generic');
        }
      },
      error: (failure: HttpErrorResponse) => {
        this.opening.set(false);
        this.error.set(gitError(failure));
      },
    });
  }

  protected disconnect(connection: GitConnection): void {
    this.confirming.set(null);
    this.http.delete(`/api/git/connections/${connection.id}`).subscribe({
      next: () => this.load(),
      error: (failure: HttpErrorResponse) => {
        this.error.set(gitError(failure));
        this.load();
      },
    });
  }

  private load(): void {
    this.http.get<GitOverview>('/api/git/connections').subscribe({
      next: (overview) => this.overview.set(overview),
      error: () => this.error.set('git.error.generic'),
    });
  }
}

/** Turns a server answer into a translation key, with a safe fallback. */
export function gitError(failure: HttpErrorResponse): MessageKey {
  const body: unknown = failure.error;
  const code = typeof body === 'object' && body !== null && 'code' in body ? String(body.code) : '';
  const key = `git.error.${code}`;
  return key in en ? (key as MessageKey) : 'git.error.generic';
}
