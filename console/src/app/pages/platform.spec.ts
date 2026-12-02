import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18n } from '../i18n/i18n';
import { PlatformPage } from './platform';

const ACME = {
  id: 'o1',
  name: 'Acme',
  createdAt: '2026-12-01T10:00:00Z',
  suspended: false,
  members: 3,
  owners: ['ada@acme.test'],
  reports: 2,
  findings: 40,
  triages: 7,
  llmCalls30Days: 12,
  lastActivity: '2026-12-02T09:00:00Z',
};

describe('PlatformPage', () => {
  let fixture: ComponentFixture<PlatformPage>;
  let http: HttpTestingController;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [PlatformPage],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    TestBed.inject(I18n).lang.set('en');
    fixture = TestBed.createComponent(PlatformPage);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => http.verify());

  async function loaded(organisations: unknown[] = [ACME]): Promise<void> {
    http.expectOne('/api/platform/organisations').flush(organisations);
    http.expectOne('/api/platform/summary').flush({
      organisations: 1,
      suspended: 0,
      people: 3,
      reports: 2,
      llmCalls30Days: 12,
    });
    await fixture.whenStable();
  }

  function button(label: string): HTMLButtonElement {
    const found = Array.from(element.querySelectorAll('button')).find((b) => b.textContent?.trim() === label);
    if (!found) {
      throw new Error(`No button "${label}"`);
    }
    return found;
  }

  it('shows each organisation with its counts and owners', async () => {
    await loaded();

    const row = element.querySelector('tbody tr')!.textContent!;
    expect(row).toContain('Acme');
    expect(row).toContain('ada@acme.test');
    expect(row).toContain('40');
    expect(row).toContain('Active');
    expect(element.querySelector('.metrics')!.textContent).toContain('People');
  });

  it('asks for a confirmation, then suspends and reloads', async () => {
    await loaded();

    button('Suspend').click();
    await fixture.whenStable();
    button('Confirm suspend').click();
    const suspend = http.expectOne('/api/platform/organisations/o1/suspend');
    expect(suspend.request.method).toBe('POST');
    suspend.flush({ ...ACME, suspended: true });
    await loaded([{ ...ACME, suspended: true }]);

    expect(element.querySelector('tbody tr')!.textContent).toContain('Suspended');
    expect(button('Resume')).toBeTruthy();
  });

  it('says so when the data cannot be loaded', async () => {
    http.expectOne('/api/platform/organisations').flush('', { status: 403, statusText: 'Forbidden' });
    http.expectOne('/api/platform/summary').flush('', { status: 403, statusText: 'Forbidden' });
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('could not be loaded');
  });
});
