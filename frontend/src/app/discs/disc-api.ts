import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';
import { tryOnceMore } from '../http/try-once-more';
import { DiscPage } from './disc';

export const PAGE_SIZE = 50;

@Injectable({ providedIn: 'root' })
export class DiscApi {
  private readonly http = inject(HttpClient);

  /** Tries once more by itself before failing. */
  page(page: number): Observable<DiscPage> {
    return this.http
      .get<DiscPage>('/api/discs', { params: { page, size: PAGE_SIZE } })
      .pipe(tryOnceMore());
  }
}
