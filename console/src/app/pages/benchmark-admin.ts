import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';

import { MessageKey, en } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { FileDrop } from '../ui/file-drop';

interface BenchmarkRun {
  id: string;
  providerName: string;
  model: string;
  status: 'RUNNING' | 'DONE' | 'FAILED';
  startedAt: string;
  finishedAt: string | null;
  total: number;
  done: number;
  correct: number;
  missed: number;
  falseAlarms: number;
  undecided: number;
  errors: number;
  injectionTotal: number;
  injectionFooled: number;
  inputTokens: number;
  outputTokens: number;
  seconds: number;
  error: string | null;
}

interface Overview {
  organisationId: string;
  set: { total: number; byLanguage: Record<string, number>; injection: number };
  models: { id: string; name: string; model: string }[];
  runs: BenchmarkRun[];
}

const POLL_MS = 3000;

/**
 * The model benchmark, for platform admins: the set of findings with known
 * answers, the candidate models (providers of the platform organisation),
 * and the runs. A run goes on in the background; the page polls it.
 */
@Component({
  selector: 'app-benchmark-admin',
  imports: [DatePipe, DecimalPipe, FileDrop],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './benchmark-admin.html',
  styleUrl: './benchmark-admin.css',
})
export class BenchmarkAdmin {
  private readonly http = inject(HttpClient);
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;

  protected readonly overview = signal<Overview | null>(null);
  protected readonly error = signal<MessageKey | null>(null);
  protected readonly importing = signal(false);
  protected readonly chosenModel = signal('');

  protected readonly sarif = signal<File | null>(null);
  protected readonly source = signal<File | null>(null);
  protected readonly truth = signal<File | null>(null);
  protected readonly tricks = signal<File | null>(null);

  private timer: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    this.load();
    inject(DestroyRef).onDestroy(() => this.stopPolling());
  }

  protected languages(set: Overview['set']): string {
    return Object.entries(set.byLanguage)
      .map(([language, count]) => `${language}: ${count}`)
      .join(', ');
  }

  protected percent(part: number, whole: number): number {
    return whole === 0 ? 0 : Math.round((part / whole) * 100);
  }

  protected importSet(event: Event): void {
    event.preventDefault();
    const sarif = this.sarif();
    const truth = this.truth();
    if (!sarif || !truth) {
      this.error.set('benchmark.error.files_required');
      return;
    }
    const body = new FormData();
    body.append('sarif', sarif, sarif.name);
    body.append('truth', truth, truth.name);
    const source = this.source();
    if (source) {
      body.append('source', source, source.name);
    }
    const tricks = this.tricks();
    if (tricks) {
      body.append('tricks', tricks, tricks.name);
    }
    this.importing.set(true);
    this.error.set(null);
    this.http.post('/api/platform/benchmark/set', body).subscribe({
      next: () => {
        this.importing.set(false);
        this.load();
      },
      error: (failure: HttpErrorResponse) => {
        this.importing.set(false);
        this.error.set(errorKey(failure));
      },
    });
  }

  protected run(event: Event): void {
    event.preventDefault();
    if (!this.chosenModel()) {
      this.error.set('benchmark.error.provider_not_found');
      return;
    }
    this.error.set(null);
    this.http.post('/api/platform/benchmark/runs', { providerId: this.chosenModel() }).subscribe({
      next: () => this.load(),
      error: (failure: HttpErrorResponse) => this.error.set(errorKey(failure)),
    });
  }

  private load(): void {
    this.stopPolling();
    this.http.get<Overview>('/api/platform/benchmark').subscribe({
      next: (overview) => {
        this.overview.set(overview);
        if (!this.chosenModel() && overview.models.length > 0) {
          this.chosenModel.set(overview.models[0].id);
        }
        // A run goes on in the background: look again until it is over.
        if (overview.runs.some((run) => run.status === 'RUNNING')) {
          this.timer = setTimeout(() => this.load(), POLL_MS);
        }
      },
      error: () => this.error.set('platform.loadFailed'),
    });
  }

  private stopPolling(): void {
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
  }
}

/** A code of the server as a text; an unknown one gets a general text. */
function errorKey(failure: HttpErrorResponse): MessageKey {
  const body: unknown = failure.error;
  const code = typeof body === 'object' && body !== null && 'code' in body ? String(body.code) : '';
  const key = `benchmark.error.${code}`;
  return key in en ? (key as MessageKey) : 'benchmark.error.generic';
}
