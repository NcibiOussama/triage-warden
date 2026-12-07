import { HttpClient } from '@angular/common/http';
import { DOCUMENT, DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';

import { AuthService, ROLES, Role } from '../auth';
import { MessageKey } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { AuditLogCard } from './audit-log';
import { GitConnectionsCard } from './git-connections';
import { UsageCard } from './usage-card';
import { organisationError } from './organisation-errors';

interface Member {
  id: string;
  name: string | null;
  email: string | null;
  role: Role;
  joinedAt: string;
  you: boolean;
}

interface Invitation {
  id: string;
  email: string;
  role: Role;
  expiresAt: string;
}

interface CreatedInvitation extends Invitation {
  token: string;
}

/**
 * The current organisation: its name, members and invitations. Everyone sees
 * the members; admins and owners change them. The server checks every change
 * again: hiding a button here is for clarity only.
 */
@Component({
  selector: 'app-organisation-page',
  imports: [DatePipe, AuditLogCard, UsageCard, GitConnectionsCard],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './organisation.html',
  styleUrl: './organisation.css',
})
export class OrganisationPage {
  private readonly http = inject(HttpClient);
  private readonly document = inject(DOCUMENT);
  protected readonly auth = inject(AuthService);
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;

  protected readonly isAdmin = computed(() => this.auth.can('ADMIN'));
  protected readonly isOwner = computed(() => this.auth.can('OWNER'));

  protected readonly members = signal<Member[] | null>(null);
  protected readonly invitations = signal<Invitation[]>([]);
  protected readonly error = signal<MessageKey | null>(null);

  protected readonly name = signal(this.auth.me()?.organisation?.name ?? '');
  protected readonly renaming = signal(false);
  protected readonly renamed = signal(false);

  protected readonly inviteEmail = signal('');
  protected readonly inviteRole = signal<Role>('VIEWER');
  protected readonly inviting = signal(false);
  /** The link of the invitation just created. Shown once, never stored. */
  protected readonly createdLink = signal<{ email: string; link: string } | null>(null);
  protected readonly copied = signal(false);

  protected readonly confirmingRemove = signal<string | null>(null);
  protected readonly confirmingLeave = signal(false);

  /** Owners can give every role; admins every role but owner. */
  protected readonly assignableRoles = computed(() =>
    ROLES.filter((role) => role !== 'OWNER' || this.isOwner()),
  );

  constructor() {
    this.load();
  }

  protected roleLabel(role: Role): MessageKey {
    return `role.${role}`;
  }

  protected roleHelp(role: Role): MessageKey {
    return `role.${role}.help`;
  }

  /** An admin may change this member: not themself, and owners only by an owner. */
  protected canChange(member: Member): boolean {
    return this.isAdmin() && !member.you && (member.role !== 'OWNER' || this.isOwner());
  }

  protected rename(event: Event): void {
    event.preventDefault();
    this.renaming.set(true);
    this.renamed.set(false);
    this.error.set(null);
    this.http.put('/api/organisation', { name: this.name() }).subscribe({
      next: () => {
        this.renaming.set(false);
        this.renamed.set(true);
        this.auth.check();
      },
      error: (error: unknown) => this.fail(error, () => this.renaming.set(false)),
    });
  }

  protected changeRole(member: Member, role: Role): void {
    this.error.set(null);
    this.http.put(`/api/organisation/members/${member.id}`, { role }).subscribe({
      next: () => this.load(),
      error: (error: unknown) => this.fail(error, () => this.load()),
    });
  }

  protected remove(member: Member): void {
    this.error.set(null);
    this.confirmingRemove.set(null);
    this.http.delete(`/api/organisation/members/${member.id}`).subscribe({
      next: () => this.load(),
      error: (error: unknown) => this.fail(error),
    });
  }

  protected leave(): void {
    this.error.set(null);
    this.http.post('/api/organisation/leave', null).subscribe({
      next: () => this.document.defaultView?.location.assign('/'),
      error: (error: unknown) => this.fail(error, () => this.confirmingLeave.set(false)),
    });
  }

  protected invite(event: Event): void {
    event.preventDefault();
    this.inviting.set(true);
    this.createdLink.set(null);
    this.copied.set(false);
    this.error.set(null);
    this.http
      .post<CreatedInvitation>('/api/organisation/invitations', {
        email: this.inviteEmail(),
        role: this.inviteRole(),
      })
      .subscribe({
        next: (created) => {
          this.inviting.set(false);
          this.inviteEmail.set('');
          const origin = this.document.defaultView?.location.origin ?? '';
          this.createdLink.set({ email: created.email, link: `${origin}/invite#${created.token}` });
          this.loadInvitations();
        },
        error: (error: unknown) => this.fail(error, () => this.inviting.set(false)),
      });
  }

  protected copy(link: string): void {
    this.document.defaultView?.navigator.clipboard?.writeText(link).then(
      () => this.copied.set(true),
      () => this.copied.set(false),
    );
  }

  protected revoke(invitation: Invitation): void {
    this.error.set(null);
    this.http.delete(`/api/organisation/invitations/${invitation.id}`).subscribe({
      next: () => this.loadInvitations(),
      error: (error: unknown) => this.fail(error),
    });
  }

  private load(): void {
    this.http.get<Member[]>('/api/organisation/members').subscribe({
      next: (members) => this.members.set(members),
      error: (error: unknown) => this.fail(error),
    });
    this.loadInvitations();
  }

  private loadInvitations(): void {
    if (!this.isAdmin()) {
      return;
    }
    this.http.get<Invitation[]>('/api/organisation/invitations').subscribe({
      next: (invitations) => this.invitations.set(invitations),
      error: (error: unknown) => this.fail(error),
    });
  }

  private fail(error: unknown, after?: () => void): void {
    this.error.set(organisationError(error));
    after?.();
  }
}
