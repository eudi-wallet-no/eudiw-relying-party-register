package no.idporten.eudiw.rp.admin.web.resource;

import no.idporten.eudiw.rp.admin.integrations.registerservice.ServiceStatus;

import java.util.List;
import java.util.UUID;

public record ServiceSearchResult(
    UUID partyId,
    UUID serviceId,
    String orgno,
    String orgName,
    String tradeName,
    List<String> roles,
    ServiceStatus status,
    boolean relyingPartyRevoked
) {

    public ServiceStatus effectiveStatus() {
        return ServiceStatus.resolveServiceStatus(status, true, relyingPartyRevoked);
    }
}
