import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { DOCUMENT, DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';

import { MessageKey, en } from '../i18n/en';
import { I18n } from '../i18n/i18n';

/** A Git host account connected to the organisation (roadmap B4a GitHub, B4b GitLab). */
export interface GitConnection {
  id: string;
  provider: 'GITHUB' | 'GITLAB';
  accountLogin: string;
  accountType: string;
  /** GitLab only: the server, and when the token stops working (null: never). */
  baseUrl: string | null;
  tokenExpiresAt: string | null;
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
 * GitLab has no app to install: the admin gives a read-only access token,
 * which the server checks with GitLab and stores encrypted.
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
          }
          @if (view.connections.length === 0) {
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
                    @if (connection.provider === 'GITLAB') {
                      <span class="tw-muted small"> GitLab · {{ host(connection.baseUrl) }} · {{ connection.accountType }}</span>
                      @if (connection.tokenExpiresAt; as expires) {
                        <br />
                        <span class="git-expiry" [class.tw-badge]="expired(expires)" [class.tw-badge--critical]="expired(expires)"
                              [class.tw-muted]="!expired(expires)" [class.small]="!expired(expires)">
                          {{ t(expired(expires) ? 'git.gitlab.expired' : 'git.gitlab.expires', {
                            date: (expires | date: 'mediumDate' : 'UTC' : i18n.lang()) ?? expires }) }}
                        </span>
                      }
                    } @else {
                      <span class="tw-muted small"> GitHub · {{ connection.accountType }}</span>
                    }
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
        <div class="tw-card__body">
          @if (hasProvider('GITHUB')) {
            <p class="tw-muted small">{{ t('git.uninstallHint') }}</p>
          }
          @if (hasProvider('GITLAB')) {
            <p class="tw-muted small">{{ t('git.gitlab.revokeHint') }}</p>
          }
        </div>
      }
      <form class="tw-card__body git-gitlab" (submit)="connectGitLab($event)">
        <h3>{{ t('git.gitlab.title') }}</h3>
        <p class="tw-muted small">{{ t('git.gitlab.help') }}</p>
        <div class="tw-field">
          <label for="gitlab-address">{{ t('git.gitlab.address') }}</label>
          <input id="gitlab-address" class="tw-input" type="url" maxlength="255" autocomplete="off"
                 [value]="gitlabAddress()" (input)="gitlabAddress.set($any($event.target).value)" />
          <span class="tw-field__help">{{ t('git.gitlab.addressHelp') }}</span>
        </div>
        <div class="tw-field">
          <label for="gitlab-token">{{ t('git.gitlab.token') }}</label>
          <input id="gitlab-token" class="tw-input" type="password" maxlength="255" autocomplete="off"
                 spellcheck="false" [value]="gitlabToken()" (input)="gitlabToken.set($any($event.target).value)" />
          <span class="tw-field__help">{{ t('git.gitlab.tokenHelp') }}</span>
        </div>
        <button type="submit" class="tw-btn tw-btn--primary tw-btn--sm git-gitlab-connect"
                [disabled]="savingGitLab() || !gitlabToken().trim()">
          {{ t(savingGitLab() ? 'git.gitlab.checking' : 'git.gitlab.connect') }}
        </button>
      </form>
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
  protected readonly gitlabAddress = signal('https://gitlab.com');
  protected readonly gitlabToken = signal('');
  protected readonly savingGitLab = signal(false);
  private readonly providers = computed(() => new Set(this.overview()?.connections.map((c) => c.provider) ?? []));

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

  /** Sends the token to our server only; it is checked with GitLab there, then stored encrypted. */
  protected connectGitLab(event: Event): void {
    event.preventDefault();
    if (this.savingGitLab() || !this.gitlabToken().trim()) {
      return;
    }
    this.savingGitLab.set(true);
    this.error.set(null);
    this.result.set(null);
    this.http
      .post<GitConnection>('/api/git/gitlab', { baseUrl: this.gitlabAddress().trim(), token: this.gitlabToken().trim() })
      .subscribe({
        next: () => {
          this.savingGitLab.set(false);
          // The token is not kept in the page once saved.
          this.gitlabToken.set('');
          this.connected.set(true);
          this.result.set('git.result.gitlab_connected');
          this.load();
        },
        error: (failure: HttpErrorResponse) => {
          this.savingGitLab.set(false);
          this.error.set(gitError(failure));
        },
      });
  }

  protected hasProvider(provider: GitConnection['provider']): boolean {
    return this.providers().has(provider);
  }

  protected host(baseUrl: string | null): string {
    try {
      return baseUrl ? new URL(baseUrl).host : '';
    } catch {
      return baseUrl ?? '';
    }
  }

  protected expired(date: string): boolean {
    return date < new Date().toISOString().slice(0, 10);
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
