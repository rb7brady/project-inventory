package discinventory.catalog;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import org.hibernate.annotations.Immutable;

/** A disc maker. */
@Entity
@Immutable
public class Manufacturer {

  @Id private Integer id;
  private String name;

  protected Manufacturer() {}

  public Integer getId() {
    return id;
  }

  public String getName() {
    return name;
  }
}
