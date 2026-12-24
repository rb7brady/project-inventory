package discinventory.discoverview;

import jakarta.persistence.EntityManager;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Reads the disc list. */
@Component
public class DiscListReader {

  // Blank text sorts with missing text, last. The id settles ties, so pages never repeat or skip.
  private static final String ROWS =
      """
      select new discinventory.discoverview.DiscSummary(
        disc.id, mold.name, maker.name, disc.plastic, disc.weight, disc.discKey)
      from Disc disc
      left join disc.mold mold
      left join mold.manufacturer maker
      order by
        lower(nullif(trim(maker.name), '')) nulls last,
        lower(nullif(trim(mold.name), '')) nulls last,
        lower(nullif(trim(disc.discKey), '')) nulls last,
        disc.id
      """;

  private static final String TOTAL = "select count(*) from Disc";

  private final EntityManager entities;

  public DiscListReader(EntityManager entities) {
    this.entities = entities;
  }

  /** Both reads see the database as it was at one moment, so the total always fits the rows. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public DiscPage read(int page, int size) {
    // Ids are ordinary integers, so no disc can be past this many rows.
    int skipped = (int) Math.min((long) page * size, Integer.MAX_VALUE);
    List<DiscSummary> rows =
        entities
            .createQuery(ROWS, DiscSummary.class)
            .setFirstResult(skipped)
            .setMaxResults(size)
            .getResultList();
    long total = entities.createQuery(TOTAL, Long.class).getSingleResult();
    return new DiscPage(rows, page, size, total);
  }
}
