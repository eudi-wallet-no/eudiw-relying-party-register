package no.idporten.eudiw.rp.admin.web.resource;

import java.util.List;
import java.util.UUID;

public record RegistrationSearchResult(
    UUID partyId,
    UUID serviceId,
    String orgno,
    String orgName,
    String tradeName,
    List<RelyingPartyEntitlementResource> roles,
    String status,
    boolean partyRevoked
) {

    public boolean revoked() {
        return "revoked".equals(status) || partyRevoked;
    }

    public boolean suspended() {
        return "suspended".equals(status);
    }
}
