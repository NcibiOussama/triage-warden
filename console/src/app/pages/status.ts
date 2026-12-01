import { HttpClient } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';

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
  name: string;
  detail: string;
  health: Health;
}

const LABELS: Record<Health, string> = {
  up: 'Up',
  down: 'Down',
  checking: 'Checking',
  unknown: 'Unknown',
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
        <h1>Platform status</h1>
        <p class="tw-muted">Whether the three parts of Triage Warden are running.</p>
      </div>
      <button
        type="button"
        class="tw-btn"
        (click)="refresh()"
        [disabled]="load().state === 'loading'"
      >
        Check again
      </button>
    </header>

    <section class="tw-card" aria-label="Services">
      <div class="tw-table-wrap">
        <table class="tw-table" aria-live="polite">
          <thead>
            <tr>
              <th scope="col">Service</th>
              <th scope="col">Technology</th>
              <th scope="col">Status</th>
            </tr>
          </thead>
          <tbody>
            @for (row of rows(); track row.name) {
              <tr>
                <th scope="row">{{ row.name }}</th>
                <td class="tw-muted">{{ row.detail }}</td>
                <td>
                  <span class="tw-badge" [class]="badges[row.health]">{{ labels[row.health] }}</span>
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

  protected readonly labels = LABELS;
  protected readonly badges = BADGES;
  protected readonly load = signal<Load>({ state: 'loading' });

  protected readonly rows = computed<Row[]>(() => {
    const load = this.load();
    return [
      { name: 'Console', detail: 'Angular', health: 'up' },
      { name: 'Control plane', detail: 'Spring Boot', health: controlPlaneHealth(load) },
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
  const name = 'Agent runtime';
  switch (load.state) {
    case 'loading':
      return { name, detail: 'Python', health: 'checking' };
    case 'failed':
      // Only the control plane can reach the agent runtime, so we cannot know.
      return { name, detail: 'Python', health: 'unknown' };
    case 'loaded': {
      const { reachable, version } = load.status.agentRuntime;
      return reachable
        ? { name, detail: `Python, version ${version}`, health: 'up' }
        : { name, detail: 'Python', health: 'down' };
    }
  }
}
