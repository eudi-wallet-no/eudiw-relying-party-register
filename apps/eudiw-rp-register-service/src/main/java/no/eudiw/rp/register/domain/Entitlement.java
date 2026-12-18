package no.eudiw.rp.register.domain;


import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "entitlement")
public class Entitlement extends BaseEntity {

    @Column(name = "entitlement", nullable = false)
    private String entitlement;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    public Entitlement(
            String entitlement,
            boolean active,
            String displayName
    ) {
        this.id = null;
        this.entitlement = entitlement;
        this.active = active;
        this.displayName = displayName;
    }

    // for JPA instantiation.
    protected Entitlement() {
    }
}
