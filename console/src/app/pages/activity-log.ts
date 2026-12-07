import { HttpClient } from '@angular/common/http';
import {
  Component,
  ElementRef,
  InjectionToken,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { MessageKey, en } from '../i18n/en';
import { I18n } from '../i18n/i18n';

type Level = 'INFO' | 'SUCCESS' | 'ERROR';

/** One step the platform took. Every value in it may come from outside. */
interface ActivityEvent {
  id: number;
  findingId: string | null;
  at: string;
  level: Level;
  code: string;
  params: Record<string, unknown>;
}

interface Line {
  id: number;
  time: string;
  level: Level;
  nested: boolean;
  text: string;
}

/** How often the log asks for new events while something is running. */
export const ACTIVITY_POLL_MS = new InjectionToken<number>('ACTIVITY_POLL_MS', {
  factory: () => 1500,
});

/**
 * The live log of a report, like the transcript of a terminal: what the
 * platform did, step by step, with the time of each step.
 */
@Component({
  selector: 'app-activity-log',
  template: `
    <details class="activity" open>
      <summary>
        <span>{{ t('activity.title') }}</span>
        @if (live()) {
          <span class="live"><span class="pulse" aria-hidden="true"></span>{{ t('activity.live') }}</span>
        }
      </summary>
      <p class="tw-muted help">{{ t('activity.help') }}</p>
      <ol #list class="log" role="log" aria-live="polite" [attr.aria-label]="t('activity.title')">
        @for (line of lines(); track line.id) {
          <li [class]="'line line--' + line.level" [class.line--nested]="line.nested">
            <time>{{ line.time }}</time>
            <span class="mark" aria-hidden="true">{{ mark(line) }}</span>
            <!-- Built from translated texts and outside values: shown as plain text. -->
            <span class="text">{{ line.text }}</span>
          </li>
        } @empty {
          <li class="line empty">{{ t('activity.empty') }}</li>
        }
      </ol>
    </details>
  `,
  styles: `
    .activity {
      border-top: 1px solid var(--tw-border);
      border-bottom: 1px solid var(--tw-border);
    }

    summary {
      display: flex;
      align-items: center;
      gap: var(--tw-space-3);
      padding: var(--tw-space-3) var(--tw-space-6);
      font-size: var(--tw-text-sm);
      font-weight: 600;
      cursor: pointer;
    }

    .help {
      padding: 0 var(--tw-space-6) var(--tw-space-2);
      font-size: var(--tw-text-xs);
    }

    .live {
      display: inline-flex;
      align-items: center;
      gap: var(--tw-space-2);
      color: var(--tw-success);
      font-size: var(--tw-text-xs);
      font-weight: 500;
    }

    .pulse {
      width: 0.5rem;
      height: 0.5rem;
      border-radius: 50%;
      background: currentColor;
      animation: pulse 1.2s ease-in-out infinite;
    }

    @keyframes pulse {
      50% {
        opacity: 0.3;
      }
    }

    .log {
      max-height: 18rem;
      margin: 0 var(--tw-space-6) var(--tw-space-4);
      padding: var(--tw-space-3) var(--tw-space-4);
      overflow-y: auto;
      border-radius: var(--tw-radius-md);
      background: var(--tw-surface-2);
      font-family: var(--tw-font-mono);
      font-size: var(--tw-text-xs);
      line-height: 1.7;
      list-style: none;
    }

    .line {
      display: grid;
      grid-template-columns: auto 1.25rem minmax(0, 1fr);
      gap: var(--tw-space-2);
    }

    .line--nested .text {
      padding-left: var(--tw-space-4);
    }

    time {
      color: var(--tw-text-muted);
    }

    .mark {
      text-align: center;
      color: var(--tw-text-muted);
    }

    .line--SUCCESS .mark {
      color: var(--tw-success);
    }

    .line--ERROR .mark,
    .line--ERROR .text {
      color: var(--tw-danger);
    }

    .text {
      overflow-wrap: anywhere;
    }

    .empty {
      display: block;
      color: var(--tw-text-muted);
    }
  `,
})
export class ActivityLog {
  private readonly http = inject(HttpClient);
  private readonly i18n = inject(I18n);
  private readonly pollMs = inject(ACTIVITY_POLL_MS);

  protected readonly t = this.i18n.t;

  readonly scanId = input.required<string>();
  /** True while a job of this report runs: the log then asks for news often. */
  readonly live = input(false);

  private readonly events = signal<ActivityEvent[]>([]);
  private readonly list = viewChild<ElementRef<HTMLElement>>('list');
  private loading = false;
  private loadedScan: string | null = null;

  protected readonly lines = computed<Line[]>(() => {
    // Read the language, so the log is translated again when it changes.
    this.i18n.lang();
    return this.events().map((event) => ({
      id: event.id,
      time: this.time(event.at),
      level: event.level,
      nested: event.findingId !== null && event.code !== 'triage.started',
      text: this.describe(event),
    }));
  });

  constructor() {
    effect((onCleanup) => {
      const scanId = this.scanId();
      const live = this.live();
      untracked(() => {
        if (scanId !== this.loadedScan) {
          this.loadedScan = scanId;
          this.events.set([]);
        }
        // Once more when a job ends, to catch its last events.
        this.load();
      });
      if (live) {
        const timer = setInterval(() => this.load(), this.pollMs);
        onCleanup(() => clearInterval(timer));
      }
    });

    // Keep the newest line in view.
    effect(() => {
      this.lines();
      const list = this.list()?.nativeElement;
      if (list) {
        queueMicrotask(() => (list.scrollTop = list.scrollHeight));
      }
    });
  }

  protected mark(line: Line): string {
    if (line.level === 'SUCCESS') {
      return '✓';
    }
    if (line.level === 'ERROR') {
      return '✕';
    }
    return line.nested ? '└' : '›';
  }

  private load(): void {
    if (this.loading) {
      return;
    }
    const scanId = this.scanId();
    const events = this.events();
    const after = events.length > 0 ? events[events.length - 1].id : 0;
    this.loading = true;
    this.http
      .get<ActivityEvent[]>(`/api/scans/${scanId}/activity`, { params: { after } })
      .subscribe({
        next: (fresh) => {
          this.loading = false;
          // The answer may arrive after the user chose another report.
          if (scanId === this.scanId() && fresh.length > 0) {
            this.events.update((known) => [...known, ...fresh]);
          }
        },
        error: () => (this.loading = false),
      });
  }

  private time(iso: string): string {
    const date = new Date(iso);
    return Number.isNaN(date.getTime())
      ? ''
      : new Intl.DateTimeFormat(this.i18n.lang(), { timeStyle: 'medium' }).format(date);
  }

  /** Turns an event into a sentence in the language of the user. */
  private describe(event: ActivityEvent): string {
    const key = `activity.${event.code}`;
    if (!(key in en)) {
      return this.t('activity.unknown');
    }
    const values: Record<string, string | number> = {};
    for (const [name, value] of Object.entries(event.params ?? {})) {
      values[name] = typeof value === 'number' ? value : String(value ?? '');
    }
    if (event.code === 'triage.verdict') {
      values['verdict'] = this.t(this.known(`verdict.${values['verdict']}`, 'verdict.NEEDS_REVIEW'));
    }
    if (event.code === 'triage.context') {
      const kind = this.known(`activity.kind.${values['kind']}`, 'activity.kind.snippet');
      values['what'] = this.t(kind, { lines: values['lines'] ?? 0 });
    }
    if ('reason' in values) {
      values['reason'] = event.code.startsWith('scan.')
        ? this.t(this.known(`scan.error.${values['reason']}`, 'scan.error.generic'))
        : this.t(this.known(`triage.error.${values['reason']}`, 'triage.error.generic'));
    }
    return this.t(key as MessageKey, values);
  }

  /** A key built from a value of the network is used only if it is ours. */
  private known(key: string, fallback: MessageKey): MessageKey {
    return key in en ? (key as MessageKey) : fallback;
  }
}
