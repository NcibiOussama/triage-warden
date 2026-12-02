import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';

import { AuthService } from '../auth';
import { MessageKey, en } from '../i18n/en';
import { I18n } from '../i18n/i18n';

/** A project as the server returns it: numbers only. */
export interface Project {
  id: string;
  name: string;
  description: string | null;
  createdAt: string;
  reports: number;
  findings: number;
  lastImport: string | null;
}

/**
 * The projects of the organisation: one code base each, with its reports
 * over time. Reviewers and up create them; admins rename and delete them
 * (deleting a project deletes its reports).
 */
@Component({
  selector: 'app-projects-page',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header>
      <h1>{{ t('projects.title') }}</h1>
      <p class="tw-muted">{{ t('projects.subtitle') }}</p>
    </header>

    @if (error(); as message) {
      <p class="tw-alert tw-alert--danger" role="alert">{{ t(message) }}</p>
    }

    @if (canCreate()) {
      <section class="tw-card">
        <div class="tw-card__header">
          <h2>{{ t('projects.new') }}</h2>
        </div>
        <form class="tw-card__body tw-form-grid" (submit)="create($event)" novalidate>
          <div class="tw-field">
            <label for="project-name">{{ t('projects.name') }}</label>
            <input id="project-name" class="tw-input" maxlength="80" [value]="name()" (input)="name.set($any($event.target).value)" />
          </div>
          <div class="tw-field">
            <label for="project-description">{{ t('projects.description') }}</label>
            <input
              id="project-description"
              class="tw-input"
              maxlength="500"
              [value]="description()"
              (input)="description.set($any($event.target).value)"
            />
          </div>
          <div class="tw-form-grid__wide">
            <button type="submit" class="tw-btn tw-btn--primary">{{ t('projects.create') }}</button>
          </div>
        </form>
      </section>
    }

    <section class="tw-card">
      <div class="tw-card__header">
        <h2>{{ t('projects.list') }}</h2>
      </div>
      @if (projects(); as list) {
        @if (list.length === 0) {
          <p class="tw-card__body tw-muted">{{ t('projects.empty') }}</p>
        } @else {
          <div class="tw-table-wrap">
            <table class="tw-table">
              <thead>
                <tr>
                  <th scope="col">{{ t('projects.name') }}</th>
                  <th scope="col">{{ t('projects.col.reports') }}</th>
                  <th scope="col">{{ t('projects.col.findings') }}</th>
                  <th scope="col">{{ t('projects.col.lastImport') }}</th>
                  @if (isAdmin()) {
                    <th scope="col"><span class="tw-sr-only">{{ t('org.col.actions') }}</span></th>
                  }
                </tr>
              </thead>
              <tbody>
                @for (project of list; track project.id) {
                  <tr>
                    <td>
                      @if (editing() === project.id) {
                        <form class="rename" (submit)="rename($event, project)" novalidate>
                          <input class="tw-input" maxlength="80" [attr.aria-label]="t('projects.name')" [value]="editName()" (input)="editName.set($any($event.target).value)" />
                          <button type="submit" class="tw-btn tw-btn--sm">{{ t('projects.save') }}</button>
                          <button type="button" class="tw-btn tw-btn--ghost tw-btn--sm" (click)="editing.set(null)">{{ t('findings.cancel') }}</button>
                        </form>
                      } @else {
                        <span class="name">{{ project.name }}</span>
                        @if (project.description) {
                          <span class="tw-muted description">{{ project.description }}</span>
                        }
                      }
                    </td>
                    <td class="tw-num">{{ project.reports }}</td>
                    <td class="tw-num">{{ project.findings }}</td>
                    <td class="tw-num">
                      @if (project.lastImport) {
                        {{ project.lastImport | date: 'medium' : undefined : i18n.lang() }}
                      } @else {
                        {{ t('platform.never') }}
                      }
                    </td>
                    @if (isAdmin()) {
                      <td class="actions">
                        @if (confirmingDelete() === project.id) {
                          <span class="small">{{ t('projects.deleteText', { reports: project.reports }) }}</span>
                          <button type="button" class="tw-btn tw-btn--danger tw-btn--sm" (click)="remove(project)">{{ t('projects.confirmDelete') }}</button>
                          <button type="button" class="tw-btn tw-btn--sm" (click)="confirmingDelete.set(null)">{{ t('findings.cancel') }}</button>
                        } @else if (editing() !== project.id) {
                          <button type="button" class="tw-btn tw-btn--sm" (click)="startEditing(project)">{{ t('projects.rename') }}</button>
                          <button type="button" class="tw-btn tw-btn--ghost tw-btn--sm" (click)="confirmingDelete.set(project.id)">{{ t('projects.delete') }}</button>
                        }
                      </td>
                    }
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      } @else {
        <p class="tw-card__body tw-muted">{{ t('findings.loading') }}</p>
      }
    </section>
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--tw-space-6);
      max-width: 64rem;
    }

    header h1 {
      margin: 0 0 var(--tw-space-2);
    }

    header p {
      margin: 0;
    }

    .name {
      font-weight: 600;
    }

    .description {
      display: block;
      font-size: var(--tw-text-sm);
    }

    .rename {
      display: flex;
      gap: var(--tw-space-2);
      align-items: center;
    }

    td.actions {
      text-align: right;
      white-space: nowrap;
    }

    td.actions .tw-btn {
      margin-left: var(--tw-space-2);
    }

    .small {
      font-size: var(--tw-text-sm);
    }
  `,
})
export class ProjectsPage {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  protected readonly i18n = inject(I18n);
  protected readonly t = this.i18n.t;

  protected readonly canCreate = computed(() => this.auth.can('REVIEWER'));
  protected readonly isAdmin = computed(() => this.auth.can('ADMIN'));

  protected readonly projects = signal<Project[] | null>(null);
  protected readonly error = signal<MessageKey | null>(null);
  protected readonly name = signal('');
  protected readonly description = signal('');
  protected readonly editing = signal<string | null>(null);
  protected readonly editName = signal('');
  protected readonly confirmingDelete = signal<string | null>(null);

  constructor() {
    this.load();
  }

  protected create(event: Event): void {
    event.preventDefault();
    if (!this.name().trim()) {
      this.error.set('projects.error.project_name_required');
      return;
    }
    this.error.set(null);
    this.http.post('/api/projects', { name: this.name(), description: this.description() }).subscribe({
      next: () => {
        this.name.set('');
        this.description.set('');
        this.load();
      },
      error: (failure: HttpErrorResponse) => this.error.set(errorKey(failure)),
    });
  }

  protected startEditing(project: Project): void {
    this.editName.set(project.name);
    this.editing.set(project.id);
  }

  protected rename(event: Event, project: Project): void {
    event.preventDefault();
    this.error.set(null);
    this.http.put(`/api/projects/${project.id}`, { name: this.editName(), description: project.description }).subscribe({
      next: () => {
        this.editing.set(null);
        this.load();
      },
      error: (failure: HttpErrorResponse) => this.error.set(errorKey(failure)),
    });
  }

  protected remove(project: Project): void {
    this.error.set(null);
    this.confirmingDelete.set(null);
    this.http.delete(`/api/projects/${project.id}`).subscribe({
      next: () => this.load(),
      error: (failure: HttpErrorResponse) => this.error.set(errorKey(failure)),
    });
  }

  private load(): void {
    this.http.get<Project[]>('/api/projects').subscribe({
      next: (projects) => this.projects.set(projects),
      error: () => this.error.set('projects.error.generic'),
    });
  }
}

/** A code of the server as a text; an unknown one gets a general text. */
function errorKey(failure: HttpErrorResponse): MessageKey {
  const body: unknown = failure.error;
  const code = typeof body === 'object' && body !== null && 'code' in body ? String(body.code) : '';
  const key = `projects.error.${code}`;
  return key in en ? (key as MessageKey) : 'projects.error.generic';
}
