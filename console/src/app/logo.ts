import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * The Triage Warden mark: a shield carrying two chevrons.
 *
 * - The shield is the warden: it guards every action of the agent.
 * - The chevrons are a guard's rank stripes, and they also narrow downwards
 *   like a funnel: many findings go in, few real ones come out (triage).
 *
 * The same drawing is in public/favicon.svg. Keep the two in sync.
 */
@Component({
  selector: 'app-logo',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <svg
      xmlns="http://www.w3.org/2000/svg"
      viewBox="0 0 32 32"
      [attr.width]="size()"
      [attr.height]="size()"
      aria-hidden="true"
    >
      <defs>
        <linearGradient id="tw-logo" x1="5" y1="3" x2="27" y2="29" gradientUnits="userSpaceOnUse">
          <stop offset="0" stop-color="#6366f1" />
          <stop offset="1" stop-color="#22d3ee" />
        </linearGradient>
      </defs>
      <path
        fill="url(#tw-logo)"
        d="M16 2.5c3.7 2 7.5 3 11.5 3.2V15c0 7-4.6 12.2-11.5 14.6C9.1 27.2 4.5 22 4.5 15V5.7C8.5 5.5 12.3 4.5 16 2.5z"
      />
      <g fill="none" stroke="#fff" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round">
        <path d="M10 10.8 16 15.3 22 10.8" />
        <path d="M12.2 17.2 16 20 19.8 17.2" />
      </g>
    </svg>
  `,
  styles: `
    :host {
      display: inline-flex;
    }
  `,
})
export class Logo {
  readonly size = input(28);
}
