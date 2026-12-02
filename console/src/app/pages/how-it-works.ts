import { DOCUMENT } from '@angular/common';
import { Component, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';

import { I18n } from '../i18n/i18n';
import { FlowDiagram } from './flow-diagram';
import { WORKFLOWS, Workflow } from './workflows';

/**
 * Explains the main workflows of the platform, one tab each: a diagram and
 * the same steps as text, and whether it is available or planned.
 *
 * The tabs follow the WAI-ARIA tabs pattern: one tab in the Tab order, the
 * arrow keys, Home and End move between tabs and open them. The address
 * keeps the open tab (?flow=triage), so a link can point to one workflow.
 */
@Component({
  selector: 'app-how-it-works-page',
  imports: [FlowDiagram],
  template: `
    <header>
      <h1>{{ t('how.title') }}</h1>
      <p class="tw-muted">{{ t('how.intro') }}</p>
    </header>

    <div class="tabs" role="tablist" [attr.aria-label]="t('how.tabs')" (keydown)="onKey($event)">
      @for (flow of workflows; track flow.id) {
        <button
          type="button"
          role="tab"
          class="tab"
          [id]="'tab-' + flow.id"
          [attr.aria-selected]="flow.id === selected().id"
          [attr.aria-controls]="'panel-' + flow.id"
          [attr.tabindex]="flow.id === selected().id ? 0 : -1"
          (click)="select(flow.id)"
        >
          <i class="dot" [class.dot--planned]="flow.status === 'planned'" aria-hidden="true"></i>
          {{ t(flow.title) }}
          <span class="tw-sr-only">({{ t(flow.status === 'available' ? 'how.available' : 'how.planned') }})</span>
        </button>
      }
    </div>

    @let flow = selected();
    <section
      class="tw-card workflow"
      role="tabpanel"
      [id]="'panel-' + flow.id"
      [attr.aria-labelledby]="'tab-' + flow.id"
      tabindex="0"
    >
      <div class="tw-card__header">
        <h2>{{ t(flow.title) }}</h2>
        <span class="tw-badge" [class]="flow.status === 'available' ? 'tw-badge--success' : 'tw-badge--brand'">
          {{ t(flow.status === 'available' ? 'how.available' : 'how.planned') }}
        </span>
      </div>
      <div class="tw-card__body">
        <p class="intro">{{ t(flow.intro) }}</p>
        <div class="layout">
          <app-flow-diagram [flow]="flow" />
          <ol class="steps">
            @for (step of flow.steps; track step.title; let i = $index) {
              <li [class.focal]="i === flow.focal">
                <strong>{{ t(step.title) }}.</strong>
                {{ t(step.text) }}
              </li>
            }
          </ol>
        </div>
      </div>
    </section>
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--tw-space-6);
      max-width: 68rem;
    }

    /* Underline tabs: the open one in full text colour with an amber line. */
    .tabs {
      display: flex;
      gap: var(--tw-space-6);
      overflow-x: auto;
      border-bottom: 1px solid var(--tw-border);
      scrollbar-width: thin;
    }

    .tab {
      display: inline-flex;
      flex: none;
      align-items: center;
      gap: var(--tw-space-2);
      margin-bottom: -1px;
      padding: var(--tw-space-2) 0 var(--tw-space-3);
      border: none;
      border-bottom: 2px solid transparent;
      background: none;
      color: var(--tw-text-muted);
      font: inherit;
      font-size: var(--tw-text-sm);
      font-weight: 500;
      white-space: nowrap;
      cursor: pointer;
      transition: color var(--tw-transition);
    }

    .tab:hover {
      color: var(--tw-text);
    }

    .tab[aria-selected='true'] {
      border-bottom-color: var(--tw-accent);
      color: var(--tw-text);
    }

    .tab:focus-visible {
      border-radius: var(--tw-radius-sm);
      box-shadow: var(--tw-focus-ring);
      outline: none;
    }

    /* Available: a full green dot. Planned: a hollow one. */
    .dot {
      width: 0.4rem;
      height: 0.4rem;
      border-radius: 50%;
      background: var(--tw-success);
    }

    .dot--planned {
      border: 1px solid var(--tw-text-muted);
      background: transparent;
    }

    .workflow:focus-visible {
      box-shadow: var(--tw-focus-ring);
      outline: none;
    }

    .intro {
      margin-bottom: var(--tw-space-6);
      max-width: 60ch;
    }

    .layout {
      display: grid;
      grid-template-columns: minmax(0, 34rem) minmax(0, 1fr);
      gap: var(--tw-space-8);
      align-items: start;
    }

    .steps {
      display: grid;
      gap: var(--tw-space-3);
      margin: 0;
      padding-left: var(--tw-space-6);
      font-size: var(--tw-text-sm);
    }

    .steps li.focal::marker {
      color: var(--tw-accent-text);
      font-weight: 600;
    }

    @media (max-width: 64rem) {
      .layout {
        grid-template-columns: minmax(0, 1fr);
      }
    }
  `,
})
export class HowItWorksPage {
  protected readonly t = inject(I18n).t;
  protected readonly workflows = WORKFLOWS;

  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly document = inject(DOCUMENT);
  private readonly injector = inject(Injector);

  private readonly selectedId = signal(this.initial());

  protected readonly selected = computed<Workflow>(
    () => WORKFLOWS.find((flow) => flow.id === this.selectedId()) ?? WORKFLOWS[0],
  );

  protected select(id: string): void {
    this.selectedId.set(id);
    // The address keeps the open tab, without adding a history entry per click.
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: { flow: id },
      replaceUrl: true,
    });
  }

  /** Arrow keys, Home and End move to another tab and open it. */
  protected onKey(event: KeyboardEvent): void {
    const index = WORKFLOWS.findIndex((flow) => flow.id === this.selected().id);
    const last = WORKFLOWS.length - 1;
    const next =
      event.key === 'ArrowRight' ? (index === last ? 0 : index + 1)
      : event.key === 'ArrowLeft' ? (index === 0 ? last : index - 1)
      : event.key === 'Home' ? 0
      : event.key === 'End' ? last
      : null;
    if (next === null) {
      return;
    }
    event.preventDefault();
    const id = WORKFLOWS[next].id;
    this.select(id);
    afterNextRender(() => this.document.getElementById(`tab-${id}`)?.focus(), { injector: this.injector });
  }

  /** The tab named in the address, if it is a known one (the value is untrusted). */
  private initial(): string {
    const asked = this.route.snapshot.queryParamMap.get('flow');
    return WORKFLOWS.some((flow) => flow.id === asked) ? (asked as string) : WORKFLOWS[0].id;
  }
}
