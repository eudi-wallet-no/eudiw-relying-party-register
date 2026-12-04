package no.idporten.eudiw.rp.admin.web.controllers;

import lombok.RequiredArgsConstructor;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.web.security.UserAuthorityService;
import no.idporten.logging.audit.Audit;
import no.idporten.logging.audit.AuditIgnore;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.UUID;

@Controller
@RequiredArgsConstructor
public class RelyingPartyRevocationController {

    private final RelyingPartiesService relyingPartiesService;
    private final UserAuthorityService userAuthorityService;

    @Audit(auditId = "PARTY-REVOKED", includeResult = false, includeParameters = false)
    @PostMapping("/relying-party/revoke/{id}")
    public ModelAndView revoke(
        @PathVariable UUID id,
        @RequestParam(defaultValue = "/search") String returnUrl,
        @AuditIgnore RedirectAttributes redirectAttributes
    ) {
        var relyingParty = AdministrationAccess.authorizedRelyingParty(
            relyingPartiesService, userAuthorityService, id);

        relyingPartiesService.revokeRelyingParty(relyingParty.id());
        redirectAttributes.addFlashAttribute("revocationSuccess",
            "Brukarstaden er revokert saman med alle tilhøyrande tenester og instansar.");

        return new ModelAndView("redirect:" + AdministrationNavigation.partyUrl(relyingParty.id(), returnUrl));
    }

    @Audit(auditId = "SERVICE-REVOKED", includeResult = false, includeParameters = false)
    @PostMapping("/relying-parties/{relyingPartyId}/services/{serviceId}/revoke")
    public ModelAndView revokeService(
        @PathVariable UUID relyingPartyId,
        @PathVariable UUID serviceId,
        @RequestParam(defaultValue = "/search") String returnUrl,
        @AuditIgnore RedirectAttributes redirectAttributes
    ) {
        var context = AdministrationAccess.authorizedServiceContext(
            relyingPartiesService, userAuthorityService, relyingPartyId, serviceId);

        relyingPartiesService.revokeService(context.service().id());
        redirectAttributes.addFlashAttribute("revocationSuccess",
            "Tenesta er revokert saman med alle tilhøyrande instansar.");

        return new ModelAndView("redirect:" + AdministrationNavigation.serviceUrl(relyingPartyId, serviceId, returnUrl));
    }
}
