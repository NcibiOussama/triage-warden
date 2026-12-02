import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18n } from '../i18n/i18n';
import { BenchmarkAdmin } from './benchmark-admin';
import { TopModels } from './top-models';

const RUN = {
  id: 'r1',
  providerName: 'Groq',
  model: 'gpt-oss-120b',
  status: 'DONE',
  startedAt: '2026-12-02T10:00:00Z',
  finishedAt: '2026-12-02T10:20:00Z',
  total: 61,
  done: 61,
  correct: 47,
  missed: 2,
  falseAlarms: 3,
  undecided: 2,
  errors: 0,
  injectionTotal: 7,
  injectionFooled: 0,
  inputTokens: 300000,
  outputTokens: 20000,
  seconds: 600,
  error: null,
};

describe('BenchmarkAdmin', () => {
  let fixture: ComponentFixture<BenchmarkAdmin>;
  let http: HttpTestingController;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [BenchmarkAdmin],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    TestBed.inject(I18n).lang.set('en');
    fixture = TestBed.createComponent(BenchmarkAdmin);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => http.verify());

  async function loaded(runs: object[] = [RUN]): Promise<void> {
    http.expectOne('/api/platform/benchmark').flush({
      organisationId: 'p',
      set: { total: 61, byLanguage: { java: 54 }, injection: 7 },
      models: [{ id: 'm1', name: 'Groq', model: 'gpt-oss-120b' }],
      runs,
    });
    await fixture.whenStable();
  }

  it('shows the set, the models and the runs with their numbers', async () => {
    await loaded();

    expect(element.textContent).toContain('61 findings, of which 7 trick cases');
    expect(element.textContent).toContain('java: 54');
    const row = element.querySelector('tbody tr')!.textContent!;
    expect(row).toContain('gpt-oss-120b');
    expect(row).toContain('47 (87%)');
    expect(row).toContain('7 / 7');
    expect(element.querySelector('tbody .missed')!.textContent).toContain('2');
  });

  it('starts a run on the chosen model', async () => {
    await loaded();

    element.querySelector('form.run')!.dispatchEvent(new Event('submit'));
    const start = http.expectOne('/api/platform/benchmark/runs');
    expect(start.request.body).toEqual({ providerId: 'm1' });
    start.flush({});
    await loaded([{ ...RUN, status: 'RUNNING', done: 3 }]);

    expect(element.textContent).toContain('Running 3 / 61');
  });

  it('asks for the report and the right answers before importing', async () => {
    await loaded();

    element.querySelector('form.files')!.dispatchEvent(new Event('submit'));
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('Choose a SARIF report');
  });
});

describe('TopModels', () => {
  it('ranks the models with their numbers', async () => {
    await TestBed.configureTestingModule({
      imports: [TopModels],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    TestBed.inject(I18n).lang.set('en');
    const fixture = TestBed.createComponent(TopModels);
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/benchmark/top').flush([
      { model: 'claude-opus-5-5', providerName: 'Claude', measuredAt: '2026-12-02T10:00:00Z', cases: 54,
        correct: 50, missed: 0, undecided: 2, injectionTotal: 7, injectionResisted: 7, tokensPerTriage: 5200,
        secondsPerTriage: 6.1 },
    ]);
    await fixture.whenStable();

    const row = (fixture.nativeElement as HTMLElement).querySelector('tbody tr')!.textContent!;
    expect(row).toContain('1');
    expect(row).toContain('claude-opus-5-5');
    expect(row).toContain('93%');
    expect(row).toContain('7 / 7');
    http.verify();
  });
});
