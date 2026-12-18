package no.eudiw.rp.register.api.v2.endpoints.entities;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import no.eudiw.rp.register.api.v2.resource.RelyingPartyEntitlementResource;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;

import java.util.List;

public record RelyingPartyInstanceRequest(
    @JsonProperty(required = true) @NotNull List<@NotNull @Valid RelyingPartyEntitlementResource> relyingPartyEntitlements
) {
    public List<RelyingPartyEntitlement> toDomainRelyingPartyEntitlements() {
        return new RelyingPartyEntitlementsRequest(relyingPartyEntitlements).toDomain();
    }

    public void update(
        RelyingPartyInstance relyingPartyInstance,
        List<RelyingPartyEntitlement> relyingPartyEntitlements
    ) {
        relyingPartyInstance.setRelyingPartyEntitlements(relyingPartyEntitlements);
        relyingPartyInstance.setUpdated();
    }
}
