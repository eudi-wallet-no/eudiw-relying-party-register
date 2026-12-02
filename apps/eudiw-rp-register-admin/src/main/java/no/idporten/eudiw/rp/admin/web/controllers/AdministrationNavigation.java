package no.idporten.eudiw.rp.admin.web.controllers;

import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class AdministrationNavigation {

    private AdministrationNavigation() {
    }

    public record Breadcrumb(String label, String url) {
    }

    static String partyUrl(UUID relyingPartyId, String returnUrl) {
        return url("/relying-parties/{relyingPartyId}", returnUrl, relyingPartyId);
    }

    static String serviceUrl(UUID relyingPartyId, UUID serviceId, String returnUrl) {
        return url(
            "/relying-parties/{relyingPartyId}/services/{serviceId}", returnUrl, relyingPartyId, serviceId);
    }

    static String instanceUrl(UUID relyingPartyId, UUID serviceId, UUID instanceId, String returnUrl) {
        return url("/relying-parties/{relyingPartyId}/services/{serviceId}/instances/{instanceId}",
            returnUrl, relyingPartyId, serviceId, instanceId);
    }

    static String intendedUseUrl(UUID relyingPartyId, UUID serviceId, UUID intendedUseId, String returnUrl) {
        return url("/relying-parties/{relyingPartyId}/services/{serviceId}/purposes/{intendedUseId}",
            returnUrl, relyingPartyId, serviceId, intendedUseId);
    }

    static List<Breadcrumb> breadcrumbs(
        boolean administrator,
        String returnUrl,
        Breadcrumb... levels
    ) {
        var breadcrumbs = new ArrayList<Breadcrumb>();
        breadcrumbs.add(rootBreadcrumb(administrator, returnUrl));
        breadcrumbs.addAll(List.of(levels));

        return breadcrumbs;
    }

    static List<Breadcrumb> breadcrumbs(
        boolean administrator,
        RelyingPartyResource registration,
        String returnUrl,
        Breadcrumb... levels
    ) {
        var breadcrumbs = breadcrumbs(administrator, returnUrl);
        breadcrumbs.add(new Breadcrumb(registration.orgName(), partyUrl(registration.relyingPartyId(), returnUrl)));
        breadcrumbs.addAll(List.of(levels));

        return breadcrumbs;
    }

    static List<Breadcrumb> breadcrumbs(
        boolean administrator,
        V2RegisterClient.RelyingParty relyingParty,
        String returnUrl,
        Breadcrumb... levels
    ) {
        var breadcrumbs = breadcrumbs(administrator, returnUrl);

        var label = relyingParty.tradeName() == null ? relyingParty.orgno() : relyingParty.tradeName();
        breadcrumbs.add(new Breadcrumb(label, partyUrl(relyingParty.id(), returnUrl)));
        breadcrumbs.addAll(List.of(levels));

        return breadcrumbs;
    }

    static List<Breadcrumb> serviceBreadcrumbs(
        boolean administrator,
        V2RegisterClient.RelyingParty relyingParty,
        V2RegisterClient.ServiceSummary service,
        String returnUrl,
        Breadcrumb... levels
    ) {
        var serviceName = service.serviceTradeName() == null
            ? service.id().toString()
            : service.serviceTradeName();
        var serviceBreadcrumb = new Breadcrumb(
            serviceName, serviceUrl(relyingParty.id(), service.id(), returnUrl));
        var breadcrumbs = breadcrumbs(administrator, relyingParty, returnUrl, serviceBreadcrumb);
        breadcrumbs.addAll(List.of(levels));

        return breadcrumbs;
    }

    static List<Breadcrumb> instanceBreadcrumbs(
        boolean administrator,
        RelyingPartyResource registration,
        String returnUrl,
        Breadcrumb... levels
    ) {
        boolean hasHierarchy = registration.relyingPartyId() != null
            && registration.relyingPartyServiceId() != null;
        var instanceUrl = hasHierarchy
            ? instanceUrl(registration.relyingPartyId(), registration.relyingPartyServiceId(),
                registration.id(), returnUrl)
            : DetailedViewController.detailsUrl(registration.id(), returnUrl);
        var instanceBreadcrumb = new Breadcrumb("Instans", instanceUrl);

        if (!hasHierarchy) {
            var breadcrumbs = breadcrumbs(administrator, returnUrl, instanceBreadcrumb);
            breadcrumbs.addAll(List.of(levels));
            return breadcrumbs;
        }

        var serviceName = registration.tradeName() == null
            ? registration.relyingPartyServiceId().toString()
            : registration.tradeName();
        var serviceBreadcrumb = new Breadcrumb(serviceName,
            serviceUrl(registration.relyingPartyId(), registration.relyingPartyServiceId(), returnUrl));
        var breadcrumbs = breadcrumbs(administrator, registration, returnUrl,
            serviceBreadcrumb, instanceBreadcrumb);
        breadcrumbs.addAll(List.of(levels));

        return breadcrumbs;
    }

    static Breadcrumb rootBreadcrumb(boolean administrator, String returnUrl) {
        return administrator
            ? new Breadcrumb("Søk", DetailedViewController.validSearchUrl(returnUrl))
            : new Breadcrumb("Mine registreringar", "/registrations");
    }

    private static String url(String path, String returnUrl, Object... pathVariables) {
        var variables = new ArrayList<>(List.of(pathVariables));
        variables.add(DetailedViewController.validSearchUrl(returnUrl));

        return UriComponentsBuilder.fromPath(path)
            .queryParam("returnUrl", "{returnUrl}")
            .encode()
            .buildAndExpand(variables.toArray())
            .toUriString();
    }
}
