import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  DestroyRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { FileDrop } from '../ui/file-drop';
import { ActivityLog } from './activity-log';
import { ThemeList, ThemePicker, themeLabel } from './theme-picker';

import { MessageKey, en } from '../i18n/en';
import { gitError } from './git-connections';
import { AuthService } from '../auth';
import { I18n } from '../i18n/i18n';

type Severity = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW';

type AddMode = 'scan' | 'repo' | 'import';

/** A repository of a connected Git account (roadmap B4). */
interface Repository {
  connectionId: string;
  provider: 'GITHUB' | 'GITLAB';
  accountLogin: string;
  fullName: string;
  defaultBranch: string;
  isPrivate: boolean;
}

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
  sourceFiles: number;
  /** Set when the platform ran the scanners on the code (roadmap B2). */
  job: ScanJob | null;
  /** Against the previous scan of the project (roadmap B5); null when there is none. */
  newCount?: number | null;
  goneCount?: number | null;
  /** What the scan looked for (roadmap B7), such as "owasp-top10-2025/A05"; null: everything. */
  theme?: string | null;
}

/** The items of a report's list with their counts (roadmap B7). */
interface ThemeSummary {
  theme: string | null;
  listId: string;
  listTitle: string;
  edition: string;
  items: { id: string; title: string; count: number }[];
  ungrouped: number;
}

type JobStatus = 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED' | 'TIMED_OUT' | 'CANCELLED';

interface ScanJob {
  status: JobStatus;
  error: string | null;
}

/** How often the page asks for news while a scan is queued or running. */
const JOB_POLL_MS = 4000;

/** How often the page asks for news while the report is being triaged (roadmap B6). */
const BATCH_POLL_MS = 3000;

type BatchStatus = 'RUNNING' | 'DONE' | 'STOPPED' | 'FAILED' | 'INTERRUPTED';

/** A triage of the whole report, in the background (roadmap B6). */
interface Batch {
  status: BatchStatus;
  error: string | null;
  total: number;
  done: number;
  failed: number;
  stopRequested: boolean;
}

interface Finding {
  id: string;
  ruleId: string;
  message: string;
  severity: Severity;
  filePath: string | null;
  startLine: number | null;
  /** Found in an earlier scan of the same project (roadmap B5). */
  seenBefore?: boolean;
  /** The items of the report's list it belongs to (roadmap B7). */
  themeItems?: string[];
  /** The request of a dynamic scan such as ZAP (roadmap B8); text from the report. */
  web?: WebRequest | null;
  /** The findings of the other kind on the same method and weakness (roadmap B8c). */
  alsoFound?: LinkedFinding[];
}

/** A code finding linked with a DAST alert, or the other way round. Text from the reports. */
interface LinkedFinding {
  id: string;
  scanName: string | null;
  ruleId: string;
  filePath: string | null;
  startLine: number | null;
  method: string | null;
  url: string | null;
}

interface WebRequest {
  method: string | null;
  url: string | null;
  param: string | null;
  attack: string | null;
  evidence: string | null;
}

type Verdict = 'TRUE_POSITIVE' | 'FALSE_POSITIVE' | 'NEEDS_REVIEW';

/** The verdict of the model for one finding. Its reason is text written by a model. */
interface Triage {
  findingId: string;
  verdict: Verdict;
  confidence: number;
  reason: string;
  model: string;
  contextKind: string;
  contextLines: number;
  /** The level of the model at the time; anything but RECOMMENDED is an unverified model. */
  modelLevel?: string | null;
  /** The newest review of this verdict by a person, or null. */
  review: Review | null;
  /** The verdict comes from the same finding in an earlier scan (roadmap B5). */
  carriedOver?: boolean;
}

type Decided = 'TRUE_POSITIVE' | 'FALSE_POSITIVE';

interface Review {
  correctVerdict: Decided;
  confirmed: boolean;
  reviewer: string;
  at: string;
}

/** The two review buttons of a verdict, worded for that verdict. */
interface ReviewChoice {
  correct: Decided;
  label: MessageKey;
}

const VERDICT_BADGES: Record<Verdict, string> = {
  TRUE_POSITIVE: 'tw-badge--critical',
  FALSE_POSITIVE: 'tw-badge--success',
  NEEDS_REVIEW: '',
};

interface FindingPage {
  items: Finding[];
  total: number;
  page: number;
  size: number;
}

const API = '/api/scans';
const PAGE_SIZE = 50;
const MAX_FILE_BYTES = 10 * 1024 * 1024;
const MAX_SOURCE_BYTES = 50 * 1024 * 1024;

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
  imports: [RouterLink, FileDrop, ActivityLog, ThemePicker],
  templateUrl: './findings.html',
  styleUrl: './findings.css',
})
export class FindingsPage {
  private readonly http = inject(HttpClient);
  private readonly injector = inject(Injector);
  /** Viewers read; reviewers and up import, triage and delete. */
  private readonly auth = inject(AuthService);
  protected readonly canReview = computed(() => this.auth.can('REVIEWER'));
  protected readonly isAdmin = computed(() => this.auth.can('ADMIN'));
  private readonly i18n = inject(I18n);

  protected readonly t = this.i18n.t;
  protected readonly severities = SEVERITIES;

  protected readonly scans = signal<Scan[]>([]);
  protected readonly selectedId = signal<string | null>(null);
  protected readonly page = signal<FindingPage | null>(null);
  protected readonly loadState = signal<'loading' | 'loaded' | 'failed'>('loading');
  protected readonly file = signal<File | null>(null);
  protected readonly source = signal<File | null>(null);
  protected readonly importing = signal(false);
  protected readonly error = signal<MessageKey | null>(null);
  protected readonly confirmingDelete = signal(false);

  /** Verdicts, running triages and triage errors, each by finding id. */
  protected readonly verdicts = signal<Record<string, Triage>>({});
  protected readonly triaging = signal<Record<string, boolean>>({});
  protected readonly triageErrors = signal<Record<string, MessageKey>>({});

  protected readonly selected = computed(
    () => this.scans().find((scan) => scan.id === this.selectedId()) ?? null,
  );

  protected readonly pages = computed(() => {
    const page = this.page();
    return page ? Math.max(1, Math.ceil(page.total / page.size)) : 1;
  });

  /** The lists a scan can look for, and the one chosen for the next scan ('' = everything) (roadmap B7). */
  protected readonly themeLists = signal<ThemeList[]>([]);
  protected readonly theme = signal('');
  /** The items of the shown report, and the one its findings are filtered by. */
  protected readonly themeSummary = signal<ThemeSummary | null>(null);
  protected readonly item = signal<string | null>(null);
  protected readonly groups = computed(() => this.themeSummary()?.items.filter((entry) => entry.count > 0) ?? []);

  protected themeName(key: string | null | undefined): string {
    return themeLabel(this.themeLists(), key);
  }

  /** Shows only the findings of one item; the same item again shows them all. */
  protected chooseItem(id: string | null): void {
    this.item.set(this.item() === id ? null : id);
    this.loadFindings(0);
  }

  /** The projects of the organisation, and the chosen one ('' = all projects). */
  protected readonly projects = signal<{ id: string; name: string }[]>([]);
  protected readonly projectId = signal('');

  protected chooseProject(id: string): void {
    this.projectId.set(id);
    this.loadScans(null);
  }

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      if (this.pollTimer) {
        clearTimeout(this.pollTimer);
      }
      this.stopWatchingBatch();
    });
    this.http.get<{ id: string; name: string }[]>('/api/projects').subscribe({
      next: (projects) => this.projects.set(projects),
      error: () => this.projects.set([]),
    });
    // Without the lists, a scan simply looks for everything.
    this.http.get<ThemeList[]>('/api/themes').subscribe({
      next: (lists) => this.themeLists.set(lists),
      error: () => this.themeLists.set([]),
    });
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

  /**
   * Confirm or reject for a decided verdict; for an undecided one, the two
   * possible answers. The reviewer always gives the right answer.
   */
  protected reviewChoices(verdict: Verdict): ReviewChoice[] {
    switch (verdict) {
      case 'TRUE_POSITIVE':
        return [
          { correct: 'TRUE_POSITIVE', label: 'review.confirm' },
          { correct: 'FALSE_POSITIVE', label: 'review.rejectNotReal' },
        ];
      case 'FALSE_POSITIVE':
        return [
          { correct: 'FALSE_POSITIVE', label: 'review.confirm' },
          { correct: 'TRUE_POSITIVE', label: 'review.rejectReal' },
        ];
      default:
        return [
          { correct: 'TRUE_POSITIVE', label: 'review.real' },
          { correct: 'FALSE_POSITIVE', label: 'review.notReal' },
        ];
    }
  }

  protected review(finding: { id: string }, correct: Decided): void {
    this.triageErrors.update(({ [finding.id]: _old, ...others }) => others);
    this.http.post<Review>(`/api/findings/${finding.id}/review`, { correctVerdict: correct }).subscribe({
      next: (review) =>
        this.verdicts.update((verdicts) => ({
          ...verdicts,
          [finding.id]: { ...verdicts[finding.id], review },
        })),
      error: () => this.triageErrors.update((errors) => ({ ...errors, [finding.id]: 'review.failed' })),
    });
  }

  protected verdictBadge(verdict: Verdict): string {
    return VERDICT_BADGES[verdict] ?? '';
  }

  protected verdictLabel(verdict: Verdict): MessageKey {
    const key = `verdict.${verdict}`;
    // The verdict comes from the network: use it only if it is one of ours.
    return key in en ? (key as MessageKey) : 'verdict.NEEDS_REVIEW';
  }

  protected triage(finding: Finding): void {
    if (this.triaging()[finding.id]) {
      return;
    }
    this.triaging.update((running) => ({ ...running, [finding.id]: true }));
    this.triageErrors.update(({ [finding.id]: _cleared, ...others }) => others);
    this.http
      .post<Triage>(`/api/findings/${finding.id}/triage`, { language: this.i18n.lang() })
      .subscribe({
        next: (result) => {
          this.verdicts.update((verdicts) => ({ ...verdicts, [finding.id]: result }));
          this.triaging.update(({ [finding.id]: _done, ...others }) => others);
        },
        error: (failure: HttpErrorResponse) => {
          this.triageErrors.update((errors) => ({
            ...errors,
            [finding.id]: errorKey(failure, 'triage.error.'),
          }));
          this.triaging.update(({ [finding.id]: _done, ...others }) => others);
        },
      });
  }

  protected contextLabel(verdict: Triage): MessageKey {
    const key = `triage.context.${verdict.contextKind}`;
    // The kind comes from the network: use it only if it is one of ours.
    return key in en ? (key as MessageKey) : 'triage.context.snippet';
  }

  /** True while a job of the shown report runs: the activity log is then live. */
  protected readonly busy = computed(
    () =>
      this.importing() ||
      Object.keys(this.triaging()).length > 0 ||
      this.jobActive(this.selected()) ||
      this.batch()?.status === 'RUNNING',
  );

  /** The newest triage of the whole shown report, or null (roadmap B6). */
  protected readonly batch = signal<Batch | null>(null);
  protected readonly batchError = signal<MessageKey | null>(null);
  private batchTimer: ReturnType<typeof setTimeout> | null = null;

  /** Findings of the shown report that have no verdict yet. */
  protected readonly withoutVerdict = computed(() => {
    const scan = this.selected();
    return scan ? Math.max(0, scan.total - Object.keys(this.verdicts()).length) : 0;
  });

  protected triageAll(): void {
    const id = this.selectedId();
    if (!id) {
      return;
    }
    this.batchError.set(null);
    this.http
      .post<Batch>(`${API}/${id}/triage-all`, { language: this.i18n.lang() })
      .subscribe({
        next: (batch) => this.showBatch(id, batch),
        error: (failure: HttpErrorResponse) => this.batchError.set(errorKey(failure, 'triage.error.')),
      });
  }

  protected stopTriageAll(): void {
    const id = this.selectedId();
    if (!id) {
      return;
    }
    this.http.post<Batch>(`${API}/${id}/triage-all/stop`, {}).subscribe({
      next: (batch) => this.showBatch(id, batch),
      error: (failure: HttpErrorResponse) => {
        this.batchError.set(errorKey(failure, 'triage.error.'));
        this.loadBatch();
      },
    });
  }

  /** The end of a batch, with its reason when it stopped early; codes from the network only if ours. */
  protected batchStatus(batch: Batch): MessageKey {
    const key = `batch.status.${batch.status}`;
    return key in en ? (key as MessageKey) : 'batch.status.FAILED';
  }

  protected batchReason(batch: Batch): MessageKey {
    const key = `triage.error.${batch.error}`;
    return key in en ? (key as MessageKey) : 'triage.error.generic';
  }

  private loadBatch(): void {
    const id = this.selectedId();
    this.stopWatchingBatch();
    this.batch.set(null);
    this.batchError.set(null);
    if (!id) {
      return;
    }
    this.http.get<Batch | null>(`${API}/${id}/triage-all`).subscribe({
      next: (batch) => this.showBatch(id, batch),
      error: () => this.batch.set(null),
    });
  }

  /** Shows a batch; while it runs, asks again in a few seconds and refreshes the verdicts. */
  private showBatch(scanId: string, batch: Batch | null): void {
    if (this.selectedId() !== scanId) {
      return;
    }
    const wasRunning = this.batch()?.status === 'RUNNING';
    this.batch.set(batch);
    if (wasRunning || batch?.status === 'RUNNING') {
      this.refreshVerdicts(scanId);
    }
    this.stopWatchingBatch();
    if (batch?.status === 'RUNNING') {
      this.batchTimer = setTimeout(() => {
        this.batchTimer = null;
        this.http.get<Batch | null>(`${API}/${scanId}/triage-all`).subscribe({
          next: (next) => this.showBatch(scanId, next),
          error: () => this.showBatch(scanId, batch),
        });
      }, BATCH_POLL_MS);
    }
  }

  private stopWatchingBatch(): void {
    if (this.batchTimer) {
      clearTimeout(this.batchTimer);
      this.batchTimer = null;
    }
  }

  /** New verdicts of a running batch, without clearing the ones on screen. */
  private refreshVerdicts(scanId: string): void {
    this.http.get<Triage[]>(`${API}/${scanId}/triage`).subscribe({
      next: (results) => {
        if (this.selectedId() === scanId) {
          this.verdicts.set(Object.fromEntries(results.map((result) => [result.findingId, result])));
        }
      },
      error: () => undefined,
    });
  }

  protected jobActive(scan: Scan | null): boolean {
    return scan?.job?.status === 'QUEUED' || scan?.job?.status === 'RUNNING';
  }

  /** The text for the state of a scan job; codes from the network are used only if ours. */
  protected jobStatus(job: ScanJob): MessageKey {
    const key = `scan.status.${job.status}`;
    return key in en ? (key as MessageKey) : 'scan.status.FAILED';
  }

  protected jobError(job: ScanJob): MessageKey {
    const key = `scan.error.${job.error}`;
    return key in en ? (key as MessageKey) : 'scan.error.generic';
  }

  /** Stops the scan of the shown report. */
  protected stopScan(): void {
    const id = this.selectedId();
    if (!id) {
      return;
    }
    this.error.set(null);
    this.http.post(`${API}/${id}/cancel`, {}).subscribe({
      next: () => this.loadScans(id),
      error: (failure: HttpErrorResponse) => {
        this.error.set(errorKey(failure, 'findings.error.'));
        this.loadScans(id);
      },
    });
  }

  private pollTimer: ReturnType<typeof setTimeout> | null = null;

  /** While the shown report is being scanned, asks again in a few seconds. */
  private watchJob(): void {
    if (this.pollTimer) {
      clearTimeout(this.pollTimer);
      this.pollTimer = null;
    }
    if (this.jobActive(this.selected())) {
      const id = this.selectedId();
      this.pollTimer = setTimeout(() => {
        this.pollTimer = null;
        this.loadScans(id);
      }, JOB_POLL_MS);
    }
  }

  /**
   * How findings are added: the platform scans a zip (B3) or a connected
   * repository (B4), or a scanner report is imported.
   */
  protected readonly addTabs: readonly { id: AddMode; label: MessageKey }[] = [
    { id: 'scan', label: 'findings.tab.scan' },
    { id: 'repo', label: 'findings.tab.repo' },
    { id: 'import', label: 'findings.tab.import' },
  ];
  protected readonly addMode = signal<AddMode>('scan');
  protected readonly codeZip = signal<File | null>(null);

  /** The repositories of the connected Git accounts; null until the tab is opened. */
  protected readonly repositories = signal<Repository[] | null>(null);
  protected readonly repoIndex = signal(-1);
  protected readonly repoRef = signal('');

  protected chooseMode(mode: AddMode): void {
    this.addMode.set(mode);
    this.error.set(null);
    if (mode === 'repo' && this.repositories() === null) {
      this.loadRepositories();
    }
  }

  private loadRepositories(): void {
    this.http.get<Repository[]>('/api/git/repositories').subscribe({
      next: (list) => {
        this.repositories.set(list);
        this.repoIndex.set(list.length > 0 ? 0 : -1);
      },
      error: (failure: HttpErrorResponse) => {
        this.repositories.set([]);
        this.error.set(gitError(failure));
      },
    });
  }

  /** Downloads the chosen repository on the server and queues its scan (roadmap B4). */
  protected scanRepository(event: Event): void {
    event.preventDefault();
    if (this.importing()) {
      return;
    }
    const repository = this.repositories()?.[this.repoIndex()];
    if (!repository) {
      this.error.set('git.error.repository_invalid');
      return;
    }
    this.importing.set(true);
    this.error.set(null);
    this.http
      .post<{ id: string }>(`${API}/git`, {
        connectionId: repository.connectionId,
        repository: repository.fullName,
        ref: this.repoRef().trim(),
        project: this.projectId() || null,
        theme: this.theme() || null,
      })
      .subscribe({
        next: ({ id }) => {
          this.importing.set(false);
          this.repoRef.set('');
          this.loadScans(id);
        },
        error: (failure: HttpErrorResponse) => {
          this.importing.set(false);
          this.error.set(gitError(failure));
        },
      });
  }

  /** Arrow keys, Home and End move between the two tabs (WAI-ARIA tabs pattern). */
  protected onTabKey(event: KeyboardEvent): void {
    const keys = ['ArrowRight', 'ArrowLeft', 'Home', 'End'];
    if (!keys.includes(event.key)) {
      return;
    }
    event.preventDefault();
    const ids = this.addTabs.map((tab) => tab.id);
    const at = ids.indexOf(this.addMode());
    const next =
      event.key === 'Home' ? ids[0]
      : event.key === 'End' ? ids[ids.length - 1]
      : event.key === 'ArrowRight' ? ids[(at + 1) % ids.length]
      : ids[(at - 1 + ids.length) % ids.length];
    this.chooseMode(next);
    afterNextRender(() => document.getElementById(`add-tab-${next}`)?.focus(), {
      injector: this.injector,
    });
  }

  /** Sends a zip of source code; the platform runs the scanners on it (roadmap B2, B3). */
  protected scanCode(event: Event): void {
    event.preventDefault();
    if (this.importing()) {
      return;
    }
    const zip = this.codeZip();
    if (!zip) {
      this.error.set('findings.error.noZip');
      return;
    }
    // Checked here to answer fast; the server checks the size again.
    if (zip.size > MAX_SOURCE_BYTES) {
      this.error.set('findings.error.source_file_too_large');
      return;
    }
    const body = new FormData();
    body.append('source', zip, zip.name);
    if (this.projectId()) {
      body.append('project', this.projectId());
    }
    if (this.theme()) {
      body.append('theme', this.theme());
    }
    this.importing.set(true);
    this.error.set(null);
    this.http.post<Scan>(`${API}/code`, body).subscribe({
      next: (scan) => {
        this.importing.set(false);
        this.codeZip.set(null);
        this.loadScans(scan.id);
      },
      error: (failure: HttpErrorResponse) => {
        this.importing.set(false);
        this.error.set(errorKey(failure, 'findings.error.'));
      },
    });
  }

  protected importFile(event: Event): void {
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
    if (this.projectId()) {
      body.append('project', this.projectId());
    }
    if (this.theme()) {
      body.append('theme', this.theme());
    }
    const source = this.source();
    if (source) {
      if (source.size > MAX_SOURCE_BYTES) {
        this.error.set('findings.error.source_file_too_large');
        return;
      }
      body.append('source', source, source.name);
    }
    this.importing.set(true);
    this.error.set(null);
    this.http.post<Scan>(API, body).subscribe({
      next: (scan) => {
        this.importing.set(false);
        this.file.set(null);
        this.source.set(null);
        this.loadScans(scan.id);
      },
      error: (failure: HttpErrorResponse) => {
        this.importing.set(false);
        this.error.set(errorKey(failure, 'findings.error.'));
      },
    });
  }

  protected select(id: string): void {
    this.confirmingDelete.set(false);
    this.selectedId.set(id);
    this.item.set(null);
    this.loadFindings(0);
    this.loadVerdicts();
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
        this.error.set(errorKey(failure, 'findings.error.'));
        this.loadScans(null);
      },
    });
  }

  /** Loads the reports, then shows the wanted one, or the newest. */
  private loadScans(selectId: string | null): void {
    const project = this.projectId();
    this.http.get<Scan[]>(project ? `${API}?project=${encodeURIComponent(project)}` : API).subscribe({
      next: (scans) => {
        this.scans.set(scans);
        const wanted = scans.find((scan) => scan.id === selectId) ?? scans[0] ?? null;
        this.selectedId.set(wanted?.id ?? null);
        this.watchJob();
        this.item.set(null);
        if (wanted) {
          this.loadFindings(0);
          this.loadVerdicts();
        } else {
          this.page.set(null);
          this.loadState.set('loaded');
        }
      },
      error: () => this.loadState.set('failed'),
    });
  }

  /** Loads the saved verdicts of the selected report, for all its pages. */
  private loadVerdicts(): void {
    const id = this.selectedId();
    this.verdicts.set({});
    this.triageErrors.set({});
    if (!id) {
      return;
    }
    this.themeSummary.set(null);
    // Grouping is extra: the findings stay usable without it.
    this.http.get<ThemeSummary>(`${API}/${id}/themes`).subscribe({
      next: (summary) => this.themeSummary.set(summary),
      error: () => this.themeSummary.set(null),
    });
    this.http.get<Triage[]>(`${API}/${id}/triage`).subscribe({
      next: (results) =>
        this.verdicts.set(Object.fromEntries(results.map((result) => [result.findingId, result]))),
      // The findings stay usable without their verdicts.
      error: () => this.verdicts.set({}),
    });
    this.loadBatch();
  }

  private loadFindings(page: number): void {
    const id = this.selectedId();
    if (!id) {
      return;
    }
    this.http
      .get<FindingPage>(`${API}/${id}/findings`, {
        params: this.item() ? { page, size: PAGE_SIZE, item: this.item()! } : { page, size: PAGE_SIZE },
      })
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
function errorKey(
  failure: HttpErrorResponse,
  prefix: 'findings.error.' | 'triage.error.',
): MessageKey {
  if (failure.status === 413 && prefix === 'findings.error.') {
    return 'findings.error.file_too_large';
  }
  const body: unknown = failure.error;
  const code =
    typeof body === 'object' && body !== null && 'code' in body ? String(body.code) : '';
  const key = `${prefix}${code}`;
  // The code comes from the network: use it only if it is one of our own keys.
  return key in en ? (key as MessageKey) : `${prefix}generic`;
}
