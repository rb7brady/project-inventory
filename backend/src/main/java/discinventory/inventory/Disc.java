package discinventory.inventory;

import discinventory.catalog.Mold;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import org.hibernate.annotations.Immutable;

/** One disc the owner has. Everything but its id may be missing. */
@Entity
@Immutable
public class Disc {

  @Id private Integer id;
  private String discKey;
  private String plastic;

  /** In grams. */
  private Integer weight;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "mold_id")
  private Mold mold;

  protected Disc() {}

  public Integer getId() {
    return id;
  }

  public String getDiscKey() {
    return discKey;
  }

  public String getPlastic() {
    return plastic;
  }

  public Integer getWeight() {
    return weight;
  }

  public Mold getMold() {
    return mold;
  }
}
