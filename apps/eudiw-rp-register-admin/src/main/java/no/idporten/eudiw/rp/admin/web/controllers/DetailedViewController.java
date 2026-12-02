package no.idporten.eudiw.rp.admin.web.controllers;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.service.exception.NotFoundException;
import no.idporten.eudiw.rp.admin.web.controllers.AdministrationNavigation.Breadcrumb;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.admin.web.search.resultsview.RelyingPartyCertificateSummary;
import no.idporten.eudiw.rp.admin.web.search.resultsview.RelyingPartyCertificateSummaryBuilder;
import no.idporten.eudiw.rp.admin.web.security.UserAuthorityService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Controller
@RequiredArgsConstructor
public class DetailedViewController {

    public static final String DETAILED_VIEW_DATA_ATTR = SearchController.DETAILED_VIEW_DATA_ATTR;
    public static final String ACCESS_CERTIFICATE_SUMMARIES_ATTR = "accessCertificateSummariesAttr";
    public static final String ISSUER_CERTIFICATE_SUMMARIES_ATTR = "issuerCertificateSummariesAttr";

    private final RelyingPartiesService relyingPartiesService;
    private final UserAuthorityService userAuthorityService;
    private final RelyingPartyCertificateSummaryBuilder relyingPartyCertificateSummaryBuilder;

    @GetMapping("/details")
    public ModelAndView detailsWithoutIdRedirectToSearch() {
        return new ModelAndView("redirect:/search");
    }

    @GetMapping("/details/{id}")
    public ModelAndView detailsGet(@PathVariable("id") @Valid UUID id,
                                   @RequestParam(defaultValue = "/search") String returnUrl) {
        RelyingPartyResource relyingPartyResource = relyingPartiesService.get(id);
        userAuthorityService.assertUserHasAccessTo(relyingPartyResource.orgno());

        return detailsView(relyingPartyResource, returnUrl);
    }

    @GetMapping("/relying-parties/{relyingPartyId}/services/{serviceId}/instances/{id}")
    public ModelAndView instanceDetailsGet(@PathVariable UUID relyingPartyId, @PathVariable UUID serviceId,
                                           @PathVariable("id") @Valid UUID id,
                                           @RequestParam(defaultValue = "/search") String returnUrl) {
        var relyingPartyResource = relyingPartiesService.get(id);
        userAuthorityService.assertUserHasAccessTo(relyingPartyResource.orgno());
        if (!relyingPartyId.equals(relyingPartyResource.relyingPartyId())
            || !serviceId.equals(relyingPartyResource.relyingPartyServiceId())) {
            throw new NotFoundException("Instance not found for this service and relying party");
        }

        return detailsView(relyingPartyResource, returnUrl);
    }

    private ModelAndView detailsView(RelyingPartyResource relyingPartyResource, String returnUrl) {
        List<RelyingPartyCertificateSummary> accessCertificates =
            relyingPartyResource.accessCertificates()
                                .stream()
                                .map(relyingPartyCertificateSummaryBuilder::build)
                                .toList();

        List<RelyingPartyCertificateSummary> issuerCertificates =
            relyingPartyResource.issuerCertificates()
                                .stream()
                                .map(relyingPartyCertificateSummaryBuilder::build)
                                .toList();

        return new ModelAndView("details_view", Map.of(
            DETAILED_VIEW_DATA_ATTR, relyingPartyResource,
            ACCESS_CERTIFICATE_SUMMARIES_ATTR, accessCertificates,
            ISSUER_CERTIFICATE_SUMMARIES_ATTR, issuerCertificates,
            "searchUrlAttr", validSearchUrl(returnUrl),
            "breadcrumbs", breadcrumbs(relyingPartyResource, returnUrl))
        );
    }

    private List<Breadcrumb> breadcrumbs(RelyingPartyResource registration, String returnUrl) {
        return AdministrationNavigation.instanceBreadcrumbs(
            userAuthorityService.userHasAdminAuthority(), registration, returnUrl);
    }

    static String detailsUrl(UUID id, String returnUrl) {
        return UriComponentsBuilder.fromPath("/details/{id}")
            .queryParam("returnUrl", "{returnUrl}")
            .encode()
            .buildAndExpand(id, validSearchUrl(returnUrl))
            .toUriString();
    }

    static String validSearchUrl(String returnUrl) {
        return returnUrl != null && (returnUrl.equals("/search") || returnUrl.startsWith("/search?"))
            ? returnUrl
            : "/search";
    }
}
