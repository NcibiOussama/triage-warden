import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * The Triage Warden mark, called "Lintel": the letters T and W in one sign.
 * The middle peak of the W rises to become the stem of the T, and the amber
 * beam on top is the bar of the T. It looks like a gate with a lintel: the
 * warden's gate that every action of the agent must pass.
 *
 * The letters take the colour of the surrounding text, so the mark works on
 * light and dark backgrounds. The same drawing is in public/favicon.svg.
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
      fill="none"
      aria-hidden="true"
    >
      <path
        d="M5.5 12 11 25 16 12 21 25 26.5 12"
        stroke="currentColor"
        stroke-width="3"
        stroke-linejoin="miter"
        stroke-miterlimit="6"
      />
      <path d="M4 6.5h24" stroke="#f59e0b" stroke-width="3" />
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
