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

@Component({
  imports: [],
  selector: 'app-root',
  styleUrl: './app.css',
  templateUrl: './app.html',
})
export class App {
  private readonly http = inject(HttpClient);

  protected readonly labels = LABELS;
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
