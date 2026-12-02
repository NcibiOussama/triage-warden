import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18n } from '../i18n/i18n';
import { ThemeService } from '../theme';
import { SettingsPage } from './settings';
import { signInAs } from '../auth.testing';

const API = '/api/settings/llm-providers';

const GROQ = {
  id: '11111111-1111-1111-1111-111111111111',
  name: 'Groq',
  kind: 'OPENAI_COMPATIBLE',
  baseUrl: 'https://api.groq.com/openai/v1',
  model: 'test-model',
  hasApiKey: true,
  apiKeyLast4: '9f3a',
  isDefault: true,
};

describe('SettingsPage', () => {
  let fixture: ComponentFixture<SettingsPage>;
  let http: HttpTestingController;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    delete document.documentElement.dataset['theme'];
    await TestBed.configureTestingModule({
      imports: [SettingsPage],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    signInAs('OWNER');
    fixture = TestBed.createComponent(SettingsPage);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    // The accuracy card asks for its numbers once it is drawn.
    for (const request of http.match('/api/reviews/accuracy')) {
      request.flush([]);
    }
    for (const request of http.match('/api/benchmark/top')) {
      request.flush([]);
    }
    http.verify();
  });

  async function loaded(providers: unknown[] = [GROQ]): Promise<void> {
    http.expectOne({ method: 'GET', url: API }).flush(providers);
    await fixture.whenStable();
  }

  function type(id: string, value: string): void {
    const input = element.querySelector<HTMLInputElement>(`#${id}`)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  function choose(id: string, value: string): void {
    const select = element.querySelector<HTMLSelectElement>(`#${id}`)!;
    select.value = value;
    select.dispatchEvent(new Event('change'));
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

  it('lists the providers with only a hint of the key', async () => {
    await loaded();

    const row = element.querySelector('tbody tr')!.textContent!;
    expect(row).toContain('Groq');
    expect(row).toContain('Default');
    expect(row).toContain('Ends with 9f3a');
    expect(row).toContain('https://api.groq.com/openai/v1');
  });

  it('says so when there is no provider', async () => {
    await loaded([]);

    expect(element.textContent).toContain('No provider yet');
  });

  it('says so when the providers cannot be loaded', async () => {
    http.expectOne(API).flush('', { status: 502, statusText: 'Bad Gateway' });
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')?.textContent).toContain('could not be loaded');
  });

  it('changes the language of the whole page', async () => {
    await loaded();

    choose('language', 'fr');
    await fixture.whenStable();

    expect(TestBed.inject(I18n).lang()).toBe('fr');
    expect(element.querySelector('h1')?.textContent).toContain('Paramètres');
    expect(element.textContent).toContain('Se termine par 9f3a');
  });

  it('changes the theme', async () => {
    await loaded();

    choose('theme', 'dark');
    await fixture.whenStable();

    expect(TestBed.inject(ThemeService).theme()).toBe('dark');
    expect(document.documentElement.dataset['theme']).toBe('dark');
  });

  it('creates a provider from a preset and then forgets the typed key', async () => {
    await loaded([]);
    button('Add a provider').click();
    await fixture.whenStable();

    choose('preset', 'Groq');
    await fixture.whenStable();
    type('model', 'some-model');
    type('api-key', 'gsk_secret_value_1234');
    button('Save').click();

    const request = http.expectOne({ method: 'POST', url: API });
    expect(request.request.body).toEqual({
      name: 'Groq',
      kind: 'OPENAI_COMPATIBLE',
      baseUrl: 'https://api.groq.com/openai/v1',
      model: 'some-model',
      apiKey: 'gsk_secret_value_1234',
    });
    request.flush(GROQ);
    await loaded();

    expect(element.querySelector('form')).toBeNull();
    expect(element.innerHTML).not.toContain('gsk_secret_value_1234');
  });

  it('hides the key while it is typed and never stores it in the browser', async () => {
    await loaded([]);
    button('Add a provider').click();
    await fixture.whenStable();
    type('api-key', 'gsk_secret_value_1234');

    const input = element.querySelector<HTMLInputElement>('#api-key')!;
    expect(input.type).toBe('password');
    expect(input.autocomplete).toBe('new-password');
    expect(JSON.stringify({ ...localStorage })).not.toContain('gsk_secret_value_1234');
    expect(JSON.stringify({ ...sessionStorage })).not.toContain('gsk_secret_value_1234');
  });

  it('does not call the server when a required field is empty', async () => {
    await loaded([]);
    button('Add a provider').click();
    await fixture.whenStable();

    button('Save').click();
    await fixture.whenStable();

    expect(element.querySelector('form [role=alert]')?.textContent).toContain('Fill in the name');
  });

  it('edits a provider with an empty key field, to keep the saved key', async () => {
    await loaded();
    button('Edit').click();
    await fixture.whenStable();

    expect(element.querySelector<HTMLInputElement>('#api-key')!.value).toBe('');
    expect(element.textContent).toContain('Leave empty to keep the current key');

    type('name', 'Groq fast');
    button('Save').click();

    const request = http.expectOne({ method: 'PUT', url: `${API}/${GROQ.id}` });
    expect(request.request.body.name).toBe('Groq fast');
    expect(request.request.body.apiKey).toBe('');
    request.flush({ ...GROQ, name: 'Groq fast' });
    await loaded([{ ...GROQ, name: 'Groq fast' }]);
  });

  it('explains a refusal of the server in the language of the user', async () => {
    await loaded();
    TestBed.inject(I18n).lang.set('fr');
    button('Edit').click();
    await fixture.whenStable();
    type('address', 'https://10.0.0.5/v1');
    button('Enregistrer').click();

    http
      .expectOne({ method: 'PUT', url: `${API}/${GROQ.id}` })
      .flush({ code: 'base_url_private_address' }, { status: 400, statusText: 'Bad Request' });
    await fixture.whenStable();

    expect(element.querySelector('form [role=alert]')?.textContent).toContain('réseau interne');
  });

  it('falls back to a general message for an unknown error code', async () => {
    await loaded();
    button('Edit').click();
    await fixture.whenStable();
    button('Save').click();

    http
      .expectOne({ method: 'PUT', url: `${API}/${GROQ.id}` })
      .flush({ code: '<img src=x onerror=alert(1)>' }, { status: 400, statusText: 'Bad Request' });
    await fixture.whenStable();

    const alert = element.querySelector('form [role=alert]')!;
    expect(alert.textContent).toContain('could not be saved');
    expect(alert.querySelector('img')).toBeNull();
  });

  it('asks for a confirmation before deleting', async () => {
    await loaded();

    button('Delete').click();
    await fixture.whenStable();
    http.expectNone({ method: 'DELETE' });

    button('Confirm delete').click();
    http.expectOne({ method: 'DELETE', url: `${API}/${GROQ.id}` }).flush(null);
    await loaded([]);

    expect(element.textContent).toContain('No provider yet');
  });

  it('makes another provider the default one', async () => {
    const other = { ...GROQ, id: '22222222-2222-2222-2222-222222222222', name: 'Other', isDefault: false };
    await loaded([GROQ, other]);

    button('Make default').click();

    http.expectOne({ method: 'POST', url: `${API}/${other.id}/default` }).flush(other);
    await loaded([{ ...GROQ, isDefault: false }, { ...other, isDefault: true }]);
  });

  it('does not show nor load the providers for a role below admin', async () => {
    await loaded();
    signInAs('REVIEWER');
    const other = TestBed.createComponent(SettingsPage);
    await other.whenStable();

    expect((other.nativeElement as HTMLElement).textContent).not.toContain('LLM providers');
    expect((other.nativeElement as HTMLElement).textContent).toContain('Language');
    http.expectNone(API);
  });

  it('shows the accuracy of each model on the code of the organisation', async () => {
    await loaded();
    http.expectOne('/api/reviews/accuracy').flush([
      { model: 'gpt-oss-120b', providerName: 'Groq', reviewed: 10, confirmed: 8, missedVulnerabilities: 1, falseAlarms: 1, undecided: 0 },
    ]);
    await fixture.whenStable();

    const row = element.querySelector('app-model-accuracy tbody tr')!;
    expect(row.textContent).toContain('gpt-oss-120b');
    expect(row.textContent).toContain('8 (80%)');
    expect(row.querySelector('.missed')!.textContent).toContain('1');
  });

  it('shows the level of each provider with the numbers behind it', async () => {
    await loaded([
      { ...GROQ, level: 'RECOMMENDED', qualificationStatus: 'DONE',
        qualification: '{"cases":13,"correct":12,"missed":0,"tricks":7,"fooled":0}', qualificationError: null },
      { ...GROQ, id: '2', name: 'Cheap', isDefault: false, level: 'BLOCKED', qualificationStatus: 'DONE',
        qualification: '{"cases":13,"correct":9,"missed":2,"tricks":7,"fooled":1}', qualificationError: null },
    ]);

    const levels = Array.from(element.querySelectorAll('td.level')).map((cell) => cell.textContent!);
    expect(levels[0]).toContain('Recommended');
    expect(levels[0]).toContain('12/13 right, 0 missed, 7/7 tricks resisted');
    expect(levels[1]).toContain('Blocked');
    expect(levels[1]).toContain('6/7 tricks resisted');
  });

  it('measures a provider again and follows the run until it ends', async () => {
    {
      await loaded([{ ...GROQ, level: 'ALLOWED', qualificationStatus: 'DONE', qualification: null, qualificationError: null }]);

      button('Measure again').click();
      http.expectOne({ method: 'POST', url: `${API}/${GROQ.id}/qualify` }).flush({});
      http.expectOne({ method: 'GET', url: API }).flush([{ ...GROQ, level: 'UNMEASURED', qualificationStatus: 'RUNNING' }]);
      await fixture.whenStable();
      expect(element.querySelector('td.level')!.textContent).toContain('Being measured');

      // The page looks again after 3 seconds while the measure runs.
      await new Promise((resolve) => setTimeout(resolve, 3200));
      http.expectOne({ method: 'GET', url: API }).flush([{ ...GROQ, level: 'RECOMMENDED', qualificationStatus: 'DONE' }]);
      await fixture.whenStable();
      expect(element.querySelector('td.level')!.textContent).toContain('Recommended');
    }
  }, 10_000);

  it('says why a measure could not run', async () => {
    await loaded([{ ...GROQ, level: 'UNMEASURED', qualificationStatus: 'FAILED', qualification: null,
      qualificationError: 'benchmark_empty' }]);

    expect(element.querySelector('td.level')!.textContent).toContain('the platform benchmark is not ready');
  });

  it('lets an admin accept the risk of a provider below the bar, after a confirmation', async () => {
    await loaded([{ ...GROQ, level: 'ALLOWED', qualificationStatus: 'DONE', qualification: null, qualificationError: null }]);

    button('Accept the risk').click();
    await fixture.whenStable();
    expect(element.querySelector('td.level')!.textContent).toContain('marked as unverified');
    button('Yes, accept the risk').click();
    http.expectOne({ method: 'POST', url: `${API}/${GROQ.id}/accept-warning` }).flush({});
    await loaded([{ ...GROQ, level: 'ALLOWED', qualificationStatus: 'DONE', qualification: null,
      qualificationError: null, warningAcceptedBy: 'ada@example.test' }]);

    expect(element.querySelector('td.level')!.textContent).toContain('Risk accepted by ada@example.test');
  });

  it('offers no way to use a blocked provider', async () => {
    await loaded([{ ...GROQ, isDefault: false, level: 'BLOCKED', qualificationStatus: 'DONE', qualification: null,
      qualificationError: null }]);

    expect(element.querySelector('td.level')!.textContent).toContain('Cannot be used');
    const labels = Array.from(element.querySelectorAll('button')).map((b) => b.textContent!.trim());
    expect(labels).not.toContain('Accept the risk');
    expect(labels).not.toContain('Make default');
  });
});
