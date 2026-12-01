import { Component } from '@angular/core';

import { Logo } from '../logo';

/**
 * A living reference of the design system. Every example on this page uses
 * the real tokens and classes, so it cannot drift from the application.
 * The findings in the table are invented samples, not real results.
 */
@Component({
  selector: 'app-design-system-page',
  imports: [Logo],
  template: `
    <header class="head">
      <h1>Design system</h1>
      <p class="tw-muted">The colours, type and components of the console.</p>
    </header>

    <section class="tw-card">
      <div class="tw-card__header"><h2>Brand</h2></div>
      <div class="tw-card__body brand">
        <div class="lockup">
          <app-logo [size]="64" />
          <span class="tw-wordmark"><span>Triage</span> Warden</span>
        </div>
        <div class="row sizes" aria-label="The mark at 48, 32, 24 and 16 pixels">
          <app-logo [size]="48" />
          <app-logo [size]="32" />
          <app-logo [size]="24" />
          <app-logo [size]="16" />
        </div>
        <div class="gradient" role="img" aria-label="Brand gradient, indigo to cyan"></div>
        <p class="tw-muted">
          The shield is the warden: it guards every action of the agent. The two chevrons are a
          guard's rank stripes, and they narrow like a funnel: many findings go in, few real ones
          come out. The gradient is used for the logo and the line at the top of the screen,
          nowhere else.
        </p>
      </div>
    </section>

    <section class="tw-card">
      <div class="tw-card__header"><h2>Colours</h2></div>
      <div class="tw-card__body swatches">
        @for (swatch of swatches; track swatch.token) {
          <div class="swatch">
            <span class="chip" [style.background]="'var(' + swatch.token + ')'"></span>
            <span>{{ swatch.name }}</span>
            <code class="tw-muted">{{ swatch.token }}</code>
          </div>
        }
      </div>
    </section>

    <section class="tw-card">
      <div class="tw-card__header"><h2>Type</h2></div>
      <div class="tw-card__body type">
        <h1>Heading 1: IBM Plex Sans 600</h1>
        <h2>Heading 2: IBM Plex Sans 600</h2>
        <p>Body text: IBM Plex Sans 400. Clear at small sizes, made for interfaces.</p>
        <p class="tw-muted">Muted text, for secondary information.</p>
        <p><code>JetBrains Mono: src/main/java/UserController.java:42</code></p>
      </div>
    </section>

    <section class="tw-card">
      <div class="tw-card__header"><h2>Buttons</h2></div>
      <div class="tw-card__body row">
        <button type="button" class="tw-btn tw-btn--primary">Primary</button>
        <button type="button" class="tw-btn">Secondary</button>
        <button type="button" class="tw-btn tw-btn--ghost">Ghost</button>
        <button type="button" class="tw-btn tw-btn--danger">Danger</button>
        <button type="button" class="tw-btn tw-btn--primary" disabled>Disabled</button>
        <button type="button" class="tw-btn tw-btn--sm">Small</button>
      </div>
    </section>

    <section class="tw-card">
      <div class="tw-card__header"><h2>Badges</h2></div>
      <div class="tw-card__body row">
        <span class="tw-badge tw-badge--critical">Critical</span>
        <span class="tw-badge tw-badge--high">High</span>
        <span class="tw-badge tw-badge--medium">Medium</span>
        <span class="tw-badge tw-badge--low">Low</span>
        <span class="tw-badge tw-badge--success">False positive</span>
        <span class="tw-badge tw-badge--brand">Agent</span>
        <span class="tw-badge">Needs review</span>
      </div>
    </section>

    <section class="tw-card">
      <div class="tw-card__header">
        <h2>Table</h2>
        <span class="tw-badge">Sample data</span>
      </div>
      <div class="tw-table-wrap">
        <table class="tw-table">
          <thead>
            <tr>
              <th scope="col">Finding</th>
              <th scope="col">Location</th>
              <th scope="col">Severity</th>
              <th scope="col">Verdict</th>
              <th scope="col" class="tw-num">Confidence</th>
            </tr>
          </thead>
          <tbody>
            @for (finding of findings; track finding.location) {
              <tr>
                <td>{{ finding.title }}</td>
                <td>
                  <code>{{ finding.location }}</code>
                </td>
                <td>
                  <span class="tw-badge" [class]="'tw-badge--' + finding.severity">
                    {{ finding.severityLabel }}
                  </span>
                </td>
                <td>
                  <span class="tw-badge" [class]="finding.verdictClass">{{ finding.verdict }}</span>
                </td>
                <td class="tw-num">{{ finding.confidence }}</td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    </section>
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--tw-space-6);
      max-width: 60rem;
    }

    .row {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--tw-space-3);
    }

    .brand {
      display: grid;
      gap: var(--tw-space-4);
    }

    .lockup {
      display: flex;
      align-items: center;
      gap: var(--tw-space-4);
      font-size: 2rem;
    }

    .sizes {
      align-items: flex-end;
      gap: var(--tw-space-4);
    }

    .gradient {
      height: 3rem;
      border-radius: var(--tw-radius-md);
      background: var(--tw-gradient);
    }

    .swatches {
      display: grid;
      grid-template-columns: repeat(auto-fill, minmax(11rem, 1fr));
      gap: var(--tw-space-4);
    }

    .swatch {
      display: grid;
      gap: var(--tw-space-1);
      font-size: var(--tw-text-sm);
    }

    .chip {
      height: 3rem;
      border: 1px solid var(--tw-border);
      border-radius: var(--tw-radius-md);
    }

    .type {
      display: grid;
      gap: var(--tw-space-3);
    }
  `,
})
export class DesignSystemPage {
  protected readonly swatches = [
    { name: 'Brand', token: '--tw-brand' },
    { name: 'Brand soft', token: '--tw-brand-soft' },
    { name: 'Background', token: '--tw-bg' },
    { name: 'Surface', token: '--tw-surface' },
    { name: 'Surface 2', token: '--tw-surface-2' },
    { name: 'Border', token: '--tw-border-strong' },
    { name: 'Text', token: '--tw-text' },
    { name: 'Text muted', token: '--tw-text-muted' },
    { name: 'Critical', token: '--tw-critical' },
    { name: 'High', token: '--tw-high' },
    { name: 'Medium', token: '--tw-medium' },
    { name: 'Low', token: '--tw-low' },
    { name: 'Success', token: '--tw-success' },
  ];

  protected readonly findings = [
    {
      title: 'SQL injection',
      location: 'UserRepository.java:88',
      severity: 'critical',
      severityLabel: 'Critical',
      verdict: 'True positive',
      verdictClass: 'tw-badge--critical',
      confidence: '94%',
    },
    {
      title: 'Path traversal',
      location: 'FileController.java:41',
      severity: 'high',
      severityLabel: 'High',
      verdict: 'Needs review',
      verdictClass: '',
      confidence: '58%',
    },
    {
      title: 'Weak hash (MD5)',
      location: 'ChecksumUtil.java:17',
      severity: 'medium',
      severityLabel: 'Medium',
      verdict: 'False positive',
      verdictClass: 'tw-badge--success',
      confidence: '91%',
    },
    {
      title: 'Verbose error message',
      location: 'ErrorHandler.java:23',
      severity: 'low',
      severityLabel: 'Low',
      verdict: 'True positive',
      verdictClass: 'tw-badge--critical',
      confidence: '77%',
    },
  ];
}
