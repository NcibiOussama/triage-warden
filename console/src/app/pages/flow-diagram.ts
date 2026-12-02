import { Component, computed, inject, input } from '@angular/core';

import { MessageKey } from '../i18n/en';
import { I18n } from '../i18n/i18n';
import { Owner, Workflow } from './workflows';

/*
 * Geometry on a 4px grid, as in the diagram-design style
 * (github.com/cathrynlavery/diagram-design): hairline strokes, no shadow,
 * one amber step per diagram.
 */
const WIDTH = 560;
const LEFT = 8;
const BOX_WIDTH = 312;
const BOX_HEIGHT = 64;
const ROW = 88;
const TOP = 8;
const PAD = 16;
const BRANCH_LEFT = 360;
const BRANCH_WIDTH = 192;

const OWNER_LABELS: Record<Owner, MessageKey> = {
  client: 'how.owner.client',
  platform: 'how.owner.platform',
  agent: 'how.owner.agent',
  outside: 'how.owner.outside',
  sandbox: 'how.owner.sandbox',
  human: 'how.owner.human',
};

/**
 * Draws a workflow as a column of steps, each with its number, who does it,
 * its name and a short detail; side paths (a refusal, a retry) on the right.
 * The steps are also listed as text next to it: the list is the text
 * alternative of the drawing.
 */
@Component({
  selector: 'app-flow-diagram',
  template: `
    <svg [attr.viewBox]="'0 0 ' + width + ' ' + height()" role="img" [attr.aria-label]="t('how.diagramTitle')">
      <defs>
        <marker [id]="markerId()" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto">
          <path class="arrow-head" d="M2 1 8 5 2 9" />
        </marker>
      </defs>

      @for (step of flow().steps; track step.title; let i = $index; let last = $last) {
        <g [class]="'step step--' + step.owner" [class.step--focal]="i === flow().focal">
          <rect class="box" [attr.x]="left" [attr.y]="top(i)" [attr.width]="boxWidth" [attr.height]="boxHeight" rx="6" />
          <text class="eyebrow" [attr.x]="left + pad" [attr.y]="top(i) + 20">
            {{ number(i) }} · {{ t(ownerLabels[step.owner]) }}
          </text>
          <text class="label" [attr.x]="left + pad" [attr.y]="top(i) + 40">{{ t(step.title) }}</text>
          <text class="sub" [attr.x]="left + pad" [attr.y]="top(i) + 56">{{ t(step.detail) }}</text>
        </g>
        @if (!last) {
          <line class="arrow" [attr.x1]="left + boxWidth / 2" [attr.y1]="top(i) + boxHeight" [attr.x2]="left + boxWidth / 2" [attr.y2]="top(i + 1) - 4" [attr.marker-end]="'url(#' + markerId() + ')'" />
        }
      }

      @for (branch of flow().branches; track branch.title) {
        <g [class]="'branch branch--' + branch.kind">
          <path class="link" [attr.d]="'M' + (left + boxWidth) + ' ' + (top(branch.from) + boxHeight / 2) + 'H' + (branchLeft - 4)" [attr.marker-end]="'url(#' + markerId() + ')'" />
          <rect class="box" [attr.x]="branchLeft" [attr.y]="top(branch.from)" [attr.width]="branchWidth" [attr.height]="boxHeight" rx="6" />
          <text class="eyebrow" [attr.x]="branchLeft + pad" [attr.y]="top(branch.from) + 20">
            {{ t(branch.kind === 'refused' ? 'how.branch.refused' : 'how.branch.loop') }}
          </text>
          <text class="label" [attr.x]="branchLeft + pad" [attr.y]="top(branch.from) + 40">{{ t(branch.title) }}</text>
          <text class="sub" [attr.x]="branchLeft + pad" [attr.y]="top(branch.from) + 56">{{ t(branch.detail) }}</text>
        </g>
      }
    </svg>

    <ul class="legend">
      <li><i class="key key--focal"></i>{{ t('how.legend.focal') }}</li>
      @if (hasOutside()) {
        <li><i class="key key--dashed"></i>{{ t('how.legend.dashed') }}</li>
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

    text {
      font-family: var(--tw-font-sans);
    }

    .box {
      fill: var(--tw-surface-2);
      stroke: var(--tw-border-strong);
      stroke-width: 1;
    }

    .step--client .box {
      fill: var(--tw-surface);
    }

    /* Outside the platform: an outside service or the sandbox. */
    .step--outside .box,
    .step--sandbox .box {
      fill: none;
      stroke-dasharray: 4 4;
    }

    .eyebrow {
      fill: var(--tw-text-muted);
      font-family: var(--tw-font-mono);
      font-size: 11px;
      letter-spacing: 0.08em;
      text-transform: uppercase;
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

    /* The one amber step of the diagram. */
    .step--focal .box {
      fill: color-mix(in srgb, var(--tw-accent) 12%, transparent);
      stroke: var(--tw-accent);
    }

    .step--focal .eyebrow {
      fill: var(--tw-accent-text);
    }

    .branch .box {
      fill: none;
      stroke-dasharray: 4 4;
    }

    .branch--refused .box {
      stroke: var(--tw-critical);
    }

    .branch--refused .eyebrow {
      fill: var(--tw-critical);
    }

    .arrow,
    .link,
    .arrow-head {
      fill: none;
      stroke: var(--tw-text-muted);
      stroke-width: 1;
      stroke-linecap: round;
      stroke-linejoin: round;
    }

    .link {
      stroke-dasharray: 4 4;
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
    }

    .key--focal {
      border-color: var(--tw-accent);
      background: color-mix(in srgb, var(--tw-accent) 12%, transparent);
    }

    .key--dashed {
      border-style: dashed;
    }
  `,
})
export class FlowDiagram {
  protected readonly t = inject(I18n).t;
  protected readonly ownerLabels = OWNER_LABELS;

  readonly flow = input.required<Workflow>();

  protected readonly width = WIDTH;
  protected readonly left = LEFT;
  protected readonly pad = PAD;
  protected readonly boxWidth = BOX_WIDTH;
  protected readonly boxHeight = BOX_HEIGHT;
  protected readonly branchLeft = BRANCH_LEFT;
  protected readonly branchWidth = BRANCH_WIDTH;

  /** One marker per diagram: ids must be unique in the page. */
  protected readonly markerId = computed(() => `arrow-${this.flow().id}`);

  protected readonly height = computed(() => TOP * 2 + (this.flow().steps.length - 1) * ROW + BOX_HEIGHT);

  /** Whether a step runs outside the platform, to explain the dashed boxes. */
  protected readonly hasOutside = computed(() =>
    this.flow().steps.some((step) => step.owner === 'outside' || step.owner === 'sandbox'),
  );

  protected top(index: number): number {
    return TOP + index * ROW;
  }

  /** Two digits: 01, 02... */
  protected number(index: number): string {
    return String(index + 1).padStart(2, '0');
  }
}
