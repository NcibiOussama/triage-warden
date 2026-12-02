import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { I18n } from '../i18n/i18n';
import { OnboardingPage } from './onboarding';

describe('OnboardingPage', () => {
  let fixture: ComponentFixture<OnboardingPage>;
  let http: HttpTestingController;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [OnboardingPage],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    TestBed.inject(I18n).lang.set('en');
    fixture = TestBed.createComponent(OnboardingPage);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
    await fixture.whenStable();
  });

  afterEach(() => http.verify());

  function typeName(value: string): void {
    const input = element.querySelector<HTMLInputElement>('#org-name')!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  function submit(): void {
    element.querySelector('form')!.dispatchEvent(new Event('submit'));
  }

  it('creates the organisation, then checks the session again', async () => {
    typeName('Acme Security');
    submit();

    const create = http.expectOne('/api/organisations');
    expect(create.request.method).toBe('POST');
    expect(create.request.body).toEqual({ name: 'Acme Security' });
    create.flush({ id: 'org-1', name: 'Acme Security', role: 'OWNER' });

    http.expectOne('/api/me');
  });

  it('asks for a name without calling the server', async () => {
    typeName('   ');
    submit();
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')?.textContent).toContain('Enter a name');
  });

  it('explains a refusal of the server', async () => {
    typeName('Acme');
    submit();
    http
      .expectOne('/api/organisations')
      .flush({ code: 'too_many_organisations' }, { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')?.textContent).toContain('too many organisations');
  });
});
