import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { signInAs } from '../auth.testing';
import { I18n } from '../i18n/i18n';
import { INVITE_WINDOW, InvitePage, InviteWindow } from './invite';

describe('InvitePage', () => {
  let fixture: ComponentFixture<InvitePage>;
  let http: HttpTestingController;
  let element: HTMLElement;
  let assign: ReturnType<typeof vi.fn>;
  let replaceState: ReturnType<typeof vi.fn>;

  async function open(hash: string): Promise<void> {
    assign = vi.fn();
    replaceState = vi.fn();
    // A fake window: the address of an invitation link, and no real navigation.
    const fakeWindow = {
      location: { hash, pathname: '/invite', origin: 'https://app.example.test', assign },
      history: { replaceState },
    } as unknown as InviteWindow;
    await TestBed.configureTestingModule({
      imports: [InvitePage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: INVITE_WINDOW, useValue: fakeWindow },
      ],
    }).compileComponents();
    TestBed.inject(I18n).lang.set('en');
    signInAs('VIEWER');
    fixture = TestBed.createComponent(InvitePage);
    http = TestBed.inject(HttpTestingController);
    element = fixture.nativeElement as HTMLElement;
  }

  afterEach(() => http.verify());

  const PREVIEW = { organisationName: 'Globex', email: 'ada@example.test', role: 'REVIEWER' };

  it('reads the secret after "#", removes it from the address and shows the invitation', async () => {
    await open('#secret-123');

    expect(replaceState).toHaveBeenCalledWith(null, '', '/invite');
    const preview = http.expectOne('/api/invitations/preview');
    expect(preview.request.body).toEqual({ token: 'secret-123' });
    preview.flush(PREVIEW);
    await fixture.whenStable();

    expect(element.textContent).toContain('Globex');
    expect(element.textContent).toContain('Reviewer');
  });

  it('joins, then opens the console', async () => {
    await open('#secret-123');
    http.expectOne('/api/invitations/preview').flush(PREVIEW);
    await fixture.whenStable();

    element.querySelector<HTMLButtonElement>('.actions button')!.click();
    const accept = http.expectOne('/api/invitations/accept');
    expect(accept.request.body).toEqual({ token: 'secret-123' });
    accept.flush({ id: 'org-2', name: 'Globex', role: 'REVIEWER' });

    expect(assign).toHaveBeenCalledWith('/');
  });

  it('warns and blocks when the invitation is for another email', async () => {
    await open('#secret-123');
    http.expectOne('/api/invitations/preview').flush({ ...PREVIEW, email: 'bob@example.test' });
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')?.textContent).toContain('another email');
    expect(element.querySelector<HTMLButtonElement>('.actions button')!.disabled).toBe(true);
  });

  it('says so when the link is used, revoked or expired', async () => {
    await open('#old');
    http
      .expectOne('/api/invitations/preview')
      .flush({ code: 'invitation_invalid' }, { status: 404, statusText: 'Not Found' });
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')?.textContent).toContain('not valid');
  });

  it('calls nothing when the link has no secret', async () => {
    await open('');
    await fixture.whenStable();

    expect(element.querySelector('[role=alert]')?.textContent).toContain('not valid');
  });
});
