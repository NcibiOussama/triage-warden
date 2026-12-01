import { Component, inject } from '@angular/core';

import { MessageKey } from '../i18n/en';
import { I18n } from '../i18n/i18n';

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
      <h1>{{ t('ds.title') }}</h1>
      <p class="tw-muted">{{ t('ds.subtitle') }}</p>
    </header>

    <section class="tw-card">
      <div class="tw-card__header"><h2>{{ t('ds.brand') }}</h2></div>
      <div class="tw-card__body brand">
        <div class="lockup">
          <app-logo [size]="64" />
          <span class="tw-wordmark"><span>Triage</span> Warden</span>
        </div>
        <div class="row sizes" [attr.aria-label]="t('ds.brandSizes')">
          <app-logo [size]="48" />
          <app-logo [size]="32" />
          <app-logo [size]="24" />
          <app-logo [size]="16" />
        </div>
        <p class="tw-muted">{{ t('ds.brandText') }}</p>
      </div>
    </section>

    <section class="tw-card">
      <div class="tw-card__header"><h2>{{ t('ds.colours') }}</h2></div>
      <div class="tw-card__body swatches">
        @for (swatch of swatches; track swatch.token) {
          <div class="swatch">
            <span class="chip" [style.background]="'var(' + swatch.token + ')'"></span>
            <span>{{ t(swatch.name) }}</span>
            <code class="tw-muted">{{ swatch.token }}</code>
          </div>
        }
      </div>
    </section>

    <section class="tw-card">
      <div class="tw-card__header"><h2>{{ t('ds.type') }}</h2></div>
      <div class="tw-card__body type">
        <h1>{{ t('ds.type.h1') }}</h1>
        <h2>{{ t('ds.type.h2') }}</h2>
        <p>{{ t('ds.type.body') }}</p>
        <p class="tw-muted">{{ t('ds.type.muted') }}</p>
        <p><code>JetBrains Mono: src/main/java/UserController.java:42</code></p>
      </div>
    </section>

    <section class="tw-card">
      <div class="tw-card__header"><h2>{{ t('ds.buttons') }}</h2></div>
      <div class="tw-card__body row">
        <button type="button" class="tw-btn tw-btn--primary">{{ t('ds.button.primary') }}</button>
        <button type="button" class="tw-btn">{{ t('ds.button.secondary') }}</button>
        <button type="button" class="tw-btn tw-btn--ghost">{{ t('ds.button.ghost') }}</button>
        <button type="button" class="tw-btn tw-btn--danger">{{ t('ds.button.danger') }}</button>
        <button type="button" class="tw-btn tw-btn--primary" disabled>{{ t('ds.button.disabled') }}</button>
        <button type="button" class="tw-btn tw-btn--sm">{{ t('ds.button.small') }}</button>
      </div>
    </section>

    <section class="tw-card">
      <div class="tw-card__header"><h2>{{ t('ds.badges') }}</h2></div>
      <div class="tw-card__body row">
        <span class="tw-badge tw-badge--critical">{{ t('severity.critical') }}</span>
        <span class="tw-badge tw-badge--high">{{ t('severity.high') }}</span>
        <span class="tw-badge tw-badge--medium">{{ t('severity.medium') }}</span>
        <span class="tw-badge tw-badge--low">{{ t('severity.low') }}</span>
        <span class="tw-badge tw-badge--success">{{ t('verdict.falsePositive') }}</span>
        <span class="tw-badge tw-badge--brand">{{ t('ds.badge.agent') }}</span>
        <span class="tw-badge">{{ t('verdict.needsReview') }}</span>
      </div>
    </section>

    <section class="tw-card">
      <div class="tw-card__header">
        <h2>{{ t('ds.table') }}</h2>
        <span class="tw-badge">{{ t('ds.sampleData') }}</span>
      </div>
      <div class="tw-table-wrap">
        <table class="tw-table">
          <thead>
            <tr>
              <th scope="col">{{ t('ds.col.finding') }}</th>
              <th scope="col">{{ t('ds.col.location') }}</th>
              <th scope="col">{{ t('ds.col.severity') }}</th>
              <th scope="col">{{ t('ds.col.verdict') }}</th>
              <th scope="col" class="tw-num">{{ t('ds.col.confidence') }}</th>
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
                    {{ t(finding.severityLabel) }}
                  </span>
                </td>
                <td>
                  <span class="tw-badge" [class]="finding.verdictClass">{{ t(finding.verdict) }}</span>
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
  protected readonly t = inject(I18n).t;

  protected readonly swatches: { name: MessageKey; token: string }[] = [
    { name: 'ds.colour.brand', token: '--tw-brand' },
    { name: 'ds.colour.brandSoft', token: '--tw-brand-soft' },
    { name: 'ds.colour.accent', token: '--tw-accent' },
    { name: 'ds.colour.background', token: '--tw-bg' },
    { name: 'ds.colour.surface', token: '--tw-surface' },
    { name: 'ds.colour.surface2', token: '--tw-surface-2' },
    { name: 'ds.colour.border', token: '--tw-border-strong' },
    { name: 'ds.colour.text', token: '--tw-text' },
    { name: 'ds.colour.textMuted', token: '--tw-text-muted' },
    { name: 'severity.critical', token: '--tw-critical' },
    { name: 'severity.high', token: '--tw-high' },
    { name: 'severity.medium', token: '--tw-medium' },
    { name: 'severity.low', token: '--tw-low' },
    { name: 'ds.colour.success', token: '--tw-success' },
  ];

  // Invented sample findings. The titles are technical terms and stay in English.
  protected readonly findings: Finding[] = [
    sample('SQL injection', 'UserRepository.java:88', 'critical', 'verdict.truePositive', '94%'),
    sample('Path traversal', 'FileController.java:41', 'high', 'verdict.needsReview', '58%'),
    sample('Weak hash (MD5)', 'ChecksumUtil.java:17', 'medium', 'verdict.falsePositive', '91%'),
    sample('Verbose error message', 'ErrorHandler.java:23', 'low', 'verdict.truePositive', '77%'),
  ];
}

type Severity = 'critical' | 'high' | 'medium' | 'low';
type Verdict = 'verdict.truePositive' | 'verdict.falsePositive' | 'verdict.needsReview';

interface Finding {
  title: string;
  location: string;
  severity: Severity;
  severityLabel: MessageKey;
  verdict: Verdict;
  verdictClass: string;
  confidence: string;
}

const VERDICT_CLASSES: Record<Verdict, string> = {
  'verdict.truePositive': 'tw-badge--critical',
  'verdict.falsePositive': 'tw-badge--success',
  'verdict.needsReview': '',
};

function sample(
  title: string,
  location: string,
  severity: Severity,
  verdict: Verdict,
  confidence: string,
): Finding {
  return {
    title,
    location,
    severity,
    severityLabel: `severity.${severity}`,
    verdict,
    verdictClass: VERDICT_CLASSES[verdict],
    confidence,
  };
}
