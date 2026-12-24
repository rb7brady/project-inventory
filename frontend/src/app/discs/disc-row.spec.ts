import { TestBed } from '@angular/core/testing';
import { DiscSummary } from './disc';
import { DiscRow } from './disc-row';

describe('DiscRow', () => {
  function lines(disc: DiscSummary): (string | undefined)[] {
    const fixture = TestBed.createComponent(DiscRow);
    fixture.componentRef.setInput('disc', disc);
    fixture.detectChanges();
    const row: HTMLElement = fixture.nativeElement;
    return ['mold', 'manufacturer', 'details', 'key'].map((part) =>
      row.querySelector(`[data-testid="disc-row-${part}"]`)?.textContent?.trim(),
    );
  }

  it('shows every detail', () => {
    expect(
      lines({
        id: 1,
        mold: 'Trail',
        manufacturer: 'Example Discs',
        plastic: 'Fission',
        weight: 175,
        discKey: 'F-175-Bu',
      }),
    ).toEqual(['Trail', 'Example Discs', 'Fission, 175 g', 'F-175-Bu']);
  });

  it('says which details are missing, and leaves out a missing manufacturer', () => {
    expect(lines({ id: 1 })).toEqual(['No mold', undefined, 'No plastic, No weight', 'No key']);
  });

  it('treats blank text as missing', () => {
    expect(lines({ id: 1, mold: '', manufacturer: ' ', plastic: ' ', discKey: '  ' })).toEqual([
      'No mold',
      undefined,
      'No plastic, No weight',
      'No key',
    ]);
  });
});
