import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { FileDrop } from './file-drop';

@Component({
  imports: [FileDrop],
  template: `<app-file-drop inputId="report" accept=".sarif,.json" label="Report" help="A SARIF file" [(file)]="file" />`,
})
class Host {
  readonly file = signal<File | null>(null);
}

describe('FileDrop', () => {
  let fixture: ComponentFixture<Host>;
  let element: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    fixture = TestBed.createComponent(Host);
    element = fixture.nativeElement as HTMLElement;
    await fixture.whenStable();
  });

  function drop(file: File): void {
    const event = new Event('drop', { bubbles: true, cancelable: true }) as DragEvent;
    Object.defineProperty(event, 'dataTransfer', {
      value: { files: { item: (index: number) => (index === 0 ? file : null) } },
    });
    element.querySelector('.zone')!.dispatchEvent(event);
  }

  it('is a labelled file field that the keyboard can reach', () => {
    const input = element.querySelector<HTMLInputElement>('input#report')!;

    expect(input.type).toBe('file');
    expect(input.accept).toBe('.sarif,.json');
    expect(element.querySelector('label.zone')!.getAttribute('for')).toBe('report');
    expect(element.textContent).toContain('Drop a file here, or');
  });

  it('takes a dropped file and shows its name and size', async () => {
    drop(new File(['x'.repeat(2048)], 'semgrep.sarif'));
    await fixture.whenStable();

    expect(fixture.componentInstance.file()?.name).toBe('semgrep.sarif');
    expect(element.querySelector('.chosen')!.textContent).toContain('semgrep.sarif');
    expect(element.querySelector('.chosen')!.textContent).toContain('2.0 KB');
  });

  it('refuses a dropped file of another type', async () => {
    drop(new File(['x'], 'notes.txt'));
    await fixture.whenStable();

    expect(fixture.componentInstance.file()).toBeNull();
    expect(element.querySelector('[role=alert]')!.textContent).toContain('not accepted');
  });

  it('lets the user remove the chosen file', async () => {
    drop(new File(['{}'], 'report.json'));
    await fixture.whenStable();

    element.querySelector<HTMLButtonElement>('.chosen button')!.click();
    await fixture.whenStable();

    expect(fixture.componentInstance.file()).toBeNull();
    expect(element.querySelector('.chosen')).toBeNull();
  });

  it('empties the real input when the parent clears the file', async () => {
    fixture.componentInstance.file.set(new File(['{}'], 'report.json'));
    await fixture.whenStable();

    fixture.componentInstance.file.set(null);
    await fixture.whenStable();

    expect(element.querySelector<HTMLInputElement>('input#report')!.value).toBe('');
  });
});
