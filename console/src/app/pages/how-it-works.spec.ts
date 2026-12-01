import { TestBed } from '@angular/core/testing';

import { HowItWorksPage } from './how-it-works';

describe('HowItWorksPage', () => {
  it('draws one box per step and lists the same steps as text', async () => {
    const fixture = TestBed.createComponent(HowItWorksPage);
    await fixture.whenStable();
    const element = fixture.nativeElement as HTMLElement;

    const drawn = Array.from(element.querySelectorAll('svg .label')).map((t) => t.textContent);
    const listed = Array.from(element.querySelectorAll('ol strong')).map((s) => s.textContent);

    // Six steps, plus the "If not allowed" branch in the drawing.
    expect(drawn).toHaveLength(7);
    expect(listed).toHaveLength(6);
    listed.forEach((title, i) => expect(drawn[i]).toContain(title!.replace(/\.$/, '')));
  });
});
