import { provideHttpClient, withInterceptors, withNoXsrfProtection } from '@angular/common/http';
import { ApplicationConfig, provideBrowserGlobalErrorListeners } from '@angular/core';
import { noticeRefusals } from './access/notice-refusals';
import { protectChanges } from './http/protect-changes';

/** How every request is sent. Tests use exactly the same. */
export function provideRequests() {
  return provideHttpClient(
    withInterceptors([noticeRefusals, protectChanges]),
    // protectChanges adds the page token instead, together with what AWS needs.
    withNoXsrfProtection(),
  );
}

export const appConfig: ApplicationConfig = {
  providers: [provideBrowserGlobalErrorListeners(), provideRequests()],
};
