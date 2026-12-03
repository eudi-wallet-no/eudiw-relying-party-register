package no.idporten.eudiw.rp.admin.web.controllers;

import lombok.RequiredArgsConstructor;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.web.security.UserAuthorityService;
import no.idporten.logging.audit.Audit;
import no.idporten.logging.audit.AuditIgnore;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

@Controller
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class RegistrationStatusController {

    private final RelyingPartiesService relyingPartiesService;
    private final UserAuthorityService userAuthorityService;

    @Audit(auditId = "REGISTRATION-REVOKED", includeResult = false, includeParameters = false)
    @PostMapping("/admin/status/{id}/revoke")
    public ModelAndView revoke(
        @PathVariable UUID id,
        @RequestParam(defaultValue = "/search") String returnUrl,
        @AuditIgnore RedirectAttributes redirectAttributes
    ) {
        userAuthorityService.assertUserHasAdminAuthority();
        var registration = relyingPartiesService.get(id);
        userAuthorityService.assertUserHasAccessTo(registration.orgno());

        relyingPartiesService.revokeInstance(registration.id());
        redirectAttributes.addFlashAttribute("revocationSuccess", "Instansen er revokert.");
        String detailsUrl = UriComponentsBuilder.fromPath("/details/{id}")
            .queryParam("returnUrl", "{returnUrl}")
            .encode()
            .buildAndExpand(registration.id(), DetailedViewController.validSearchUrl(returnUrl))
            .toUriString();
        return new ModelAndView("redirect:" + detailsUrl);
    }
}
