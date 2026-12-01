import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18n } from '../i18n/i18n';
import { FindingsPage } from './findings';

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
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    fixture = TestBed.createComponent(FindingsPage);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => http.verify());

  async function loaded(scans: object[] = [SCAN], findings: object = FINDINGS): Promise<void> {
    http.expectOne({ method: 'GET', url: API }).flush(scans);
    if (scans.length > 0) {
      http
        .expectOne((request) => request.method === 'GET' && request.url.endsWith('/findings'))
        .flush(findings);
    }
    await fixture.whenStable();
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

  function pick(file: File | null): void {
    const input = element.querySelector<HTMLInputElement>('#sarif-file')!;
    Object.defineProperty(input, 'files', {
      configurable: true,
      value: { length: file ? 1 : 0, item: (index: number) => (index === 0 ? file : null) },
    });
    input.dispatchEvent(new Event('change'));
  }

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

  it('asks for a file before importing', async () => {
    await loaded([]);

    button('Import').click();
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('Choose a file first');
  });

  it('refuses a file over 10 MB without calling the server', async () => {
    await loaded([]);
    const big = new File(['x'], 'big.sarif');
    Object.defineProperty(big, 'size', { value: 10 * 1024 * 1024 + 1 });
    pick(big);

    button('Import').click();
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('larger than 10 MB');
  });

  it('explains why the server refused a file', async () => {
    await loaded([]);
    pick(new File(['hello'], 'notes.txt'));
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
});
