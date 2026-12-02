import { Component, inject } from '@angular/core';

import { I18n } from '../i18n/i18n';
import { FlowDiagram } from './flow-diagram';
import { WORKFLOWS } from './workflows';

/**
 * Explains the main workflows of the platform, each with a diagram and the
 * same steps as text. Each one says whether it is available or planned.
 */
@Component({
  selector: 'app-how-it-works-page',
  imports: [FlowDiagram],
  template: `
    <header>
      <h1>{{ t('how.title') }}</h1>
      <p class="tw-muted">{{ t('how.intro') }}</p>
    </header>

    <nav class="tw-card contents" [attr.aria-label]="t('how.contents')">
      <h2 class="contents__title">{{ t('how.contents') }}</h2>
      <ol>
        @for (flow of workflows; track flow.id) {
          <li>
            <button type="button" class="jump" (click)="jump(flow.id)">{{ t(flow.title) }}</button>
            <span class="tw-badge" [class]="flow.status === 'available' ? 'tw-badge--success' : 'tw-badge--brand'">
              {{ t(flow.status === 'available' ? 'how.available' : 'how.planned') }}
            </span>
          </li>
        }
      </ol>
    </nav>

    @for (flow of workflows; track flow.id) {
      <section class="tw-card workflow" [id]="'wf-' + flow.id" tabindex="-1">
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
              @for (step of flow.steps; track step.title) {
                <li>
                  <strong>{{ t(step.title) }}.</strong>
                  {{ t(step.text) }}
                </li>
              }
            </ol>
          </div>
        </div>
      </section>
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--tw-space-6);
      max-width: 68rem;
    }

    .contents {
      padding: var(--tw-space-4) var(--tw-space-6);
    }

    .contents__title {
      margin-bottom: var(--tw-space-2);
      font-size: var(--tw-text-sm);
      color: var(--tw-text-muted);
    }

    .contents ol {
      display: grid;
      gap: var(--tw-space-1);
      margin: 0;
      padding-left: var(--tw-space-6);
    }

    .contents li {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--tw-space-3);
    }

    .jump {
      padding: var(--tw-space-1) 0;
      border: none;
      background: none;
      color: var(--tw-brand-text);
      font: inherit;
      font-size: var(--tw-text-sm);
      font-weight: 500;
      text-decoration: underline;
      text-underline-offset: 0.15em;
      cursor: pointer;
    }

    .workflow:focus {
      outline: none;
    }

    .intro {
      margin-bottom: var(--tw-space-6);
      max-width: 60ch;
    }

    .layout {
      display: grid;
      grid-template-columns: minmax(0, 32rem) minmax(0, 1fr);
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

  protected jump(id: string): void {
    const section = document.getElementById(`wf-${id}`);
    section?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    // Move the keyboard focus too, so the next Tab starts from there.
    section?.focus({ preventScroll: true });
  }
}
