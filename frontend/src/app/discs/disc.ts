/** One row of the disc list. A missing value is left out. */
export interface DiscSummary {
  id: number;
  mold?: string;
  manufacturer?: string;
  plastic?: string;
  /** In grams. */
  weight?: number;
  discKey?: string;
}

export interface DiscPage {
  items: DiscSummary[];
  page: number;
  size: number;
  /** How many discs there are in all, not only on this page. */
  total: number;
}
