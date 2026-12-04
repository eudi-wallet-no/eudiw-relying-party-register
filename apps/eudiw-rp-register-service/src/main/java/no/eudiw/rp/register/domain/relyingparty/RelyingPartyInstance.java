package no.eudiw.rp.register.domain.relyingparty;

import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Predicate;

import lombok.Getter;
import lombok.Setter;
import lombok.AccessLevel;
import no.eudiw.rp.register.domain.BaseEntity;
import no.eudiw.rp.register.domain.ServiceEntitlement;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.certificates.AccessCertificate;
import no.eudiw.rp.register.domain.certificates.IssuerCertificate;
import no.eudiw.rp.register.exception.BadRequestException;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Getter
@Setter
@Entity
@Table(name = "relying_party_instance")
public class RelyingPartyInstance extends BaseEntity {

    @Setter(AccessLevel.NONE)
    @OneToMany(
            mappedBy = "relyingPartyInstance",
            fetch = FetchType.EAGER,
            cascade = CascadeType.ALL,
            orphanRemoval = true)
    private List<RelyingPartyEntitlement> relyingPartyEntitlements = new ArrayList<>();

    @Setter(AccessLevel.NONE)
    @OneToMany(
            mappedBy = "relyingPartyInstance",
            fetch = FetchType.EAGER,
            cascade = CascadeType.ALL,
            orphanRemoval = true)
    private List<RelyingPartyEaa> relyingPartyEaas = new ArrayList<>();

    @Setter(AccessLevel.NONE)
    @OneToMany(
        mappedBy = "relyingPartyInstance",
        fetch = FetchType.EAGER,
        cascade = CascadeType.ALL,
        orphanRemoval = true)
    private List<AccessCertificate> accessCertificates = new ArrayList<>();

    @ManyToOne(cascade = CascadeType.PERSIST)
    @JoinColumn(name = "wallet_relying_party_service_id",
        columnDefinition = "UUID",
        nullable = false)
    @JdbcTypeCode(SqlTypes.UUID)
    private WalletRelyingPartyService walletRelyingPartyService;

    @Column(name = "created_ms", nullable = false)
    @Setter(AccessLevel.NONE)
    private long createdMs;

    @Column(name = "last_updated_ms", nullable = false)
    @Setter(AccessLevel.NONE)
    private long lastUpdatedMs;

    @Setter(AccessLevel.NONE)
    @Column(name = "revoked_at")
    private LocalDate revokedAt;

    @Setter(AccessLevel.NONE)
    @OneToMany(mappedBy = "relyingPartyInstance", fetch = FetchType.EAGER, cascade = CascadeType.REMOVE)
    private List<IssuerCertificate> issuerCertificates = new ArrayList<>();

    public Optional<RelyingPartyEntitlement> getRelyingPartyEntitlement(String entitlementType) {
        return relyingPartyEntitlements.stream()
                .filter(entitlement -> entitlementType.equals(entitlement.getEntitlement()))
                .findFirst();
    }

    public boolean hasActiveRelyingPartyAndService() {
        if (walletRelyingPartyService == null || walletRelyingPartyService.getWalletRelyingParty() == null) {
            return false;
        }

        return walletRelyingPartyService.isActive()
            && walletRelyingPartyService.getWalletRelyingParty().isUsable();
    }

    public boolean isActive() {
        return revokedAt == null;
    }

    public void revoke() {
        if (revokedAt == null) {
            revokedAt = LocalDate.now(ZoneOffset.UTC);
        }
    }

    private void addOrUpdateRelyingPartyEntitlement(RelyingPartyEntitlement newEntitlement) {
        Optional<RelyingPartyEntitlement> existingEntitlement =
            this.getRelyingPartyEntitlement(newEntitlement.getEntitlement());
        if (existingEntitlement.isEmpty()) {
            this.relyingPartyEntitlements.add(newEntitlement);
            newEntitlement.setRelyingPartyInstance(this);
        }
    }

    public void setWalletRelyingPartyService(WalletRelyingPartyService service) {
        List<ServiceEntitlement> serviceEntitlements = relyingPartyEntitlements.stream()
            .map(selection -> service.requireServiceEntitlement(selection.getEntitlement()))
            .toList();

        for (int index = 0; index < relyingPartyEntitlements.size(); index++) {
            relyingPartyEntitlements.get(index).setServiceEntitlement(serviceEntitlements.get(index));
        }
        this.walletRelyingPartyService = service;
    }

    public void setRelyingPartyEntitlements(List<RelyingPartyEntitlement> relyingPartyEntitlements) {
        if (!keepsEntitlementsWithIssuerCertificates(relyingPartyEntitlements)) {
            throw new BadRequestException("An instance role with issuer certificates cannot be removed");
        }

        if (walletRelyingPartyService != null) {
            List<ServiceEntitlement> serviceEntitlements = relyingPartyEntitlements.stream()
                .map(selection -> walletRelyingPartyService.requireServiceEntitlement(selection.getEntitlement()))
                .toList();

            for (int index = 0; index < relyingPartyEntitlements.size(); index++) {
                relyingPartyEntitlements.get(index).setServiceEntitlement(serviceEntitlements.get(index));
            }
        }

        List<String> incomingEntitlementValues =
            relyingPartyEntitlements.stream()
                                    .map(RelyingPartyEntitlement::getEntitlement)
                                    .toList();

        Predicate<RelyingPartyEntitlement> doRemoveEntitlement =
            entitlement -> entitlement.getIssuerCertificates().isEmpty()
                               && !incomingEntitlementValues.contains(entitlement.getEntitlement());
        this.relyingPartyEntitlements.removeIf(doRemoveEntitlement);

        relyingPartyEntitlements.forEach(this::addOrUpdateRelyingPartyEntitlement);
    }

    public boolean keepsEntitlementsWithIssuerCertificates(List<RelyingPartyEntitlement> requestedEntitlements) {
        return relyingPartyEntitlements.stream()
            .filter(existing -> !existing.getIssuerCertificates().isEmpty())
            .allMatch(existing -> requestedEntitlements.stream().anyMatch(requested ->
                Objects.equals(requested.getEntitlement(), existing.getEntitlement())));
    }

    public void setRelyingPartyEaas(List<RelyingPartyEaa> relyingPartyEaas) {
        this.relyingPartyEaas.clear();
        if (relyingPartyEaas != null) {
            relyingPartyEaas.forEach(eaa -> eaa.setRelyingPartyInstance(this));
            this.relyingPartyEaas.addAll(relyingPartyEaas);
        }
    }

    public void setAccessCertificates(List<AccessCertificate> accessCertificates) {
        this.accessCertificates.clear();
        if (accessCertificates != null) {
            accessCertificates.forEach(certificate -> certificate.setRelyingPartyInstance(this));
            this.accessCertificates.addAll(accessCertificates);
        }
    }

    public RelyingPartyInstance(
        List<RelyingPartyEntitlement> relyingPartyEntitlements,
        List<RelyingPartyEaa> relyingPartyEaas,
        List<AccessCertificate> accessCertificates) {
        this.setRelyingPartyEntitlements(relyingPartyEntitlements);
        this.setRelyingPartyEaas(relyingPartyEaas);
        this.setAccessCertificates(accessCertificates);
    }

    // for JPA instantiation.
    protected RelyingPartyInstance() { }

    public void setUpdated() {
        this.lastUpdatedMs = Instant.now().toEpochMilli();
    }

    @PrePersist
    protected void onPrePersist() {
        this.lastUpdatedMs = this.createdMs = Instant.now().toEpochMilli();
    }

    @PreUpdate
    protected void onPreUpdate() {
        setUpdated();
    }
}
