import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18n } from '../i18n/i18n';
import { UsageCard, UsageReport } from './usage-card';

describe('UsageCard', () => {
  let fixture: ComponentFixture<UsageCard>;
  let http: HttpTestingController;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [UsageCard],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    TestBed.inject(I18n).lang.set('en');
    fixture = TestBed.createComponent(UsageCard);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => http.verify());

  async function answer(report: UsageReport): Promise<void> {
    http.expectOne('/api/usage').flush(report);
    await fixture.whenStable();
  }

  it('shows the tokens used against the limit, per day and model', async () => {
    await answer({
      limit: 2_000_000,
      used: 150,
      remaining: 1_999_850,
      days: [
        { day: '2026-12-02', model: 'gpt-oss-120b', inputTokens: 120, outputTokens: 30, calls: 1, estimated: false },
        { day: '2026-12-01', model: 'local-model', inputTokens: 40, outputTokens: 2, calls: 2, estimated: true },
      ],
    });

    expect(element.querySelector('.totals')!.textContent).toContain('150');
    expect(element.querySelector('.totals')!.textContent).toContain('2,000,000');
    expect(element.textContent).toContain('1,999,850 tokens left');
    const rows = Array.from(element.querySelectorAll('tbody tr')).map((row) => row.textContent!);
    expect(rows[0]).toContain('gpt-oss-120b');
    expect(rows[1]).toContain('estimated');
    expect(element.querySelector('[role=meter]')!.getAttribute('aria-valuenow')).toBe('150');
  });

  it('says so when the limit is reached', async () => {
    await answer({ limit: 100, used: 120, remaining: -20, days: [] });

    expect(element.querySelector('[role=alert]')!.textContent).toContain('limit is reached');
    expect(element.querySelector('.bar span')!.classList).toContain('full');
  });
});
