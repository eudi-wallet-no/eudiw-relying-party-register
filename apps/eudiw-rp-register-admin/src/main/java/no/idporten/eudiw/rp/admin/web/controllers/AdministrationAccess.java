package no.idporten.eudiw.rp.admin.web.controllers;

import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.service.exception.NotFoundException;
import no.idporten.eudiw.rp.admin.web.security.UserAuthorityService;

import java.util.UUID;

final class AdministrationAccess {

    private AdministrationAccess() {
    }

    record AuthorizedServiceContext(
        V2RegisterClient.RelyingParty relyingParty,
        V2RegisterClient.ServiceSummary service
    ) {
    }

    static V2RegisterClient.RelyingParty authorizedRelyingParty(
        RelyingPartiesService relyingPartiesService,
        UserAuthorityService userAuthorityService,
        UUID relyingPartyId
    ) {
        var relyingParty = relyingPartiesService.getRelyingPartyInformation(relyingPartyId);

        if (relyingParty == null || !relyingPartyId.equals(relyingParty.id())) {
            throw new NotFoundException("Relying party not found");
        }

        userAuthorityService.assertUserHasAccessTo(relyingParty.orgno());

        return relyingParty;
    }

    static AuthorizedServiceContext authorizedServiceContext(
        RelyingPartiesService relyingPartiesService,
        UserAuthorityService userAuthorityService,
        UUID relyingPartyId,
        UUID serviceId
    ) {
        var relyingParty = authorizedRelyingParty(
            relyingPartiesService, userAuthorityService, relyingPartyId);
        var service = serviceForRelyingParty(relyingPartiesService, relyingPartyId, serviceId);

        return new AuthorizedServiceContext(relyingParty, service);
    }

    private static V2RegisterClient.ServiceSummary serviceForRelyingParty(
        RelyingPartiesService relyingPartiesService,
        UUID relyingPartyId,
        UUID serviceId
    ) {
        var service = relyingPartiesService.getService(serviceId);

        if (!relyingPartyId.equals(service.partyId())) {
            throw new NotFoundException("Service not found for this relying party");
        }

        return service;
    }
}
