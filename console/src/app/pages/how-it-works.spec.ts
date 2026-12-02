import { TestBed } from '@angular/core/testing';

import { I18n } from '../i18n/i18n';
import { HowItWorksPage } from './how-it-works';
import { WORKFLOWS } from './workflows';

describe('HowItWorksPage', () => {
  beforeEach(() => localStorage.clear());

  async function render(): Promise<HTMLElement> {
    const fixture = TestBed.createComponent(HowItWorksPage);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows every workflow, with a link to it and its status', async () => {
    const element = await render();

    const cards = element.querySelectorAll('section.workflow');
    expect(cards).toHaveLength(WORKFLOWS.length);
    expect(element.querySelectorAll('nav button.jump')).toHaveLength(WORKFLOWS.length);
    const statuses = Array.from(cards).map((card) => card.querySelector('.tw-badge')!.textContent!.trim());
    expect(statuses).toEqual(WORKFLOWS.map((flow) => (flow.status === 'available' ? 'Available' : 'Planned')));
  });

  it('draws one box per step and branch, and lists the same steps as text', async () => {
    const element = await render();

    WORKFLOWS.forEach((flow, index) => {
      const card = element.querySelectorAll('section.workflow')[index];
      const drawn = Array.from(card.querySelectorAll('svg .label')).map((label) => label.textContent!.trim());
      const listed = Array.from(card.querySelectorAll('ol.steps strong')).map((item) =>
        item.textContent!.trim().replace(/\.$/, ''),
      );

      expect(drawn).toHaveLength(flow.steps.length + flow.branches.length);
      expect(listed).toHaveLength(flow.steps.length);
      listed.forEach((title, step) => expect(drawn[step]).toBe(`${step + 1}. ${title}`));
    });
  });

  it('gives each diagram its own arrow marker', async () => {
    const element = await render();

    const ids = Array.from(element.querySelectorAll('marker')).map((marker) => marker.id);
    expect(new Set(ids).size).toBe(WORKFLOWS.length);
  });

  it('shows the workflows in French', async () => {
    TestBed.inject(I18n).lang.set('fr');
    const element = await render();

    expect(element.querySelector('h1')!.textContent).toContain('Fonctionnement');
    expect(element.textContent).toContain('Enquêter sur plusieurs fichiers');
  });
});
