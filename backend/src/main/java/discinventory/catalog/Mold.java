package discinventory.catalog;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import org.hibernate.annotations.Immutable;

/** A disc model. Its manufacturer may be missing. */
@Entity
@Immutable
public class Mold {

  @Id private Integer id;
  private String name;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "manufacturer_id")
  private Manufacturer manufacturer;

  protected Mold() {}

  public Integer getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public Manufacturer getManufacturer() {
    return manufacturer;
  }
}
