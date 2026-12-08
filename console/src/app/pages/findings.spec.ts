import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { I18n } from '../i18n/i18n';
import { ACTIVITY_POLL_MS } from './activity-log';
import { FindingsPage } from './findings';
import { signInAs } from '../auth.testing';

const API = '/api/scans';

const SCAN = {
  id: '11111111-1111-1111-1111-111111111111',
  name: 'semgrep.sarif',
  tool: 'Semgrep OSS',
  importedAt: '2026-12-01T10:00:00Z',
  critical: 1,
  high: 0,
  medium: 1,
  low: 0,
  total: 2,
  sourceFiles: 0,
};

/** The lists a scan can look for (roadmap B7), shortened. */
const THEMES = [
  {
    id: 'owasp-top10-2025',
    title: 'OWASP Top 10',
    edition: '2025',
    source: '',
    items: [
      { id: 'A04', title: 'Cryptographic Failures' },
      { id: 'A05', title: 'Injection' },
    ],
  },
];

const NO_GROUPS = {
  theme: null,
  listId: 'owasp-top10-2025',
  listTitle: 'OWASP Top 10',
  edition: '2025',
  items: [],
  ungrouped: 0,
};

const FINDINGS = {
  items: [
    {
      id: 'a',
      ruleId: 'java.sqli',
      message: 'SQL injection <img src=x onerror=alert(1)>',
      severity: 'CRITICAL',
      filePath: 'src/UserRepository.java',
      startLine: 88,
    },
    {
      id: 'b',
      ruleId: 'java.md5',
      message: 'Weak hash',
      severity: 'MEDIUM',
      filePath: null,
      startLine: null,
    },
  ],
  total: 2,
  page: 0,
  size: 50,
};

describe('FindingsPage', () => {
  let fixture: ComponentFixture<FindingsPage>;
  let http: HttpTestingController;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [FindingsPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        // The live log is tested on its own; here it must not poll during a test.
        { provide: ACTIVITY_POLL_MS, useValue: 60_000 },
      ],
    }).compileComponents();
    signInAs('OWNER');
    fixture = TestBed.createComponent(FindingsPage);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  });

  /** The activity log loads by itself: answer it with an empty log. */
  function answerActivity(): void {
    for (const request of http.match((r) => r.url.endsWith('/activity'))) {
      request.flush([]);
    }
  }

  /** The state of the report triage loads by itself: answer "none" unless a test did. */
  function answerBatch(batch: object | null = null): void {
    for (const request of http.match((r) => r.method === 'GET' && r.url.endsWith('/triage-all'))) {
      request.flush(batch);
    }
  }

  /** The theme lists and the groups of the report load by themselves (roadmap B7). */
  function answerThemes(summary: object = NO_GROUPS): void {
    for (const request of http.match('/api/themes')) {
      request.flush(THEMES);
    }
    for (const request of http.match((r) => r.url.startsWith(`${API}/`) && r.url.endsWith('/themes'))) {
      request.flush(summary);
    }
  }

  afterEach(() => {
    answerActivity();
    answerBatch();
    answerThemes();
    http.verify();
  });

  async function loaded(
    scans: object[] = [SCAN],
    findings: object = FINDINGS,
    verdicts: object[] = [],
    summary: object = NO_GROUPS,
  ): Promise<void> {
    for (const request of http.match('/api/projects')) {
      request.flush([]);
    }
    http.expectOne({ method: 'GET', url: API }).flush(scans);
    if (scans.length > 0) {
      http
        .expectOne((request) => request.method === 'GET' && request.url.endsWith('/findings'))
        .flush(findings);
      http
        .expectOne((request) => request.method === 'GET' && request.url.endsWith('/triage'))
        .flush(verdicts);
    }
    answerThemes(summary);
    await fixture.whenStable();
    answerActivity();
    await fixture.whenStable();
  }

  it('shows a scan that is running and stops it', async () => {
    const running = { ...SCAN, total: 0, job: { status: 'RUNNING', error: null } };
    await loaded([running], { ...FINDINGS, items: [], total: 0 });

    const job = element.querySelector('.job')!;
    expect(job.textContent).toContain('Scanning');
    const stop = Array.from(job.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Stop')!;
    stop.click();
    const cancel = http.expectOne(`${API}/${SCAN.id}/cancel`);
    expect(cancel.request.method).toBe('POST');
    cancel.flush({});
    await loaded([{ ...running, job: { status: 'CANCELLED', error: null } }], { ...FINDINGS, items: [], total: 0 });

    expect(element.querySelector('.job')!.textContent).toContain('Scan stopped');
    expect(element.querySelector('.job button')).toBeNull();
  });

  it('explains why a scan failed', async () => {
    await loaded([{ ...SCAN, job: { status: 'FAILED', error: 'archive_invalid' } }]);

    expect(element.querySelector('.job')!.textContent).toContain('could not be read safely');
  });

  it('shows no scan state for an imported report', async () => {
    await loaded([{ ...SCAN, job: null }]);

    expect(element.querySelector('.job')).toBeNull();
  });

  function firstRow(): HTMLElement {
    return element.querySelector<HTMLElement>('tbody tr')!;
  }

  function button(label: string): HTMLButtonElement {
    const found = Array.from(element.querySelectorAll('button')).find(
      (candidate) => candidate.textContent?.trim() === label,
    );
    if (!found) {
      throw new Error(`No button "${label}"`);
    }
    return found;
  }

  /** The import form is on the second tab, "Import a report". */
  async function importTab(): Promise<void> {
    element.querySelector<HTMLButtonElement>('#add-tab-import')!.click();
    await fixture.whenStable();
  }

  function pick(file: File | null, field = '#sarif-file'): void {
    const input = element.querySelector<HTMLInputElement>(field)!;
    Object.defineProperty(input, 'files', {
      configurable: true,
      value: { length: file ? 1 : 0, item: (index: number) => (index === 0 ? file : null) },
    });
    input.dispatchEvent(new Event('change'));
  }

  it('opens on "Scan my code" and sends a zip to be scanned', async () => {
    await loaded([]);
    expect(element.querySelector('#add-tab-scan')!.getAttribute('aria-selected')).toBe('true');

    pick(new File(['PK'], 'code.zip'), '#code-zip');
    button('Start the scan').click();
    const sent = http.expectOne({ method: 'POST', url: `${API}/code` });
    expect((sent.request.body as FormData).get('source')).toBeInstanceOf(File);
    expect((sent.request.body as FormData).get('file')).toBeNull();
    sent.flush({ ...SCAN, total: 0, job: { status: 'QUEUED', error: null } });
    await loaded([{ ...SCAN, total: 0, job: { status: 'QUEUED', error: null } }], { ...FINDINGS, items: [], total: 0 });

    expect(element.querySelector('.job')!.textContent).toContain('Queued');
  });

  it('asks for a zip before scanning, and explains a refusal of the server', async () => {
    await loaded([]);
    button('Start the scan').click();
    await fixture.whenStable();
    expect(element.querySelector('[role=alert]')!.textContent).toContain('Choose a zip');

    pick(new File(['PK'], 'code.zip'), '#code-zip');
    button('Start the scan').click();
    http
      .expectOne(`${API}/code`)
      .flush({ code: 'too_many_scans' }, { status: 429, statusText: 'Too Many Requests' });
    await fixture.whenStable();
    expect(element.querySelector('[role=alert]')!.textContent).toContain('Five scans are already waiting');
  });

  it('refuses a zip over 50 MB without calling the server', async () => {
    await loaded([]);
    const big = new File(['x'], 'big.zip');
    Object.defineProperty(big, 'size', { value: 50 * 1024 * 1024 + 1 });
    pick(big, '#code-zip');

    button('Start the scan').click();
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('larger than 50 MB');
  });

  it('moves between the tabs with the arrow keys', async () => {
    await loaded([]);
    const tabs = element.querySelector('[role=tablist]')!;
    tabs.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
    await fixture.whenStable();

    expect(element.querySelector('#add-tab-import')!.getAttribute('aria-selected')).toBe('true');
    expect(element.querySelector('#sarif-file')).not.toBeNull();
    expect(element.querySelector('#code-zip')).toBeNull();
  });

  it('invites to import when there is no report', async () => {
    await loaded([]);

    expect(element.textContent).toContain('No report yet');
  });

  it('shows the newest report, its counts and its findings', async () => {
    await loaded();

    expect(element.querySelector('.summary')!.textContent).toContain('2 findings');
    expect(element.querySelector('.summary')!.textContent).toContain('1 Critical');
    const rows = Array.from(element.querySelectorAll('tbody tr')).map((row) => row.textContent!);
    expect(rows).toHaveLength(2);
    expect(rows[0]).toContain('Critical');
    expect(rows[0]).toContain('java.sqli');
    expect(rows[0]).toContain('src/UserRepository.java:88');
    expect(rows[1]).toContain('No location');
  });

  it('shows text from a report as plain text, never as HTML', async () => {
    await loaded();

    const message = element.querySelector('tbody td.message')!;
    expect(message.textContent).toContain('<img src=x onerror=alert(1)>');
    expect(message.querySelector('img')).toBeNull();
  });

  it('shows the page in French', async () => {
    await loaded();

    TestBed.inject(I18n).lang.set('fr');
    await fixture.whenStable();

    expect(element.querySelector('h1')!.textContent).toContain('Résultats');
    expect(element.querySelector('.summary')!.textContent).toContain('1 Critique');
  });

  it('uploads the chosen file and then shows the new report', async () => {
    await loaded([]);
    await importTab();
    const file = new File(['{"runs":[]}'], 'new.sarif');
    pick(file);
    button('Import').click();

    const upload = http.expectOne({ method: 'POST', url: API });
    expect(upload.request.body instanceof FormData).toBe(true);
    expect((upload.request.body as FormData).get('file')).toBeInstanceOf(File);
    upload.flush({ ...SCAN, name: 'new.sarif' });
    await loaded([{ ...SCAN, name: 'new.sarif' }]);

    expect(element.querySelector('#report')!.textContent).toContain('new.sarif');
  });

  it('sends the source code with the report when a zip is chosen', async () => {
    await loaded([]);
    await importTab();
    pick(new File(['{"runs":[]}'], 'new.sarif'));
    pick(new File(['zip bytes'], 'project.zip'), '#source-zip');
    button('Import').click();

    const upload = http.expectOne({ method: 'POST', url: API });
    const body = upload.request.body as FormData;
    expect((body.get('file') as File).name).toBe('new.sarif');
    expect((body.get('source') as File).name).toBe('project.zip');
    upload.flush({ ...SCAN, sourceFiles: 3 });
    await loaded([{ ...SCAN, sourceFiles: 3 }]);

    expect(element.querySelector('.report')!.textContent).toContain('Source code kept for 3 files');
  });

  it('sends no source field when no zip is chosen, and says the model sees little', async () => {
    await loaded([]);
    await importTab();
    pick(new File(['{"runs":[]}'], 'new.sarif'));
    button('Import').click();

    const upload = http.expectOne({ method: 'POST', url: API });
    expect((upload.request.body as FormData).has('source')).toBe(false);
    upload.flush(SCAN);
    await loaded();

    expect(element.querySelector('.report')!.textContent).toContain('No source code');
  });

  it('refuses a source archive over 50 MB without calling the server', async () => {
    await loaded([]);
    await importTab();
    pick(new File(['{}'], 'new.sarif'));
    const big = new File(['x'], 'big.zip');
    Object.defineProperty(big, 'size', { value: 50 * 1024 * 1024 + 1 });
    pick(big, '#source-zip');

    button('Import').click();
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('larger than 50 MB');
  });

  it('says how much code the model saw for a verdict', async () => {
    const verdict = { findingId: 'a', verdict: 'TRUE_POSITIVE', confidence: 91, reason: 'r', model: 'm' };
    await loaded([SCAN], FINDINGS, [{ ...verdict, contextKind: 'method', contextLines: 42 }]);

    expect(firstRow().querySelector('.verdict')!.textContent).toContain(
      'Saw the method around the finding (42 lines)',
    );
  });

  it('falls back to "only the report" for a context kind it does not know', async () => {
    const verdict = { findingId: 'a', verdict: 'TRUE_POSITIVE', confidence: 91, reason: 'r', model: 'm' };
    await loaded([SCAN], FINDINGS, [{ ...verdict, contextKind: 'everything', contextLines: 9 }]);

    expect(firstRow().querySelector('.verdict')!.textContent).toContain(
      'Saw only the lines of the report',
    );
  });

  it('asks for a file before importing', async () => {
    await loaded([]);
    await importTab();

    button('Import').click();
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('Choose a file first');
  });

  it('refuses a file over 10 MB without calling the server', async () => {
    await loaded([]);
    await importTab();
    const big = new File(['x'], 'big.sarif');
    Object.defineProperty(big, 'size', { value: 10 * 1024 * 1024 + 1 });
    pick(big);

    button('Import').click();
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('larger than 10 MB');
  });

  it('explains why the server refused a file', async () => {
    await loaded([]);
    await importTab();
    pick(new File(['hello'], 'notes.sarif'));
    button('Import').click();

    http
      .expectOne({ method: 'POST', url: API })
      .flush({ code: 'not_sarif' }, { status: 400, statusText: 'Bad Request' });
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('not a SARIF report');
  });

  it('moves between pages', async () => {
    await loaded([{ ...SCAN, total: 120 }], { ...FINDINGS, total: 120 });

    expect(element.querySelector('.pager')!.textContent).toContain('Page 1 of 3');
    expect(button('Previous').disabled).toBe(true);
    button('Next').click();

    const next = http.expectOne((request) => request.url.endsWith('/findings'));
    expect(next.request.params.get('page')).toBe('1');
    next.flush({ ...FINDINGS, total: 120, page: 1 });
    await fixture.whenStable();

    expect(element.querySelector('.pager')!.textContent).toContain('Page 2 of 3');
  });

  it('shows a saved verdict with its reason as plain text', async () => {
    await loaded([SCAN], FINDINGS, [
      {
        findingId: 'a',
        verdict: 'TRUE_POSITIVE',
        confidence: 91,
        reason: 'Input reaches the query. <b onclick="x()">click</b>',
        model: 'test-model',
      },
    ]);

    const cell = firstRow().querySelector('.verdict')!;
    expect(cell.textContent).toContain('True positive');
    expect(cell.textContent).toContain('91% sure');
    expect(cell.textContent).toContain('By test-model');
    expect(cell.querySelector('.reason')!.textContent).toContain('<b onclick="x()">click</b>');
    expect(cell.querySelector('b')).toBeNull();
    expect(cell.querySelector('.triage-run')!.textContent).toContain('Triage again');
  });

  it('triages a finding and shows the verdict in the language of the user', async () => {
    await loaded();
    TestBed.inject(I18n).lang.set('fr');
    await fixture.whenStable();

    firstRow().querySelector<HTMLButtonElement>('.verdict button')!.click();
    await fixture.whenStable();
    expect(firstRow().querySelector('.verdict button')!.textContent).toContain('Analyse');

    const request = http.expectOne({ method: 'POST', url: '/api/findings/a/triage' });
    expect(request.request.body).toEqual({ language: 'fr' });
    request.flush({
      findingId: 'a',
      verdict: 'FALSE_POSITIVE',
      confidence: 80,
      reason: 'La valeur est une constante.',
      model: 'test-model',
    });
    await fixture.whenStable();

    const cell = firstRow().querySelector('.verdict')!;
    expect(cell.textContent).toContain('Faux positif');
    expect(cell.textContent).toContain('La valeur est une constante.');
  });

  it('explains a failed triage and links to Settings when no provider exists', async () => {
    await loaded();
    firstRow().querySelector<HTMLButtonElement>('.verdict button')!.click();

    http
      .expectOne({ method: 'POST', url: '/api/findings/a/triage' })
      .flush({ code: 'no_provider' }, { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();

    const alert = firstRow().querySelector('.verdict [role=alert]')!;
    expect(alert.textContent).toContain('No LLM provider is configured');
    expect(alert.querySelector('a')!.getAttribute('href')).toBe('/settings');
    expect(firstRow().querySelector<HTMLButtonElement>('.verdict button')!.disabled).toBe(false);
  });

  it('falls back to a general message for an unknown triage error', async () => {
    await loaded();
    firstRow().querySelector<HTMLButtonElement>('.verdict button')!.click();

    http
      .expectOne({ method: 'POST', url: '/api/findings/a/triage' })
      .flush({ code: '<img src=x onerror=alert(1)>' }, { status: 502, statusText: 'Bad Gateway' });
    await fixture.whenStable();

    const alert = firstRow().querySelector('.verdict [role=alert]')!;
    expect(alert.textContent).toContain('The triage failed');
    expect(alert.querySelector('img')).toBeNull();
  });

  it('shows a general label for a verdict it does not know', async () => {
    await loaded([SCAN], FINDINGS, [
      { findingId: 'a', verdict: 'HACKED', confidence: 1, reason: 'r', model: 'm' },
    ]);

    expect(firstRow().querySelector('.verdict .tw-badge')!.textContent).toContain('Needs review');
  });

  it('asks for a confirmation before deleting a report', async () => {
    await loaded();

    button('Delete this report').click();
    await fixture.whenStable();
    http.expectNone({ method: 'DELETE' });

    button('Confirm delete').click();
    http.expectOne({ method: 'DELETE', url: `${API}/${SCAN.id}` }).flush(null);
    await loaded([]);

    expect(element.textContent).toContain('No report yet');
  });

  it('shows a viewer the findings without import, triage or delete', async () => {
    await loaded();
    signInAs('VIEWER');
    await fixture.whenStable();

    expect(element.textContent).toContain('java.sqli');
    expect(element.querySelector('app-file-drop')).toBeNull();
    expect(element.textContent).not.toContain('Delete this report');
    expect(element.querySelectorAll('tbody button')).toHaveLength(0);
  });

  it('lets a reviewer reject a verdict, and shows who corrected it', async () => {
    const verdict = {
      findingId: 'a', verdict: 'TRUE_POSITIVE', confidence: 90, reason: 'r', model: 'm',
      contextKind: 'method', contextLines: 10, review: null,
    };
    await loaded([SCAN], FINDINGS, [verdict]);

    const reject = Array.from(element.querySelectorAll<HTMLButtonElement>('.review button')).find(
      (b) => b.textContent!.trim() === 'Reject: not a vulnerability',
    )!;
    reject.click();
    const request = http.expectOne({ method: 'POST', url: '/api/findings/a/review' });
    expect(request.request.body).toEqual({ correctVerdict: 'FALSE_POSITIVE' });
    request.flush({ correctVerdict: 'FALSE_POSITIVE', confirmed: false, reviewer: 'ada@example.test', at: '2026-12-02T10:00:00Z' });
    await fixture.whenStable();

    expect(element.querySelector('.reviewed')!.textContent).toContain('Corrected by ada@example.test: False positive');
    expect(reject.getAttribute('aria-pressed')).toBe('true');
  });

  it('hides the review buttons from a viewer', async () => {
    const verdict = {
      findingId: 'a', verdict: 'FALSE_POSITIVE', confidence: 90, reason: 'r', model: 'm',
      contextKind: 'method', contextLines: 10,
      review: { correctVerdict: 'FALSE_POSITIVE', confirmed: true, reviewer: 'bob@example.test', at: '2026-12-02T10:00:00Z' },
    };
    await loaded([SCAN], FINDINGS, [verdict]);
    signInAs('VIEWER');
    await fixture.whenStable();

    expect(element.querySelectorAll('.review button')).toHaveLength(0);
    expect(element.querySelector('.reviewed')!.textContent).toContain('Confirmed by bob@example.test');
  });

  it('marks the verdict of a model that was not recommended', async () => {
    const verdict = {
      findingId: 'a', verdict: 'TRUE_POSITIVE', confidence: 90, reason: 'r', model: 'm',
      contextKind: 'method', contextLines: 10, modelLevel: 'ALLOWED', review: null,
    };
    await loaded([SCAN], FINDINGS, [verdict]);

    expect(firstRow().querySelector('.unverified')!.textContent).toContain('Unverified model');
  });

  it('triages the whole report, shows the progress and stops it', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    try {
      await loaded();
      answerBatch();
      await fixture.whenStable();
      const run = element.querySelector<HTMLButtonElement>('.batch-run')!;
      expect(run.textContent).toContain('Triage all (2 without a verdict)');

      run.click();
      const start = http.expectOne({ method: 'POST', url: `${API}/${SCAN.id}/triage-all` });
      expect(start.request.body).toEqual({ language: 'en' });
      start.flush({ status: 'RUNNING', error: null, total: 2, done: 0, failed: 0, stopRequested: false });
      http.expectOne(`${API}/${SCAN.id}/triage`).flush([]);
      await fixture.whenStable();
      expect(element.querySelector('.batch')!.textContent).toContain('Triaging the report: 0 of 2 done');
      expect(element.querySelector('.batch-run')).toBeNull();

      element.querySelector<HTMLButtonElement>('.batch-stop')!.click();
      http
        .expectOne({ method: 'POST', url: `${API}/${SCAN.id}/triage-all/stop` })
        .flush({ status: 'RUNNING', error: null, total: 2, done: 1, failed: 0, stopRequested: true });
      http.expectOne(`${API}/${SCAN.id}/triage`).flush([]);
      await fixture.whenStable();
      expect(element.querySelector('.batch')!.textContent).toContain('Stopping after the current finding');

      await vi.advanceTimersByTimeAsync(3000);
      http
        .expectOne({ method: 'GET', url: `${API}/${SCAN.id}/triage-all` })
        .flush({ status: 'STOPPED', error: null, total: 2, done: 1, failed: 0, stopRequested: true });
      http.expectOne(`${API}/${SCAN.id}/triage`).flush([]);
      await fixture.whenStable();
      expect(element.querySelector('.batch-end')!.textContent).toContain('Stopped: 1 of 2 findings triaged.');
    } finally {
      vi.useRealTimers();
    }
  });

  it('explains why a report triage ended early, and why it could not start', async () => {
    await loaded();
    answerBatch({ status: 'FAILED', error: 'budget_exceeded', total: 2, done: 1, failed: 0, stopRequested: false });
    await fixture.whenStable();
    expect(element.querySelector('.batch-end')!.textContent).toContain(
      'The report triage stopped after 1 of 2 findings:',
    );

    element.querySelector<HTMLButtonElement>('.batch-run')!.click();
    http
      .expectOne({ method: 'POST', url: `${API}/${SCAN.id}/triage-all` })
      .flush({ code: 'batch_running' }, { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();
    expect(element.querySelector('.batch-error')!.textContent).toContain(
      'Another report of your organisation is being triaged',
    );
  });

  it('scans a connected repository at the branch the user typed', async () => {
    await loaded([]);
    element.querySelector<HTMLButtonElement>('#add-tab-repo')!.click();
    http.expectOne('/api/git/repositories').flush([
      { connectionId: 'c1', accountLogin: 'acme', fullName: 'acme/api', defaultBranch: 'main', isPrivate: true },
      { connectionId: 'c1', accountLogin: 'acme', fullName: 'acme/web', defaultBranch: 'develop', isPrivate: false },
    ]);
    await fixture.whenStable();

    const select = element.querySelector<HTMLSelectElement>('#repo-name')!;
    select.value = '1';
    select.dispatchEvent(new Event('change'));
    await fixture.whenStable();
    expect(element.querySelector<HTMLInputElement>('#repo-ref')!.placeholder).toBe('develop');
    const ref = element.querySelector<HTMLInputElement>('#repo-ref')!;
    ref.value = ' release/2.0 ';
    ref.dispatchEvent(new Event('input'));
    element.querySelector<HTMLFormElement>('#add-panel-repo')!.dispatchEvent(new Event('submit'));

    const scan = http.expectOne({ method: 'POST', url: `${API}/git` });
    expect(scan.request.body).toEqual({ connectionId: 'c1', repository: 'acme/web', ref: 'release/2.0', project: null, theme: null });
    scan.flush({ id: 'new-scan' });
    http.expectOne({ method: 'GET', url: API }).flush([{ ...SCAN, id: 'new-scan' }]);
    http.expectOne((request) => request.url.endsWith('/findings')).flush(FINDINGS);
    http.expectOne((request) => request.url.endsWith('/triage')).flush([]);
  });

  it('explains a refused repository scan, and what to do without a connection', async () => {
    await loaded([]);
    element.querySelector<HTMLButtonElement>('#add-tab-repo')!.click();
    http.expectOne('/api/git/repositories').flush([]);
    await fixture.whenStable();
    expect(element.querySelector('.repo-none')!.textContent).toContain('No repository is connected yet.');
  });

  it('shows why GitHub refused the scan', async () => {
    await loaded([]);
    element.querySelector<HTMLButtonElement>('#add-tab-repo')!.click();
    http.expectOne('/api/git/repositories').flush([
      { connectionId: 'c1', accountLogin: 'acme', fullName: 'acme/api', defaultBranch: 'main', isPrivate: true },
    ]);
    await fixture.whenStable();
    element.querySelector<HTMLFormElement>('#add-panel-repo')!.dispatchEvent(new Event('submit'));
    http
      .expectOne({ method: 'POST', url: `${API}/git` })
      .flush({ code: 'repository_too_large' }, { status: 413, statusText: 'Too large' });
    await fixture.whenStable();
    expect(element.querySelector('[role=alert]')!.textContent).toContain('The repository is too large to scan');
  });

  it('compares a report with the previous scan and marks new findings', async () => {
    const findings = {
      ...FINDINGS,
      items: FINDINGS.items.map((item, index) => ({ ...item, seenBefore: index === 1 })),
    };
    await loaded([{ ...SCAN, newCount: 1, goneCount: 3 }], findings);

    expect(element.querySelector('.compared')!.textContent).toContain(
      'Since the previous scan of this project: 1 new, 1 already known, 3 gone.',
    );
    const rows = element.querySelectorAll('tbody tr');
    expect(rows[0].querySelector('.new')!.textContent).toContain('New');
    expect(rows[1].querySelector('.new')).toBeNull();
  });

  it('does not mark findings as new in the first scan of a project', async () => {
    await loaded([{ ...SCAN, newCount: null, goneCount: null }]);

    expect(element.querySelector('.compared')).toBeNull();
    expect(element.querySelector('.new')).toBeNull();
  });

  it('says when a verdict was kept from an earlier scan', async () => {
    const verdict = {
      findingId: 'a', verdict: 'FALSE_POSITIVE', confidence: 80, reason: 'r', model: 'm',
      contextKind: 'method', contextLines: 10, review: null, carriedOver: true,
    };
    await loaded([SCAN], FINDINGS, [verdict]);

    expect(firstRow().querySelector('.carried')!.textContent).toContain('Kept from an earlier scan');
  });

  it('shows the reports of the chosen project, and imports into it', async () => {
    http.expectOne('/api/projects').flush([{ id: 'p1', name: 'payments-api' }]);
    http.expectOne({ method: 'GET', url: API }).flush([SCAN]);
    http.expectOne((r) => r.url.endsWith('/findings')).flush(FINDINGS);
    http.expectOne((r) => r.url.endsWith('/triage')).flush([]);
    await fixture.whenStable();
    answerActivity();
    await fixture.whenStable();

    const picker = element.querySelector<HTMLSelectElement>('#project')!;
    picker.value = 'p1';
    picker.dispatchEvent(new Event('change'));
    http.expectOne(`${API}?project=p1`).flush([]);
    await fixture.whenStable();

    expect(element.textContent).toContain('No report yet');
  });

  it('sends the chosen list or item with the scan', async () => {
    await loaded([]);
    const picker = element.querySelector<HTMLSelectElement>('#scan-theme')!;
    expect(picker.textContent).toContain('OWASP Top 10 2025: the whole list');
    expect(picker.textContent).toContain('A05 Injection');

    picker.value = 'owasp-top10-2025/A05';
    picker.dispatchEvent(new Event('change'));
    pick(new File(['PK'], 'code.zip'), '#code-zip');
    button('Start the scan').click();
    const sent = http.expectOne({ method: 'POST', url: `${API}/code` });
    expect((sent.request.body as FormData).get('theme')).toBe('owasp-top10-2025/A05');
    sent.flush({ ...SCAN, total: 0, theme: 'owasp-top10-2025/A05', job: { status: 'QUEUED', error: null } });
    await loaded(
      [{ ...SCAN, total: 0, theme: 'owasp-top10-2025/A05', job: { status: 'QUEUED', error: null } }],
      { ...FINDINGS, items: [], total: 0 },
    );

    expect(element.querySelector('.looked-for')!.textContent).toContain('Looked for: OWASP Top 10 2025: A05 Injection.');
  });

  it('shows the request of a ZAP alert as text, with its attack and evidence', async () => {
    const zap = {
      ...FINDINGS,
      items: [
        {
          id: 'z',
          ruleId: 'zap.40012',
          message: 'Cross Site Scripting (Reflected)',
          severity: 'HIGH',
          filePath: null,
          startLine: null,
          web: {
            method: 'GET',
            url: 'https://shop.example.test/search?q=x',
            param: 'q',
            attack: '<script>alert(1)</script>',
            evidence: '<script>alert(1)</script>',
          },
        },
      ],
      total: 1,
    };
    await loaded([{ ...SCAN, tool: 'ZAP 2.16.1' }], zap);

    expect(element.querySelector('.web-url')!.textContent).toContain('GET https://shop.example.test/search?q=x');
    expect(element.querySelector('.web-param')!.textContent).toContain('Parameter: q');
    // The client's address is not a link, and the attack is text, not HTML.
    expect(element.querySelector('table a[href*="shop.example.test"]')).toBeNull();
    expect(element.querySelector('table script')).toBeNull();
    const texts = [...element.querySelectorAll('.web-text')].map((pre) => pre.textContent);
    expect(texts).toEqual(['<script>alert(1)</script>', '<script>alert(1)</script>']);
    expect(element.textContent).not.toContain('No location');
  });

  it('marks a finding also shown by the dynamic scan and names the alert', async () => {
    const linked = {
      ...FINDINGS,
      items: [
        {
          ...FINDINGS.items[0],
          alsoFound: [
            {
              id: 'z',
              scanName: 'zap.json',
              ruleId: 'zap.40018',
              filePath: 'shop/src/UserRepository.java',
              startLine: 80,
              method: 'GET',
              url: 'https://shop.example.test/users?name=x',
            },
          ],
        },
        FINDINGS.items[1],
      ],
    };
    await loaded([SCAN], linked);

    const badges = [...element.querySelectorAll('.both')];
    expect(badges.length).toBe(1);
    expect(badges[0].textContent).toContain('SAST + DAST');
    expect(element.querySelector('.also-found')!.textContent).toContain(
      'Shown by the dynamic scan zap.json: GET https://shop.example.test/users?name=x',
    );
  });

  it('shows the method that handles the URL of a ZAP alert when it was found', async () => {
    const zap = {
      ...FINDINGS,
      items: [
        {
          id: 'z',
          ruleId: 'zap.40018',
          message: 'SQL Injection',
          severity: 'HIGH',
          filePath: 'src/main/java/shop/ProductController.java',
          startLine: 42,
          web: { method: 'GET', url: 'https://shop.example.test/api/products/1', param: 'sort', attack: null, evidence: null },
        },
      ],
      total: 1,
    };
    await loaded([SCAN], zap);

    expect(element.querySelector('.web-url')!.textContent).toContain('GET https://shop.example.test/api/products/1');
    expect(element.querySelector('.web-handler')!.textContent).toContain(
      'Handled by src/main/java/shop/ProductController.java:42',
    );
    expect(element.querySelector('.web-details')).toBeNull();
  });

  it('sends nothing about a theme when everything is wanted', async () => {
    await loaded([]);
    pick(new File(['PK'], 'code.zip'), '#code-zip');
    button('Start the scan').click();
    const sent = http.expectOne({ method: 'POST', url: `${API}/code` });
    expect((sent.request.body as FormData).get('theme')).toBeNull();
    sent.flush({ code: 'scanning_disabled' }, { status: 503, statusText: 'Unavailable' });
    await fixture.whenStable();
  });

  it('groups the findings by item and shows only one item on demand', async () => {
    const grouped = {
      ...FINDINGS,
      items: [
        { ...FINDINGS.items[0], themeItems: ['A05'] },
        { ...FINDINGS.items[1], themeItems: ['A04'] },
      ],
    };
    await loaded([SCAN], grouped, [], {
      ...NO_GROUPS,
      items: [
        { id: 'A04', title: 'Cryptographic Failures', count: 1 },
        { id: 'A05', title: 'Injection', count: 1 },
        { id: 'A01', title: 'Broken Access Control', count: 0 },
      ],
      ungrouped: 2,
    });

    const groups = element.querySelector('.theme-groups')!;
    expect(groups.textContent).toContain('Grouped by OWASP Top 10 2025:');
    expect(groups.textContent).toContain('A05 Injection');
    // An item with no finding is not offered.
    expect(groups.textContent).not.toContain('Broken Access Control');
    expect(groups.textContent).toContain('2 in no item');
    expect([...element.querySelectorAll('.theme-item')].map((badge) => badge.textContent!.trim())).toEqual([
      'A05',
      'A04',
    ]);

    const injection = [...element.querySelectorAll<HTMLButtonElement>('.theme-group')].find((b) =>
      b.textContent!.includes('Injection'),
    )!;
    injection.click();
    const filtered = http.expectOne((request) => request.url.endsWith('/findings'));
    expect(filtered.request.params.get('item')).toBe('A05');
    filtered.flush({ ...grouped, items: [grouped.items[0]], total: 1 });
    await fixture.whenStable();
    expect(injection.getAttribute('aria-pressed')).toBe('true');

    // The same item again shows them all.
    injection.click();
    const all = http.expectOne((request) => request.url.endsWith('/findings'));
    expect(all.request.params.has('item')).toBe(false);
    all.flush(grouped);
    await fixture.whenStable();
  });
});
