package no.idporten.eudiw.rp.register.lookup.web.resource;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.With;
import no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse.IntendedUseResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse.MultiLangStringResource;

import java.util.List;
import java.util.UUID;

@With
@JsonIgnoreProperties(ignoreUnknown = true)
public record RelyingPartyResource(

    @JsonProperty(value = "id", required = true)
    UUID id,

    @JsonProperty(value = "orgno", required = true)
    String orgno,

    @JsonProperty(value = "organizationName", required = true)
    String orgName,

    @JsonProperty(value = "serviceTradeName", required = true)
    String tradeName,

    UUID partyId,
    boolean partyRevoked,
    ServiceStatus status,
    List<String> entitlements,

    @JsonIgnore
    List<RelyingPartyEntitlementResource> relyingPartyEntitlements,

    @JsonProperty(value = "createdMs", required = true)
    long createdMs,

    @JsonProperty(value = "lastUpdatedMs", required = true)
    long lastUpdatedMs,

    String serviceIdentifier,
    List<MultiLangStringResource> srvDescription,

    /**
     * An empty list means that the service has no intended uses. The value is {@code null} if
     * the intended uses could not be read from the register.
     */
    @JsonProperty("intendedUses")
    List<IntendedUseResource> intendedUses
) {
    public List<RelyingPartyEntitlementResource> relyingPartyEntitlements() {
        if (relyingPartyEntitlements != null) {
            return relyingPartyEntitlements;
        }

        return entitlements == null ? List.of() : entitlements.stream()
            .map(RelyingPartyEntitlementResource::new)
            .toList();
    }

    public ServiceStatus effectiveStatus() {
        if (partyRevoked) {
            return ServiceStatus.REVOKED;
        }

        return status == null ? ServiceStatus.UNKNOWN : status;
    }

    public List<IntendedUseResource> activeIntendedUses() {
        return intendedUses == null ? List.of() : intendedUses.stream()
            .filter(IntendedUseResource::active)
            .toList();
    }

    public List<IntendedUseResource> previousIntendedUses() {
        return intendedUses == null ? List.of() : intendedUses.stream()
            .filter(intendedUse -> !intendedUse.active())
            .toList();
    }
}
