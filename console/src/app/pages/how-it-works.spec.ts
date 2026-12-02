import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';

import { I18n } from '../i18n/i18n';
import { HowItWorksPage } from './how-it-works';
import { WORKFLOWS } from './workflows';

describe('HowItWorksPage', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
  });

  async function render(flow?: string): Promise<HTMLElement> {
    if (flow) {
      // The page reads the open tab from the address once, when it starts.
      TestBed.overrideProvider(ActivatedRoute, {
        useValue: { snapshot: { queryParamMap: convertToParamMap({ flow }) } },
      });
    }
    const fixture = TestBed.createComponent(HowItWorksPage);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  function tabs(element: HTMLElement): HTMLButtonElement[] {
    return Array.from(element.querySelectorAll<HTMLButtonElement>('[role=tab]'));
  }

  function selected(element: HTMLElement): HTMLButtonElement {
    return tabs(element).find((tab) => tab.getAttribute('aria-selected') === 'true')!;
  }

  it('has one tab per workflow, with its status, and opens the first one', async () => {
    const element = await render();

    expect(tabs(element)).toHaveLength(WORKFLOWS.length);
    expect(tabs(element).map((tab) => tab.querySelector('.tw-sr-only')!.textContent!.trim())).toEqual(
      WORKFLOWS.map((flow) => (flow.status === 'available' ? '(Available)' : '(Planned)')),
    );
    expect(selected(element).id).toBe(`tab-${WORKFLOWS[0].id}`);
    expect(element.querySelectorAll('[role=tabpanel]')).toHaveLength(1);
    expect(element.querySelector('[role=tabpanel]')!.getAttribute('aria-labelledby')).toBe(`tab-${WORKFLOWS[0].id}`);
  });

  it('keeps only the open tab in the Tab order', async () => {
    const element = await render();

    expect(tabs(element).map((tab) => tab.tabIndex)).toEqual(WORKFLOWS.map((_, index) => (index === 0 ? 0 : -1)));
  });

  it('opens a workflow on click and keeps it in the address', async () => {
    const element = await render();
    const router = TestBed.inject(Router);

    tabs(element)[2].click();
    await new Promise((resolve) => setTimeout(resolve));

    expect(selected(element).id).toBe(`tab-${WORKFLOWS[2].id}`);
    expect(element.querySelector('[role=tabpanel] h2')!.textContent).toContain('Triage a finding');
    expect(router.url).toContain(`flow=${WORKFLOWS[2].id}`);
  });

  it('moves between tabs with the arrow keys, Home and End', async () => {
    const element = await render();
    const list = element.querySelector('[role=tablist]')!;
    const press = async (key: string) => {
      list.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
      await new Promise((resolve) => setTimeout(resolve));
    };

    await press('ArrowRight');
    expect(selected(element).id).toBe(`tab-${WORKFLOWS[1].id}`);
    await press('End');
    expect(selected(element).id).toBe(`tab-${WORKFLOWS[WORKFLOWS.length - 1].id}`);
    await press('ArrowRight');
    expect(selected(element).id).toBe(`tab-${WORKFLOWS[0].id}`);
    await press('ArrowLeft');
    expect(selected(element).id).toBe(`tab-${WORKFLOWS[WORKFLOWS.length - 1].id}`);
    await press('Home');
    expect(selected(element).id).toBe(`tab-${WORKFLOWS[0].id}`);
  });

  it('opens the workflow named in the address', async () => {
    expect(selected(await render('keys')).id).toBe('tab-keys');
  });

  it('ignores an unknown workflow in the address', async () => {
    expect(selected(await render('<script>')).id).toBe(`tab-${WORKFLOWS[0].id}`);
  });

  it('draws one box per step and branch, numbered, with exactly one amber step', async () => {
    const element = await render();

    for (const [index, flow] of WORKFLOWS.entries()) {
      tabs(element)[index].click();
      await new Promise((resolve) => setTimeout(resolve));
      const panel = element.querySelector('[role=tabpanel]')!;
      const drawn = Array.from(panel.querySelectorAll('svg .label')).map((label) => label.textContent!.trim());
      const listed = Array.from(panel.querySelectorAll('ol.steps strong')).map((item) =>
        item.textContent!.trim().replace(/\.$/, ''),
      );

      expect(drawn).toHaveLength(flow.steps.length + flow.branches.length);
      expect(listed).toEqual(drawn.slice(0, flow.steps.length));
      expect(panel.querySelector('svg .step .eyebrow')!.textContent).toContain('01');
      expect(panel.querySelectorAll('svg .step--focal')).toHaveLength(1);
      expect(panel.querySelector('svg marker')!.id).toBe(`arrow-${flow.id}`);
    }
  });

  it('shows the workflows in French', async () => {
    TestBed.inject(I18n).lang.set('fr');
    const element = await render();

    expect(element.querySelector('h1')!.textContent).toContain('Fonctionnement');
    expect(element.textContent).toContain('Enquêter sur plusieurs fichiers');
  });
});
