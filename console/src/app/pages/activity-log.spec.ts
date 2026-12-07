import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18n } from '../i18n/i18n';
import { ACTIVITY_POLL_MS, ActivityLog } from './activity-log';

const SCAN = '11111111-1111-1111-1111-111111111111';
const FINDING = 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa';

function event(id: number, code: string, params: object, level = 'INFO', findingId: string | null = FINDING) {
  return { id, findingId, at: '2026-12-02T10:00:0' + (id % 10) + 'Z', level, code, params };
}

describe('ActivityLog', () => {
  let fixture: ComponentFixture<ActivityLog>;
  let http: HttpTestingController;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [ActivityLog],
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: ACTIVITY_POLL_MS, useValue: 20 }],
    }).compileComponents();
    fixture = TestBed.createComponent(ActivityLog);
    fixture.componentRef.setInput('scanId', SCAN);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => http.verify());

  function answer(after: number, events: object[]): void {
    const request = http.expectOne((r) => r.url === `/api/scans/${SCAN}/activity`);
    expect(request.request.params.get('after')).toBe(String(after));
    request.flush(events);
  }

  function lines(): string[] {
    return Array.from(element.querySelectorAll('.line .text')).map((line) => line.textContent!.trim());
  }

  it('tells the story of a triage in sentences', async () => {
    fixture.detectChanges();
    answer(0, [
      event(1, 'import.parsed', { file: 'semgrep.sarif', tool: 'Semgrep OSS', total: 5 }, 'INFO', null),
      event(2, 'triage.started', { rule: 'java.sqli', location: 'src/A.java:12' }),
      event(3, 'llm.call', { provider: 'Groq', model: 'openai/gpt-oss-120b' }),
      event(4, 'llm.answer', { seconds: 2.4 }),
      event(5, 'triage.context', { kind: 'method', lines: 42 }),
      event(6, 'triage.verdict', { verdict: 'TRUE_POSITIVE', confidence: 91 }, 'SUCCESS'),
    ]);
    await fixture.whenStable();

    expect(lines()).toEqual([
      'Report semgrep.sarif read: 5 findings from Semgrep OSS.',
      'Triage of java.sqli at src/A.java:12.',
      'Calling Groq, model openai/gpt-oss-120b.',
      'Answer received in 2.4 s.',
      'The model was shown the method around the finding (42 lines).',
      'Verdict: True positive, 91% sure.',
    ]);
    expect(element.querySelectorAll('.line--nested')).toHaveLength(4);
    expect(element.querySelector('.line--SUCCESS .mark')!.textContent).toBe('✓');
  });

  it('explains a failure in the words of the console', async () => {
    fixture.detectChanges();
    answer(0, [event(1, 'triage.failed', { reason: 'no_provider' }, 'ERROR')]);
    await fixture.whenStable();

    expect(lines()[0]).toContain('No LLM provider is configured');
    expect(element.querySelector('.line--ERROR')).not.toBeNull();
  });

  it('tells the story of a scan of the code', async () => {
    fixture.detectChanges();
    answer(0, [
      event(1, 'scan.queued', { file: 'code.zip' }, 'INFO', null),
      event(2, 'scan.started', { minutes: 10 }, 'INFO', null),
      event(3, 'scan.tool', { tool: 'Opengrep', total: 3 }, 'INFO', null),
      event(4, 'scan.failed', { reason: 'worker_lost' }, 'ERROR', null),
    ]);
    await fixture.whenStable();

    expect(lines()).toEqual([
      'Code code.zip received; waiting for a scan worker.',
      'A scan worker started (limit: 10 minutes).',
      'Opengrep: 3 findings.',
      'Scan failed: The scan worker stopped answering.',
    ]);
  });

  it('shows text from outside as plain text, and unknown events safely', async () => {
    fixture.detectChanges();
    answer(0, [
      event(1, 'triage.started', { rule: '<img src=x onerror=alert(1)>', location: 'a' }),
      event(2, 'something.else', {}),
      event(3, 'triage.verdict', { verdict: 'HACKED', confidence: 5 }, 'SUCCESS'),
    ]);
    await fixture.whenStable();

    expect(lines()[0]).toContain('<img src=x onerror=alert(1)>');
    expect(element.querySelector('.log img')).toBeNull();
    expect(lines()[1]).toBe('Unknown step.');
    expect(lines()[2]).toContain('Needs review');
  });

  it('asks only for new events while a job runs, then once more when it ends', async () => {
    fixture.componentRef.setInput('live', true);
    fixture.detectChanges();
    answer(0, [event(1, 'triage.started', { rule: 'r', location: 'l' })]);
    await fixture.whenStable();

    await new Promise((resolve) => setTimeout(resolve, 30));
    answer(1, [event(2, 'llm.call', { provider: 'Groq', model: 'm' })]);

    fixture.componentRef.setInput('live', false);
    fixture.detectChanges();
    answer(2, []);
    await fixture.whenStable();

    expect(element.querySelector('.live')).toBeNull();
    expect(lines()).toHaveLength(2);
  });

  it('translates the log again when the language changes', async () => {
    fixture.detectChanges();
    answer(0, [event(1, 'llm.answer', { seconds: 1.5 })]);
    await fixture.whenStable();

    TestBed.inject(I18n).lang.set('fr');
    await fixture.whenStable();

    expect(lines()[0]).toBe('Réponse reçue en 1.5 s.');
  });
});
