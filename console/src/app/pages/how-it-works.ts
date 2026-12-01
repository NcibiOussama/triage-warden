import { Component, inject } from '@angular/core';

import { MessageKey } from '../i18n/en';
import { I18n } from '../i18n/i18n';

interface Step {
  title: MessageKey;
  detail: MessageKey;
  text: MessageKey;
  owner: 'agent' | 'plane';
}

const BOX_HEIGHT = 56;
const ROW = 88;
const TOP = 16;

/** Who does each of the six steps. Their texts are how.step1 to how.step6. */
const STEP_OWNERS: readonly Step['owner'][] = ['agent', 'plane', 'plane', 'plane', 'plane', 'agent'];

/**
 * Explains, with a diagram, how one tool request of the agent is checked.
 * The diagram and the numbered list are built from the same data, so they
 * always say the same thing. The list is also the text alternative of the
 * drawing for screen readers.
 */
@Component({
  selector: 'app-how-it-works-page',
  template: `
    <header class="head">
      <div class="title">
        <h1>{{ t('how.title') }}</h1>
        <span class="tw-badge tw-badge--brand">{{ t('how.planned') }}</span>
      </div>
      <p class="tw-muted">{{ t('how.intro') }}</p>
    </header>

    <section class="tw-card">
      <div class="tw-card__header">
        <h2>{{ t('how.cardTitle') }}</h2>
        <div class="legend">
          <span><i class="key key--agent"></i>{{ t('how.legendAgent') }}</span>
          <span><i class="key key--plane"></i>{{ t('how.legendPlane') }}</span>
        </div>
      </div>
      <div class="tw-card__body layout">
        <svg viewBox="0 0 500 544" role="img" aria-labelledby="flow-title">
          <title id="flow-title">{{ t('how.diagramTitle') }}</title>
          <defs>
            <marker
              id="flow-arrow"
              viewBox="0 0 10 10"
              refX="8"
              refY="5"
              markerWidth="7"
              markerHeight="7"
              orient="auto"
            >
              <path class="arrow-head" d="M2 1 8 5 2 9" />
            </marker>
          </defs>

          @for (step of steps; track step.title; let i = $index; let last = $last) {
            <rect
              class="box"
              [class.box--agent]="step.owner === 'agent'"
              x="16"
              [attr.y]="top(i)"
              width="240"
              [attr.height]="boxHeight"
              rx="8"
            />
            <text class="label" x="136" [attr.y]="top(i) + 23">{{ i + 1 }}. {{ t(step.title) }}</text>
            <text class="sub" x="136" [attr.y]="top(i) + 42">{{ t(step.detail) }}</text>
            @if (!last) {
              <line
                class="arrow"
                x1="136"
                [attr.y1]="top(i) + boxHeight"
                x2="136"
                [attr.y2]="top(i + 1) - 4"
                marker-end="url(#flow-arrow)"
              />
            }
          }

          <line
            class="arrow"
            x1="256"
            [attr.y1]="top(2) + boxHeight / 2"
            x2="300"
            [attr.y2]="top(2) + boxHeight / 2"
            marker-end="url(#flow-arrow)"
          />
          <rect
            class="box box--refused"
            x="304"
            [attr.y]="top(2)"
            width="180"
            [attr.height]="boxHeight"
            rx="8"
          />
          <text class="label" x="394" [attr.y]="top(2) + 23">{{ t('how.refused.title') }}</text>
          <text class="sub" x="394" [attr.y]="top(2) + 42">{{ t('how.refused.detail') }}</text>
        </svg>

        <ol>
          @for (step of steps; track step.title) {
            <li>
              <strong>{{ t(step.title) }}.</strong>
              {{ t(step.text) }}
            </li>
          }
        </ol>
      </div>
    </section>
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--tw-space-6);
      max-width: 64rem;
    }

    .title {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--tw-space-3);
      margin-bottom: var(--tw-space-1);
    }

    .legend {
      display: flex;
      flex-wrap: wrap;
      gap: var(--tw-space-4);
      color: var(--tw-text-muted);
      font-size: var(--tw-text-xs);
    }

    .legend span {
      display: inline-flex;
      align-items: center;
      gap: var(--tw-space-2);
    }

    .key {
      width: 0.875rem;
      height: 0.875rem;
      border: 1px solid var(--tw-border-strong);
      border-radius: 3px;
      background: var(--tw-surface-2);
    }

    .key--agent {
      border-color: var(--tw-brand-text);
      background: var(--tw-brand-soft);
    }

    .layout {
      display: grid;
      grid-template-columns: minmax(0, 30rem) minmax(0, 1fr);
      gap: var(--tw-space-8);
      align-items: start;
    }

    svg {
      width: 100%;
      height: auto;
    }

    .box {
      fill: var(--tw-surface-2);
      stroke: var(--tw-border-strong);
    }

    .box--agent {
      fill: var(--tw-brand-soft);
      stroke: var(--tw-brand-text);
    }

    .box--refused {
      fill: var(--tw-critical-soft);
      stroke: var(--tw-critical);
    }

    .label,
    .sub {
      text-anchor: middle;
      font-family: var(--tw-font-sans);
    }

    .label {
      fill: var(--tw-text);
      font-size: 14px;
      font-weight: 500;
    }

    .sub {
      fill: var(--tw-text-muted);
      font-size: 12px;
    }

    .arrow,
    .arrow-head {
      fill: none;
      stroke: var(--tw-text-muted);
      stroke-width: 1.5;
      stroke-linecap: round;
      stroke-linejoin: round;
    }

    ol {
      display: grid;
      gap: var(--tw-space-3);
      margin: 0;
      padding-left: var(--tw-space-6);
      font-size: var(--tw-text-sm);
    }

    @media (max-width: 60rem) {
      .layout {
        grid-template-columns: minmax(0, 1fr);
      }
    }
  `,
})
export class HowItWorksPage {
  protected readonly boxHeight = BOX_HEIGHT;

  protected readonly t = inject(I18n).t;

  protected readonly steps: Step[] = STEP_OWNERS.map((owner, index) => ({
    title: `how.step${index + 1}.title` as MessageKey,
    detail: `how.step${index + 1}.detail` as MessageKey,
    text: `how.step${index + 1}.text` as MessageKey,
    owner,
  }));

  protected top(index: number): number {
    return TOP + index * ROW;
  }
}
