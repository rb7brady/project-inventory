import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { App } from './app';

describe('App', () => {
  it('starts with a way past the heading, then the one main heading', () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const page: HTMLElement = fixture.nativeElement;

    expect(page.firstElementChild?.getAttribute('href')).toBe('#content');
    expect(page.querySelector('#content app-disc-list')).not.toBeNull();
    expect([...page.querySelectorAll('h1')].map((heading) => heading.textContent)).toEqual([
      'Discs',
    ]);
  });
});
