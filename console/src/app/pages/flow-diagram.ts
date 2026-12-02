import { Component, computed, inject, input } from '@angular/core';

import { MessageKey } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { Owner, Workflow } from './workflows';

const BOX_WIDTH = 272;
const BOX_HEIGHT = 56;
const ROW = 84;
const TOP = 8;
const LEFT = 8;
const BRANCH_LEFT = 320;
const BRANCH_WIDTH = 232;

const OWNER_LABELS: Record<Owner, MessageKey> = {
  client: 'how.owner.client',
  platform: 'how.owner.platform',
  agent: 'how.owner.agent',
  outside: 'how.owner.outside',
  sandbox: 'how.owner.sandbox',
  human: 'how.owner.human',
};

/**
 * Draws a workflow as a column of steps, with its side paths on the right.
 * The steps are also listed as text next to it: the list is the text
 * alternative of the drawing.
 */
@Component({
  selector: 'app-flow-diagram',
  template: `
    <svg [attr.viewBox]="'0 0 560 ' + height()" role="img" [attr.aria-label]="t('how.diagramTitle')">
      <defs>
        <marker [id]="markerId()" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto">
          <path class="arrow-head" d="M2 1 8 5 2 9" />
        </marker>
      </defs>

      @for (step of flow().steps; track step.title; let i = $index; let last = $last) {
        <rect [class]="'box box--' + step.owner" [attr.x]="left" [attr.y]="top(i)" [attr.width]="boxWidth" [attr.height]="boxHeight" rx="8" />
        <text class="label" [attr.x]="left + boxWidth / 2" [attr.y]="top(i) + 23">{{ i + 1 }}. {{ t(step.title) }}</text>
        <text class="sub" [attr.x]="left + boxWidth / 2" [attr.y]="top(i) + 42">{{ t(step.detail) }}</text>
        @if (!last) {
          <line class="arrow" [attr.x1]="left + boxWidth / 2" [attr.y1]="top(i) + boxHeight" [attr.x2]="left + boxWidth / 2" [attr.y2]="top(i + 1) - 4" [attr.marker-end]="'url(#' + markerId() + ')'" />
        }
      }

      @for (branch of flow().branches; track branch.title) {
        <line class="arrow" [attr.x1]="left + boxWidth" [attr.y1]="top(branch.from) + boxHeight / 2" [attr.x2]="branchLeft - 4" [attr.y2]="top(branch.from) + boxHeight / 2" [attr.marker-end]="'url(#' + markerId() + ')'" />
        <rect [class]="'box box--' + branch.kind" [attr.x]="branchLeft" [attr.y]="top(branch.from)" [attr.width]="branchWidth" [attr.height]="boxHeight" rx="8" />
        <text class="label" [attr.x]="branchLeft + branchWidth / 2" [attr.y]="top(branch.from) + 23">{{ t(branch.title) }}</text>
        <text class="sub" [attr.x]="branchLeft + branchWidth / 2" [attr.y]="top(branch.from) + 42">{{ t(branch.detail) }}</text>
      }
    </svg>

    <ul class="legend">
      @for (owner of owners(); track owner) {
        <li><i [class]="'key key--' + owner"></i>{{ t(ownerLabels[owner]) }}</li>
      }
    </ul>
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--tw-space-3);
      align-content: start;
    }

    svg {
      width: 100%;
      height: auto;
    }

    .box {
      fill: var(--tw-surface);
      stroke: var(--tw-border-strong);
    }

    .box--platform {
      fill: var(--tw-surface-2);
    }

    .box--agent,
    .box--sandbox {
      fill: var(--tw-brand-soft);
      stroke: var(--tw-brand-text);
    }

    .box--outside,
    .box--sandbox {
      stroke-dasharray: 5 4;
    }

    .box--human {
      stroke: var(--tw-accent);
      stroke-width: 2;
    }

    .box--refused {
      fill: var(--tw-critical-soft);
      stroke: var(--tw-critical);
    }

    .box--loop {
      stroke-dasharray: 2 4;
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

    .legend {
      display: flex;
      flex-wrap: wrap;
      gap: var(--tw-space-2) var(--tw-space-4);
      margin: 0;
      padding: 0;
      color: var(--tw-text-muted);
      font-size: var(--tw-text-xs);
      list-style: none;
    }

    .legend li {
      display: inline-flex;
      align-items: center;
      gap: var(--tw-space-2);
    }

    .key {
      width: 0.875rem;
      height: 0.875rem;
      border: 1px solid var(--tw-border-strong);
      border-radius: 3px;
      background: var(--tw-surface);
    }

    .key--platform {
      background: var(--tw-surface-2);
    }

    .key--agent,
    .key--sandbox {
      border-color: var(--tw-brand-text);
      background: var(--tw-brand-soft);
    }

    .key--outside,
    .key--sandbox {
      border-style: dashed;
    }

    .key--human {
      border: 2px solid var(--tw-accent);
    }
  `,
})
export class FlowDiagram {
  protected readonly t = inject(I18n).t;
  protected readonly ownerLabels = OWNER_LABELS;

  readonly flow = input.required<Workflow>();

  protected readonly left = LEFT;
  protected readonly boxWidth = BOX_WIDTH;
  protected readonly boxHeight = BOX_HEIGHT;
  protected readonly branchLeft = BRANCH_LEFT;
  protected readonly branchWidth = BRANCH_WIDTH;

  /** One marker per diagram: ids must be unique in the page. */
  protected readonly markerId = computed(() => `arrow-${this.flow().id}`);

  protected readonly height = computed(() => TOP * 2 + (this.flow().steps.length - 1) * ROW + BOX_HEIGHT);

  /** The kinds of owner in this workflow, in the order they first appear. */
  protected readonly owners = computed(() => [...new Set(this.flow().steps.map((step) => step.owner))]);

  protected top(index: number): number {
    return TOP + index * ROW;
  }
}
