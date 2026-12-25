import { DOCUMENT } from '@angular/common';
import {
  afterRenderEffect,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { Title } from '@angular/platform-browser';
import { NoAccessPage } from './access/no-access-page';
import { Access, Session } from './access/session';
import { SignInPage } from './access/sign-in-page';
import { SignOutButton } from './access/sign-out-button';
import { DiscList } from './discs/disc-list';
import { FailedView } from './discs/failed-view';
import { LoadingView } from './discs/loading-view';

const SLOW_AFTER_MS = 3_000;
const SIGN_IN = '/sign-in';
/** Addresses that only show how signing in went, so nobody wants to come back to them. */
const ABOUT_SIGNING_IN = [SIGN_IN, '/no-access'];

const APP_NAME = 'Disc Inventory';
const HEADINGS: Record<Access['state'], string> = {
  checking: APP_NAME,
  failed: APP_NAME,
  'signed-out': APP_NAME,
  'no-access': APP_NAME,
  'signed-in': 'Discs',
};
const TITLES: Record<Access['state'], string> = {
  checking: APP_NAME,
  failed: APP_NAME,
  'signed-out': `Sign in - ${APP_NAME}`,
  'no-access': `No access - ${APP_NAME}`,
  'signed-in': 'Discs',
};

/** Finds out who is signed in, and shows what they may see. */
@Component({
  selector: 'app-root',
  imports: [DiscList, FailedView, LoadingView, NoAccessPage, SignInPage, SignOutButton],
  templateUrl: './app.html',
  styleUrl: './app.css',
  host: { '(window:pageshow)': 'pageShown($event)' },
})
export class App {
  private readonly session = inject(Session);
  private readonly document = inject(DOCUMENT);
  private readonly location = this.document.defaultView?.location;

  private readonly mainHeading = viewChild.required<ElementRef<HTMLElement>>('mainHeading');
  private shownBefore?: Access['state'];

  protected readonly access = this.session.access;
  protected readonly slow = signal(false);
  protected readonly heading = computed(() => HEADINGS[this.access().state]);
  /** Tells how the last try at Google went. It counts only until something else happens. */
  protected readonly lastTryFailed = signal(
    this.location?.pathname === SIGN_IN &&
      new URLSearchParams(this.location.search).get('problem') === 'failed',
  );

  constructor() {
    const title = inject(Title);
    effect(() => title.setTitle(TITLES[this.access().state]));
    effect((onCleanup) => {
      this.slow.set(false);
      if (this.access().state === 'checking') {
        const timer = setTimeout(() => this.slow.set(true), SLOW_AFTER_MS);
        onCleanup(() => clearTimeout(timer));
      }
    });
    effect(() => {
      if (this.access().state === 'signed-in') {
        this.lastTryFailed.set(false);
        this.leaveSignInAddress();
      }
    });
    afterRenderEffect(() => this.focusHeadingOnChange(this.access().state));
    this.session.check();
  }

  protected checkAgain(): void {
    this.session.check();
    // The button that was pressed is about to disappear, and would take the focus with it.
    this.mainHeading().nativeElement.focus();
  }

  protected returnTo(): string {
    const { pathname = '/', search = '' } = this.location ?? {};
    return ABOUT_SIGNING_IN.includes(pathname) ? '/' : pathname + search;
  }

  /** Browsers may show a page again exactly as it was left, even after signing out elsewhere. */
  protected pageShown(event: PageTransitionEvent): void {
    if (event.persisted) {
      this.session.check();
    }
  }

  private leaveSignInAddress(): void {
    if (this.location && ABOUT_SIGNING_IN.includes(this.location.pathname)) {
      this.document.defaultView?.history.replaceState(null, '', '/');
    }
  }

  /** Not when the app opens, so that the keyboard starts at the top of the page as usual. */
  private focusHeadingOnChange(state: Access['state']): void {
    if (state === 'checking') {
      return;
    }
    if (this.shownBefore !== undefined && this.shownBefore !== state) {
      this.mainHeading().nativeElement.focus();
    }
    this.shownBefore = state;
  }
}
