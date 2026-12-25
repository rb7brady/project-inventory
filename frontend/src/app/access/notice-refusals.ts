import { HttpInterceptorFn } from '@angular/common/http';
import { inject, Injector } from '@angular/core';
import { tap } from 'rxjs';
import { Session } from './session';

/** Shows the sign-in page as soon as any request finds that the sign-in has ended. */
export const noticeRefusals: HttpInterceptorFn = (request, next) => {
  // Session itself sends requests, so it is looked up only when it is needed.
  const injector = inject(Injector);
  return next(request).pipe(
    tap({ error: (error: unknown) => injector.get(Session).noticeRefusal(error) }),
  );
};
