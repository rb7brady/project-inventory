package discinventory.discoverview;

import java.util.List;

/** One page of the disc list, and how many discs there are in all. */
public record DiscPage(List<DiscSummary> items, int page, int size, long total) {}
