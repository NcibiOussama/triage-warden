import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { Role } from '../auth';
import { signInAs } from '../auth.testing';
import { I18n } from '../i18n/i18n';
import { ProjectsPage } from './projects';

const PAYMENTS = {
  id: 'p1',
  name: 'payments-api',
  description: 'Java service',
  createdAt: '2026-12-01T10:00:00Z',
  reports: 3,
  findings: 41,
  lastImport: '2026-12-02T10:00:00Z',
};

describe('ProjectsPage', () => {
  let fixture: ComponentFixture<ProjectsPage>;
  let http: HttpTestingController;
  let element: HTMLElement;

  async function open(role: Role): Promise<void> {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [ProjectsPage],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    TestBed.inject(I18n).lang.set('en');
    signInAs(role);
    fixture = TestBed.createComponent(ProjectsPage);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  }

  afterEach(() => http.verify());

  async function loaded(projects: object[] = [PAYMENTS]): Promise<void> {
    http.expectOne({ method: 'GET', url: '/api/projects' }).flush(projects);
    await fixture.whenStable();
  }

  function button(label: string): HTMLButtonElement {
    const found = Array.from(element.querySelectorAll('button')).find((b) => b.textContent?.trim() === label);
    if (!found) {
      throw new Error(`No button "${label}"`);
    }
    return found;
  }

  it('lists the projects with their numbers', async () => {
    await open('VIEWER');
    await loaded();

    const row = element.querySelector('tbody tr')!.textContent!;
    expect(row).toContain('payments-api');
    expect(row).toContain('Java service');
    expect(row).toContain('41');
    // A viewer neither creates nor changes projects.
    expect(element.querySelector('#project-name')).toBeNull();
    expect(element.querySelectorAll('tbody button')).toHaveLength(0);
  });

  it('lets a reviewer create a project', async () => {
    await open('REVIEWER');
    await loaded([]);

    const name = element.querySelector<HTMLInputElement>('#project-name')!;
    name.value = 'web';
    name.dispatchEvent(new Event('input'));
    element.querySelector('form')!.dispatchEvent(new Event('submit'));
    const create = http.expectOne({ method: 'POST', url: '/api/projects' });
    expect(create.request.body).toEqual({ name: 'web', description: '' });
    create.flush({});
    await loaded([{ ...PAYMENTS, id: 'p2', name: 'web', reports: 0, findings: 0, lastImport: null }]);

    expect(element.querySelector('tbody tr')!.textContent).toContain('web');
    expect(element.querySelectorAll('tbody button')).toHaveLength(0);
  });

  it('lets an admin delete a project after saying its reports go with it', async () => {
    await open('ADMIN');
    await loaded();

    button('Delete').click();
    await fixture.whenStable();
    expect(element.querySelector('td.actions')!.textContent).toContain('Its 3 reports will be deleted');
    button('Confirm delete').click();
    expect(http.expectOne('/api/projects/p1').request.method).toBe('DELETE');
  });

  it('explains a name already taken', async () => {
    await open('ADMIN');
    await loaded();

    const name = element.querySelector<HTMLInputElement>('#project-name')!;
    name.value = 'Payments-API';
    name.dispatchEvent(new Event('input'));
    element.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne({ method: 'POST', url: '/api/projects' }).flush({ code: 'project_name_taken' }, { status: 409, statusText: 'Conflict' });
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')!.textContent).toContain('already has this name');
  });
});
