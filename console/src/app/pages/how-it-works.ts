import { Component } from '@angular/core';

interface Step {
  title: string;
  detail: string;
  owner: 'agent' | 'plane';
  explanation: string;
}

const BOX_HEIGHT = 56;
const ROW = 88;
const TOP = 16;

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
        <h1>How it works</h1>
        <span class="tw-badge tw-badge--brand">Planned: roadmap step 5</span>
      </div>
      <p class="tw-muted">
        The agent never touches a file or a repository itself. It asks, and the control plane
        decides. This is the path of one request.
      </p>
    </header>

    <section class="tw-card">
      <div class="tw-card__header">
        <h2>One tool request</h2>
        <div class="legend">
          <span><i class="key key--agent"></i>Agent runtime (Python)</span>
          <span><i class="key key--plane"></i>Control plane (Spring)</span>
        </div>
      </div>
      <div class="tw-card__body layout">
        <svg viewBox="0 0 500 544" role="img" aria-labelledby="flow-title">
          <title id="flow-title">
            Diagram of the six steps of a tool request. The steps are listed next to it.
          </title>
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
            <text class="label" x="136" [attr.y]="top(i) + 23">{{ i + 1 }}. {{ step.title }}</text>
            <text class="sub" x="136" [attr.y]="top(i) + 42">{{ step.detail }}</text>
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
          <text class="label" x="394" [attr.y]="top(2) + 23">If not allowed</text>
          <text class="sub" x="394" [attr.y]="top(2) + 42">blocked, or a human decides</text>
        </svg>

        <ol>
          @for (step of steps; track step.title) {
            <li>
              <strong>{{ step.title }}.</strong>
              {{ step.explanation }}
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

  protected readonly steps: Step[] = [
    {
      title: 'Agent asks for a tool',
      detail: 'example: read a file',
      owner: 'agent',
      explanation:
        'The model wants to read a file, search the code or run a test. It cannot do it itself: it sends a request.',
    },
    {
      title: 'Gateway receives it',
      detail: 'the only door to the tools',
      owner: 'plane',
      explanation: 'Every request arrives at one place, so nothing can go around the checks.',
    },
    {
      title: 'Policy check',
      detail: 'is this tool allowed?',
      owner: 'plane',
      explanation:
        'The policy of the project says which tools and which paths are allowed. A refused request is blocked. A sensitive one waits for a human.',
    },
    {
      title: 'Sandbox runs the tool',
      detail: 'container with no network',
      owner: 'plane',
      explanation:
        'The tool runs in a locked container, away from secrets and from the internet.',
    },
    {
      title: 'Audit record saved',
      detail: 'who, what, when, result',
      owner: 'plane',
      explanation: 'Each action is written down, so a human can review what the agent did.',
    },
    {
      title: 'Result goes back',
      detail: 'agent continues its loop',
      owner: 'agent',
      explanation: 'The agent reads the result and decides its next step, or gives its verdict.',
    },
  ];

  protected top(index: number): number {
    return TOP + index * ROW;
  }
}
