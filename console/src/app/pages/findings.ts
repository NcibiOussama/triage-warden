import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';

import { MessageKey, en } from '../i18n/en';
import { I18n } from '../i18n/i18n';

type Severity = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';

interface Scan {
  id: string;
  name: string;
  tool: string;
  importedAt: string;
  critical: number;
  high: number;
  medium: number;
  low: number;
  total: number;
}

interface Finding {
  id: string;
  ruleId: string;
  message: string;
  severity: Severity;
  filePath: string | null;
  startLine: number | null;
}

interface FindingPage {
  items: Finding[];
  total: number;
  page: number;
  size: number;
}

const API = '/api/scans';
const PAGE_SIZE = 50;
const MAX_FILE_BYTES = 10 * 1024 * 1024;

const SEVERITIES: readonly { severity: Severity; label: MessageKey; badge: string; count: keyof Scan }[] = [
  { severity: 'CRITICAL', label: 'severity.critical', badge: 'tw-badge--critical', count: 'critical' },
  { severity: 'HIGH', label: 'severity.high', badge: 'tw-badge--high', count: 'high' },
  { severity: 'MEDIUM', label: 'severity.medium', badge: 'tw-badge--medium', count: 'medium' },
  { severity: 'LOW', label: 'severity.low', badge: 'tw-badge--low', count: 'low' },
];

/**
 * Lists the findings of an imported scanner report.
 *
 * Everything in a report is text written by someone else (rule names,
 * messages, file paths). It is shown with {{ }}, which Angular always treats
 * as plain text, never as HTML.
 */
@Component({
  selector: 'app-findings-page',
  templateUrl: './findings.html',
  styleUrl: './findings.css',
})
export class FindingsPage {
  private readonly http = inject(HttpClient);
  private readonly i18n = inject(I18n);

  protected readonly t = this.i18n.t;
  protected readonly severities = SEVERITIES;

  protected readonly scans = signal<Scan[]>([]);
  protected readonly selectedId = signal<string | null>(null);
  protected readonly page = signal<FindingPage | null>(null);
  protected readonly loadState = signal<'loading' | 'loaded' | 'failed'>('loading');
  protected readonly file = signal<File | null>(null);
  protected readonly importing = signal(false);
  protected readonly error = signal<MessageKey | null>(null);
  protected readonly confirmingDelete = signal(false);

  protected readonly selected = computed(
    () => this.scans().find((scan) => scan.id === this.selectedId()) ?? null,
  );

  protected readonly pages = computed(() => {
    const page = this.page();
    return page ? Math.max(1, Math.ceil(page.total / page.size)) : 1;
  });

  constructor() {
    this.loadScans(null);
  }

  protected count(scan: Scan, key: keyof Scan): number {
    return scan[key] as number;
  }

  protected badge(severity: Severity): string {
    return SEVERITIES.find((entry) => entry.severity === severity)?.badge ?? '';
  }

  protected label(severity: Severity): MessageKey {
    return SEVERITIES.find((entry) => entry.severity === severity)?.label ?? 'severity.medium';
  }

  protected date(iso: string): string {
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) {
      return '';
    }
    return new Intl.DateTimeFormat(this.i18n.lang(), {
      dateStyle: 'medium',
      timeStyle: 'short',
    }).format(date);
  }

  protected chooseFile(input: HTMLInputElement): void {
    this.error.set(null);
    this.file.set(input.files?.item(0) ?? null);
  }

  protected importFile(event: Event, input: HTMLInputElement): void {
    event.preventDefault();
    const file = this.file();
    if (this.importing()) {
      return;
    }
    if (!file) {
      this.error.set('findings.error.noFile');
      return;
    }
    // Checked here to answer fast; the server checks the size again.
    if (file.size > MAX_FILE_BYTES) {
      this.error.set('findings.error.file_too_large');
      return;
    }
    const body = new FormData();
    body.append('file', file, file.name);
    this.importing.set(true);
    this.error.set(null);
    this.http.post<Scan>(API, body).subscribe({
      next: (scan) => {
        this.importing.set(false);
        this.file.set(null);
        input.value = '';
        this.loadScans(scan.id);
      },
      error: (failure: HttpErrorResponse) => {
        this.importing.set(false);
        this.error.set(errorKey(failure));
      },
    });
  }

  protected select(id: string): void {
    this.confirmingDelete.set(false);
    this.selectedId.set(id);
    this.loadFindings(0);
  }

  protected goTo(page: number): void {
    this.loadFindings(page);
  }

  protected remove(): void {
    const id = this.selectedId();
    this.confirmingDelete.set(false);
    if (!id) {
      return;
    }
    this.http.delete(`${API}/${id}`).subscribe({
      next: () => this.loadScans(null),
      error: (failure: HttpErrorResponse) => {
        this.error.set(errorKey(failure));
        this.loadScans(null);
      },
    });
  }

  /** Loads the reports, then shows the wanted one, or the newest. */
  private loadScans(selectId: string | null): void {
    this.http.get<Scan[]>(API).subscribe({
      next: (scans) => {
        this.scans.set(scans);
        const wanted = scans.find((scan) => scan.id === selectId) ?? scans[0] ?? null;
        this.selectedId.set(wanted?.id ?? null);
        if (wanted) {
          this.loadFindings(0);
        } else {
          this.page.set(null);
          this.loadState.set('loaded');
        }
      },
      error: () => this.loadState.set('failed'),
    });
  }

  private loadFindings(page: number): void {
    const id = this.selectedId();
    if (!id) {
      return;
    }
    this.http
      .get<FindingPage>(`${API}/${id}/findings`, { params: { page, size: PAGE_SIZE } })
      .subscribe({
        next: (result) => {
          this.page.set(result);
          this.loadState.set('loaded');
        },
        error: () => this.loadState.set('failed'),
      });
  }
}

/** Turns a server answer into a translation key, with a safe fallback. */
function errorKey(failure: HttpErrorResponse): MessageKey {
  if (failure.status === 413) {
    return 'findings.error.file_too_large';
  }
  const body: unknown = failure.error;
  const code =
    typeof body === 'object' && body !== null && 'code' in body ? String(body.code) : '';
  const key = `findings.error.${code}`;
  // The code comes from the network: use it only if it is one of our own keys.
  return key in en ? (key as MessageKey) : 'findings.error.generic';
}
