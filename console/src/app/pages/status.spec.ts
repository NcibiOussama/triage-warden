import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { StatusPage } from './status';

describe('StatusPage', () => {
  let fixture: ComponentFixture<StatusPage>;
  let http: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    await TestBed.configureTestingModule({
      imports: [StatusPage],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    fixture = TestBed.createComponent(StatusPage);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function badges(): Promise<string[]> {
    await fixture.whenStable();
    const element = fixture.nativeElement as HTMLElement;
    return Array.from(element.querySelectorAll('.tw-badge')).map((b) => b.textContent!.trim());
  }

  it('shows "Checking" while the status loads', async () => {
    expect(await badges()).toEqual(['Up', 'Checking', 'Checking']);
    http.expectOne('/api/status');
  });

  it('shows everything up, with the agent runtime version', async () => {
    http
      .expectOne('/api/status')
      .flush({ controlPlane: 'up', agentRuntime: { reachable: true, version: '0.1.0' } });

    expect(await badges()).toEqual(['Up', 'Up', 'Up']);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('version 0.1.0');
  });

  it('shows the agent runtime down when the control plane cannot reach it', async () => {
    http
      .expectOne('/api/status')
      .flush({ controlPlane: 'up', agentRuntime: { reachable: false, version: null } });

    expect(await badges()).toEqual(['Up', 'Up', 'Down']);
  });

  it('shows the control plane down and the agent runtime unknown on an error', async () => {
    http.expectOne('/api/status').flush('', { status: 502, statusText: 'Bad Gateway' });

    expect(await badges()).toEqual(['Up', 'Down', 'Unknown']);
  });
});
