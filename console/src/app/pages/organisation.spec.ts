import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Role } from '../auth';
import { signInAs } from '../auth.testing';
import { I18n } from '../i18n/i18n';
import { OrganisationPage } from './organisation';

const MEMBERS = [
  { id: 'm1', name: 'Ada Lovelace', email: 'ada@example.test', role: 'OWNER', joinedAt: '2026-12-01T10:00:00Z', you: true },
  { id: 'm2', name: 'Bob Stone', email: 'bob@example.test', role: 'REVIEWER', joinedAt: '2026-12-02T10:00:00Z', you: false },
];

describe('OrganisationPage', () => {
  let fixture: ComponentFixture<OrganisationPage>;
  let http: HttpTestingController;
  let element: HTMLElement;

  async function open(role: Role): Promise<void> {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [OrganisationPage],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    TestBed.inject(I18n).lang.set('en');
    signInAs(role);
    fixture = TestBed.createComponent(OrganisationPage);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  }

  afterEach(() => http.verify());

  async function loaded(invitations: unknown[] = []): Promise<void> {
    http.expectOne('/api/organisation/members').flush(MEMBERS);
    for (const request of http.match('/api/organisation/invitations')) {
      request.flush(invitations);
    }
    await fixture.whenStable();
  }

  function button(label: string): HTMLButtonElement {
    const found = Array.from(element.querySelectorAll('button')).find((b) => b.textContent?.trim() === label);
    if (!found) {
      throw new Error(`No button "${label}"`);
    }
    return found;
  }

  it('shows the members to everyone, and no tools to a viewer', async () => {
    await open('VIEWER');
    await loaded();

    expect(element.textContent).toContain('Bob Stone');
    expect(element.textContent).toContain('Reviewer');
    expect(element.querySelector('select')).toBeNull();
    expect(element.textContent).not.toContain('Invitations');
    expect(element.textContent).toContain('Leave this organisation');
  });

  it('lets an admin change a role and remove a member, but not themself', async () => {
    await open('OWNER');
    await loaded();

    const selects = element.querySelectorAll<HTMLSelectElement>('tbody select');
    expect(selects).toHaveLength(1);
    selects[0].value = 'ADMIN';
    selects[0].dispatchEvent(new Event('change'));
    const change = http.expectOne('/api/organisation/members/m2');
    expect(change.request.method).toBe('PUT');
    expect(change.request.body).toEqual({ role: 'ADMIN' });
    change.flush({});
    await loaded();

    button('Remove').click();
    await fixture.whenStable();
    button('Confirm remove').click();
    expect(http.expectOne('/api/organisation/members/m2').request.method).toBe('DELETE');
  });

  it('creates an invitation and shows its link once', async () => {
    await open('ADMIN');
    await loaded();
    const roles = Array.from(element.querySelectorAll<HTMLOptionElement>('#invite-role option')).map((o) => o.value);
    expect(roles).toEqual(['ADMIN', 'REVIEWER', 'VIEWER']);

    const email = element.querySelector<HTMLInputElement>('#invite-email')!;
    email.value = 'carol@example.test';
    email.dispatchEvent(new Event('input'));
    element.querySelector<HTMLFormElement>('form.tw-form-grid')!.dispatchEvent(new Event('submit'));
    const invite = http.expectOne({ method: 'POST', url: '/api/organisation/invitations' });
    expect(invite.request.body).toEqual({ email: 'carol@example.test', role: 'VIEWER' });
    invite.flush({ id: 'i1', email: 'carol@example.test', role: 'VIEWER', expiresAt: '2026-12-09T10:00:00Z', token: 'abc' });
    http.expectOne({ method: 'GET', url: '/api/organisation/invitations' }).flush([
      { id: 'i1', email: 'carol@example.test', role: 'VIEWER', expiresAt: '2026-12-09T10:00:00Z' },
    ]);
    await fixture.whenStable();

    const link = element.querySelector<HTMLInputElement>('.copy input')!;
    expect(link.value).toMatch(/\/invite#abc$/);
    expect(element.textContent).toContain('shown only once');
    expect(element.textContent).toContain('carol@example.test');
  });

  it('explains why the last owner cannot leave', async () => {
    await open('OWNER');
    await loaded();

    button('Leave this organisation').click();
    await fixture.whenStable();
    button('Confirm leave').click();
    http.expectOne('/api/organisation/leave').flush({ code: 'last_owner' }, { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')?.textContent).toContain('at least one owner');
  });
});
