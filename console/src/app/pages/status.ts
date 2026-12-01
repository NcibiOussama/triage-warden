import { HttpClient } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';

import { MessageKey } from '../i18n/en';
import { I18n } from '../i18n/i18n';

interface PlatformStatus {
  controlPlane: string;
  agentRuntime: { reachable: boolean; version: string | null };
}

type Load =
  | { state: 'loading' }
  | { state: 'loaded'; status: PlatformStatus }
  | { state: 'failed' };

type Health = 'up' | 'down' | 'checking' | 'unknown';

interface Row {
  name: MessageKey;
  technology: string;
  version: string | null;
  health: Health;
}

const LABELS: Record<Health, MessageKey> = {
  up: 'status.up',
  down: 'status.down',
  checking: 'status.checking',
  unknown: 'status.unknown',
};

const BADGES: Record<Health, string> = {
  up: 'tw-badge--success',
  down: 'tw-badge--critical',
  checking: '',
  unknown: '',
};

@Component({
  selector: 'app-status-page',
  template: `
    <header class="head">
      <div>
        <h1>{{ t('status.title') }}</h1>
        <p class="tw-muted">{{ t('status.subtitle') }}</p>
      </div>
      <button
        type="button"
        class="tw-btn"
        (click)="refresh()"
        [disabled]="load().state === 'loading'"
      >
        {{ t('status.checkAgain') }}
      </button>
    </header>

    <section class="tw-card" [attr.aria-label]="t('status.services')">
      <div class="tw-table-wrap">
        <table class="tw-table" aria-live="polite">
          <thead>
            <tr>
              <th scope="col">{{ t('status.col.service') }}</th>
              <th scope="col">{{ t('status.col.technology') }}</th>
              <th scope="col">{{ t('status.col.status') }}</th>
            </tr>
          </thead>
          <tbody>
            @for (row of rows(); track row.name) {
              <tr>
                <th scope="row">{{ t(row.name) }}</th>
                <td class="tw-muted">
                  @if (row.version) {
                    {{ t('status.version', { technology: row.technology, version: row.version }) }}
                  } @else {
                    {{ row.technology }}
                  }
                </td>
                <td>
                  <span class="tw-badge" [class]="badges[row.health]">
                    {{ t(labels[row.health]) }}
                  </span>
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    </section>
  `,
  styles: `
    .head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--tw-space-4);
      margin-bottom: var(--tw-space-6);
    }

    section {
      max-width: 48rem;
    }

    tbody th {
      font-weight: 500;
    }
  `,
})
export class StatusPage {
  private readonly http = inject(HttpClient);

  protected readonly t = inject(I18n).t;
  protected readonly labels = LABELS;
  protected readonly badges = BADGES;
  protected readonly load = signal<Load>({ state: 'loading' });

  protected readonly rows = computed<Row[]>(() => {
    const load = this.load();
    return [
      { name: 'status.console', technology: 'Angular', version: null, health: 'up' },
      {
        name: 'status.controlPlane',
        technology: 'Spring Boot',
        version: null,
        health: controlPlaneHealth(load),
      },
      agentRuntimeRow(load),
    ];
  });

  constructor() {
    this.refresh();
  }

  protected refresh(): void {
    this.load.set({ state: 'loading' });
    this.http.get<PlatformStatus>('/api/status').subscribe({
      next: (status) => this.load.set({ state: 'loaded', status }),
      error: () => this.load.set({ state: 'failed' }),
    });
  }
}

function controlPlaneHealth(load: Load): Health {
  switch (load.state) {
    case 'loading':
      return 'checking';
    case 'loaded':
      return 'up';
    case 'failed':
      return 'down';
  }
}

function agentRuntimeRow(load: Load): Row {
  const row = { name: 'status.agentRuntime' as const, technology: 'Python', version: null };
  switch (load.state) {
    case 'loading':
      return { ...row, health: 'checking' };
    case 'failed':
      // Only the control plane can reach the agent runtime, so we cannot know.
      return { ...row, health: 'unknown' };
    case 'loaded': {
      const { reachable, version } = load.status.agentRuntime;
      return reachable ? { ...row, version, health: 'up' } : { ...row, health: 'down' };
    }
  }
}
