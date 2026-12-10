package no.idporten.eudiw.rp.admin.web.controllers;

import lombok.RequiredArgsConstructor;
import no.idporten.eudiw.rp.admin.entitlements.Entitlements;
import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.web.controllers.AdministrationNavigation.Breadcrumb;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.admin.web.security.UserAuthorityService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

@Controller
@RequiredArgsConstructor
public class AdministrationOverviewController {

    private final RelyingPartiesService relyingPartiesService;
    private final UserAuthorityService userAuthorityService;

    @GetMapping("/relying-parties/{relyingPartyId}")
    public ModelAndView relyingParty(@PathVariable UUID relyingPartyId,
                                     @RequestParam(defaultValue = "/search") String returnUrl) {
        var relyingParty = AdministrationAccess.authorizedRelyingParty(
            relyingPartiesService, userAuthorityService, relyingPartyId);

        var services = relyingPartiesService.getServices(relyingPartyId);

        return baseView("party_overview_view", relyingParty, returnUrl)
            .addObject("services", services);
    }

    @GetMapping("/relying-parties/{relyingPartyId}/services/{serviceId}")
    public ModelAndView service(@PathVariable UUID relyingPartyId, @PathVariable UUID serviceId,
                                @RequestParam(defaultValue = "/search") String returnUrl) {
        var context = AdministrationAccess.authorizedServiceContext(
            relyingPartiesService, userAuthorityService, relyingPartyId, serviceId);
        var relyingParty = context.relyingParty();
        var service = context.service();

        var entitlements = service.entitlements();
        var displayNames = relyingPartiesService.getEntitlementDisplayNames();
        var issuerUrls = new HashMap<String, String>();
        relyingPartiesService.getServiceCredentialIssuerUrls(serviceId)
            .forEach(url -> issuerUrls.put(url.entitlement(), url.credentialIssuerUrl()));

        var roles = entitlements.stream()
            .map(entitlement -> new ServiceRole(displayNames.getOrDefault(entitlement, entitlement),
                issuerUrls.get(entitlement), Entitlements.isIssuerEntitlement(entitlement)
                    || issuerUrls.get(entitlement) != null))
            .toList();

        var instances = service.instanceIds().isEmpty()
            ? List.<V2RegisterClient.InstanceSummary>of()
            : relyingPartiesService.getInstances(serviceId);
        var purposes = relyingPartiesService.getIntendedUses(serviceId).stream()
            .sorted(Comparator.comparing(RelyingPartyResource.IntendedUseDetails::revoked))
            .toList();

        return baseView("service_overview_view", relyingParty, returnUrl,
            serviceBreadcrumb(relyingParty, service, returnUrl))
            .addObject("service", service)
            .addObject("instances", instances)
            .addObject("roles", roles)
            .addObject("hasIssuerEntitlements", entitlements.stream().anyMatch(Entitlements::isIssuerEntitlement))
            .addObject("purposes", purposes)
            .addObject("canRevokeIntendedUse", !relyingParty.revoked() && !service.revoked());
    }

    private Breadcrumb serviceBreadcrumb(V2RegisterClient.RelyingParty relyingParty,
                                         V2RegisterClient.ServiceSummary service, String returnUrl) {
        var label = service.serviceTradeName() == null ? service.id().toString() : service.serviceTradeName();

        return new Breadcrumb(label,
            AdministrationNavigation.serviceUrl(relyingParty.id(), service.id(), returnUrl));
    }

    private ModelAndView baseView(String view, V2RegisterClient.RelyingParty relyingParty, String returnUrl,
                                  Breadcrumb... levels) {
        var partyName = relyingParty.tradeName() == null ? relyingParty.orgno() : relyingParty.tradeName();

        return new ModelAndView(view)
            .addObject("relyingParty", relyingParty)
            .addObject("partyName", partyName)
            .addObject("relyingPartyId", relyingParty.id())
            .addObject("searchUrlAttr", DetailedViewController.validSearchUrl(returnUrl))
            .addObject("breadcrumbs", AdministrationNavigation.breadcrumbs(
                userAuthorityService.userHasAdminAuthority(), relyingParty, returnUrl, levels));
    }

    public record ServiceRole(String displayName, String issuerUrl, boolean showIssuerUrl) { }
}
