package no.idporten.eudiw.rp.admin.integrations.registerservice;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyEaaResource;
import no.idporten.eudiw.rp.admin.web.resource.certificates.RelyingPartyCertificateResource;
import no.idporten.eudiw.rp.admin.service.exception.NotFoundException;
import no.idporten.eudiw.rp.admin.service.exception.RelyingPartyNotFoundException;
import no.idporten.eudiw.rp.admin.service.exception.UnrecognizedErrorResponseException;
import no.idporten.eudiw.rp.admin.service.exception.RevocationUnconfirmedException;
import org.springframework.web.client.RestClientException;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyEntitlementResource;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.admin.web.resource.PagedResponse;
import no.idporten.eudiw.rp.admin.web.resource.SearchRelyingPartyResource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Component
public class V2RegisterClient {

    private static final String INTENDED_USES_PATH = "/services/{serviceId}/intended-uses";

    private final RestClient restClient;
    private final RestClient nonRetryingRestClient;

    public V2RegisterClient(
        @Qualifier("v2RestClient") RestClient restClient,
        @Qualifier("v2NonRetryingRestClient") RestClient nonRetryingRestClient
    ) {
        this.restClient = restClient;
        this.nonRetryingRestClient = nonRetryingRestClient;
    }

    public void createIntendedUse(UUID serviceId, CreateIntendedUseRequest request) {
        nonRetryingRestClient.post()
            .uri(INTENDED_USES_PATH, serviceId)
            .body(request)
            .retrieve()
            .toBodilessEntity();
    }

    public void revokeIntendedUse(UUID serviceId, UUID intendedUseId) {
        nonRetryingRestClient.patch()
            .uri(INTENDED_USES_PATH + "/{id}/revoke", serviceId, intendedUseId)
            .retrieve()
            .toBodilessEntity();
    }

    public UUID createInstance(CreateInstanceRequest request) {
        InstanceCreation response = restClient.post()
            .uri("/instances")
            .body(request)
            .retrieve()
            .body(InstanceCreation.class);
        if (response == null || response.id() == null) {
            throw new UnrecognizedErrorResponseException(
                "Unable to create instance: response is missing the instance ID");
        }

        return response.id();
    }

    public List<Registration> getRegistrations(String orgno) {
        List<Registration> registrations = restClient.get()
            .uri(builder -> builder.path("/registrations").queryParam("orgno", orgno).build())
            .retrieve()
            .body(new ParameterizedTypeReference<>() {});
        if (registrations == null) {
            throw new UnrecognizedErrorResponseException(
                "Unable to retrieve registrations from register service: response body is empty");
        }
        return registrations;
    }

    public RelyingPartyResource getRelyingParty(UUID relyingPartyInstanceId) {
        String registrationPath = "/registrations/" + relyingPartyInstanceId;
        RegistrationDetails registrationDetails;

        try {
            registrationDetails = restClient.get()
                .uri(registrationPath)
                .retrieve()
                .body(RegistrationDetails.class);
        } catch (NotFoundException e) {
            var notFound = new RelyingPartyNotFoundException(e.getErrorDescription(), relyingPartyInstanceId.toString());
            notFound.initCause(e);
            throw notFound;
        }

        if (registrationDetails == null) {
            throw new UnrecognizedErrorResponseException(
                "Unable to retrieve " + registrationPath + " from register service: response body is empty");
        }

        return registrationDetails.toRelyingPartyResource(
            getIntendedUses(registrationDetails.relyingPartyServiceId()));
    }

    public List<RelyingPartyResource.IntendedUseDetails> getIntendedUses(UUID relyingPartyServiceId) {
        List<RelyingPartyResource.IntendedUseDetails> intendedUses = restClient.get()
            .uri(INTENDED_USES_PATH, relyingPartyServiceId)
            .retrieve()
            .body(new ParameterizedTypeReference<>() {});
        if (intendedUses == null) {
            throw new UnrecognizedErrorResponseException(
                "Unable to retrieve intended uses for service " + relyingPartyServiceId + ": response body is empty");
        }

        return intendedUses;
    }

    public List<ServiceSummary> getServices(UUID relyingPartyId) {
        List<ServiceSummary> services = new ArrayList<>();
        long page = 0;
        long totalPages;
        do {
            long currentPage = page;
            PagedResponse<ServiceSummary> response = restClient.get()
                .uri(builder -> builder.path("/services")
                    .queryParam("partyId", relyingPartyId)
                    .queryParam("includeInactive", true)
                    .queryParam("page", currentPage)
                    .queryParam("pageSize", 100)
                    .build())
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});

            if (response == null || !hasRequiredServicePageData(response, relyingPartyId, page)) {
                throw new UnrecognizedErrorResponseException(
                    "Unable to retrieve services for relying party " + relyingPartyId);
            }

            services.addAll(response.content());
            totalPages = response.page().totalPages();
            page++;
        } while (page < totalPages);

        return services;
    }

    public ServiceSummary getService(UUID serviceId) {
        ServiceSummary service = restClient.get()
            .uri("/services/{id}", serviceId)
            .retrieve()
            .body(ServiceSummary.class);
        if (!hasRequiredServiceData(service) || !serviceId.equals(service.id())) {
            throw new UnrecognizedErrorResponseException("Unable to retrieve service " + serviceId);
        }

        return service;
    }

    public List<InstanceSummary> getInstances(UUID serviceId) {
        List<InstanceSummary> instances = new ArrayList<>();
        long page = 0;
        long totalPages;

        do {
            long currentPage = page;
            PagedResponse<InstanceSummary> response = restClient.get()
                .uri(builder -> builder.path("/instances")
                    .queryParam("serviceId", serviceId)
                    .queryParam("includeInactive", true)
                    .queryParam("page", currentPage)
                    .queryParam("pageSize", 100)
                    .build())
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});

            if (response == null || !hasRequiredInstancePageData(response, serviceId, page)) {
                throw new UnrecognizedErrorResponseException("Unable to retrieve instances for service " + serviceId);
            }

            instances.addAll(response.content());
            totalPages = response.page().totalPages();
            page++;
        } while (page < totalPages);

        return instances;
    }

    public PagedResponse<ServiceSearchResult> searchServices(SearchRelyingPartyResource searchResource) {
        PagedResponse<ServiceSearchResult> services = restClient.get()
            .uri(builder -> {
                var parameters = new ArrayList<Object>();
                parameters.add(searchResource.getSearchTerm());
                builder.path("/services")
                    .queryParam("searchTerm", "{searchTerm}")
                    .queryParam("includeInactive", searchResource.isIncludeInactive())
                    .queryParam("hideSyntheticOrgnos", searchResource.isHideSyntheticOrgnos())
                    .queryParam("page", searchResource.getPage())
                    .queryParam("pageSize", searchResource.getPageSize())
                    .queryParam("sort", "{sort}");
                parameters.add(searchResource.getOrdering());
                searchResource.getRequiredEntitlements().forEach(entitlement -> {
                    builder.queryParam("requiredEntitlements", "{entitlement" + parameters.size() + "}");
                    parameters.add(entitlement);
                });
                return builder.build(parameters.toArray());
            })
            .retrieve()
            .body(new ParameterizedTypeReference<>() {});

        if (services == null || !hasRequiredServiceSearchData(services)) {
            throw new UnrecognizedErrorResponseException(
                "Unable to search services in register service: response is missing search data");
        }

        return services;
    }

    public void revokeInstance(UUID instanceId) {
        revoke("/instances/{id}/revoke", instanceId);
    }

    public void revokeService(UUID serviceId) {
        revoke("/services/{id}/revoke", serviceId);
    }

    public void revokeRelyingParty(UUID relyingPartyId) {
        revoke("/relying-parties/{id}/revoke", relyingPartyId);
    }

    private void revoke(String path, UUID id) {
        try {
            restClient.patch()
                .uri(path, id)
                .retrieve()
                .onStatus(HttpStatusCode::is5xxServerError, (request, response) -> {
                    try {
                        new V2RegisterClientErrorHandler().handleError(request.getURI(), request.getMethod(), response);
                    } catch (RuntimeException exception) {
                        throw new RevocationUnconfirmedException(exception);
                    }
                })
                .toBodilessEntity();
        } catch (RestClientException exception) {
            throw new RevocationUnconfirmedException(exception);
        }
    }

    public void updateInstanceRoles(UUID instanceId, InstanceRolesRequest request) {
        restClient.patch()
            .uri("/instances/{id}/entitlements", instanceId)
            .body(request)
            .retrieve()
            .toBodilessEntity();
    }

    public RelyingParty getRelyingPartyInformation(UUID relyingPartyId) {
        return restClient.get()
            .uri("/relying-parties/{id}", relyingPartyId)
            .retrieve()
            .body(RelyingParty.class);
    }

    public void updateRelyingPartyInformation(UUID relyingPartyId, RelyingPartyInformation information) {
        restClient.patch()
            .uri("/relying-parties/{id}", relyingPartyId)
            .body(information)
            .retrieve()
            .toBodilessEntity();
    }

    public void updateServiceInformation(UUID serviceId, ServiceInformation information) {
        restClient.patch()
            .uri("/services/{id}", serviceId)
            .body(information)
            .retrieve()
            .toBodilessEntity();
    }

    public record ServiceInformation(String serviceTradeName, String serviceIdentifier,
                                     List<RelyingPartyResource.MultiLangStringDetails> srvDescription,
                                     @JsonProperty("supportURI") String supportUri, String email, String phone) {
    }

    public record InstanceRolesRequest(List<RoleRequest> relyingPartyEntitlements) {
    }

    public record InstanceEaasRequest(List<RelyingPartyEaaResource> relyingPartyEaas) {
    }

    public record RoleRequest(String entitlement) {
    }

    public List<ServiceCredentialIssuerUrl> getServiceCredentialIssuerUrls(UUID serviceId) {
        List<ServiceCredentialIssuerUrl> credentialIssuerUrls = restClient.get()
            .uri("/services/{id}/credential-issuer-urls", serviceId)
            .retrieve()
            .body(new ParameterizedTypeReference<>() {});

        if (credentialIssuerUrls == null) {
            throw new UnrecognizedErrorResponseException("The service URL response body is empty");
        }

        return credentialIssuerUrls;
    }

    public List<String> getServiceEntitlements(UUID serviceId) {
        ServiceEntitlements serviceEntitlements = restClient.get()
            .uri("/services/{id}", serviceId)
            .retrieve()
            .body(ServiceEntitlements.class);

        if (serviceEntitlements == null || serviceEntitlements.entitlements() == null) {
            throw new UnrecognizedErrorResponseException("The service role response is empty");
        }

        return serviceEntitlements.entitlements();
    }

    public void updateServiceCredentialIssuerUrls(UUID serviceId, List<ServiceCredentialIssuerUrl> credentialIssuerUrls) {
        restClient.patch()
            .uri("/services/{id}/credential-issuer-urls", serviceId)
            .body(credentialIssuerUrls)
            .retrieve()
            .toBodilessEntity();
    }

    public void updateServiceEntitlements(UUID serviceId, ServiceEntitlementsRequest request) {
        restClient.patch()
            .uri("/services/{id}/entitlements", serviceId)
            .body(request)
            .retrieve()
            .toBodilessEntity();
    }

    public record ServiceCredentialIssuerUrl(String entitlement, String credentialIssuerUrl) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ServiceEntitlements(List<String> entitlements) { }

    public record ServiceEntitlementsRequest(
        List<String> entitlements,
        List<ServiceCredentialIssuerUrl> credentialIssuerUrls
    ) { }

    public record CreateInstanceRequest(
        String orgno,
        String serviceTradeName,
        List<RoleRequest> relyingPartyEntitlements
    ) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InstanceCreation(UUID id) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RelyingParty(UUID id, String orgno, String tradeName, String country,
                               boolean isPSB, RelyingPartyResource.LegalPersonDetails legalPerson,
                               List<String> postalAddress, List<String> email, List<String> phone,
                               @JsonProperty("infoURI") List<String> informationUri,
                               String providerType,
                               List<RelyingPartyResource.IdentifierDetails> identifier,
                               List<RelyingPartyResource.PolicyDetails> policy,
                               List<String> x5c,
                               RelyingPartyResource.SupervisoryAuthorityDetails supervisoryAuthority,
                               @JsonProperty("registryURI") String registryUri,
                               String revokedAt) {

        public RelyingParty(UUID id, String orgno, String tradeName, String country,
                            boolean isPSB, RelyingPartyResource.LegalPersonDetails legalPerson,
                            List<String> postalAddress, List<String> email, List<String> phone,
                            List<String> informationUri) {
            this(id, orgno, tradeName, country, isPSB, legalPerson, postalAddress, email, phone,
                informationUri, null, null, null, null, null, null, null);
        }

        public ServiceStatus effectiveStatus() {
            return revokedAt == null ? ServiceStatus.ACTIVE : ServiceStatus.REVOKED;
        }

        public boolean revoked() {
            return revokedAt != null;
        }
    }

    public record RelyingPartyInformation(String tradeName, String country, List<String> postalAddress,
                                        List<String> email, List<String> phone,
                                        @JsonProperty("infoURI") List<String> informationUri) {
    }

    public void updateInstanceEaas(UUID instanceId, InstanceEaasRequest request) {
        restClient.patch()
            .uri("/instances/{id}/eaas", instanceId)
            .body(request)
            .retrieve()
            .toBodilessEntity();
    }

    public List<Entitlement> getEntitlements(boolean includeInactive) {
        Entitlements entitlementCatalog = restClient.get()
            .uri(builder -> builder.path("/entitlements").queryParam("includeInactive", includeInactive).build())
            .retrieve()
            .body(Entitlements.class);

        if (entitlementCatalog == null || !hasRequiredCatalogData(entitlementCatalog)) {
            throw new UnrecognizedErrorResponseException(
                "Unable to retrieve entitlements from register service: response is missing the catalog");
        }
        return entitlementCatalog.entitlements();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ServiceSummary(UUID id, UUID partyId, String serviceTradeName, String serviceIdentifier,
                                 @JsonProperty("supportURI") String supportUri,
                                 List<RelyingPartyResource.MultiLangStringDetails> srvDescription,
                                 List<UUID> instanceIds, String email, String phone,
                                 List<String> entitlements,
                                 List<String> subEntitlements,
                                 List<RelyingPartyResource.ProvidedAttestationDetails> providesAttestations,
                                 @JsonProperty("isIntermediary") Boolean isIntermediary,
                                 List<RelyingPartyResource.ServiceReferenceDetails> usesIntermediaries,
                                 List<RelyingPartyResource.ServiceReferenceDetails> servedWRPServices,
                                 ServiceStatus status) {

        public ServiceSummary {
            entitlements = entitlements == null ? List.of() : entitlements;
        }

        public boolean isActive() {
            return status == ServiceStatus.ACTIVE;
        }

        public boolean revoked() {
            return status == ServiceStatus.REVOKED;
        }

        public ServiceStatus effectiveStatus(boolean relyingPartyRevoked) {
            return ServiceStatus.resolveServiceStatus(status, true, relyingPartyRevoked);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ServiceSearchResult(UUID id, UUID partyId, String orgno, String organizationName,
                                      boolean partyRevoked, String serviceTradeName, ServiceStatus status,
                                      List<String> entitlements) {

        public ServiceSearchResult {
            entitlements = entitlements == null ? List.of() : entitlements;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InstanceSummary(UUID id, UUID serviceId, String revokedAt, long createdMs,
                                  List<RelyingPartyEntitlement> relyingPartyEntitlements) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entitlement(UUID id, String entitlement, boolean active, String displayName) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entitlements(List<Entitlement> entitlements) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RegistrationDetails(
        UUID id,
        UUID relyingPartyServiceId,
        UUID relyingPartyId,
        String orgno,
        String organizationName,
        String serviceTradeName,
        boolean isPSB,
        List<RelyingPartyEntitlement> relyingPartyEntitlements,
        List<RelyingPartyEaaResource> relyingPartyEaas,
        List<RelyingPartyCertificateResource> accessCertificates,
        List<RelyingPartyCertificateResource> issuerCertificates,
        long createdMs,
        long lastUpdatedMs,
        String revokedAt,
        RelyingPartyResource.RelyingPartyDetails relyingParty,
        RelyingPartyResource.RelyingPartyServiceDetails relyingPartyService
    ) {
        public RelyingPartyResource toRelyingPartyResource(
            List<RelyingPartyResource.IntendedUseDetails> intendedUses
        ) {
            return new RelyingPartyResource(
                id,
                orgno,
                serviceTradeName,
                organizationName,
                isPSB,
                relyingPartyEntitlements.stream()
                    .map(relyingPartyEntitlement -> new RelyingPartyEntitlementResource(
                        relyingPartyEntitlement.entitlement(),
                        relyingPartyEntitlement.displayName(),
                        relyingPartyEntitlement.credentialIssuerUrl()))
                    .toList(),
                relyingPartyEaas,
                accessCertificates,
                issuerCertificates,
                createdMs,
                lastUpdatedMs,
                revokedAt,
                relyingParty,
                relyingPartyService,
                intendedUses,
                relyingPartyId,
                relyingPartyServiceId);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RelyingPartyEntitlement(String entitlement, String displayName, String credentialIssuerUrl) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Registration(UUID id, UUID partyId, UUID serviceId, String serviceTradeName,
                               List<Role> relyingPartyEntitlements,
                               Long createdMs, Long lastUpdatedMs) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Role(String displayName) {
    }

    private static boolean hasRequiredServicePageData(
        PagedResponse<ServiceSummary> response,
        UUID partyId,
        long page
    ) {
        return response.content() != null
            && response.page() != null
            && response.page().number() == page
            && response.page().totalPages() >= 0
            && response.content().stream().allMatch(service -> hasRequiredServiceData(service)
                && partyId.equals(service.partyId()));
    }

    private static boolean hasRequiredServiceData(ServiceSummary service) {
        return service != null
            && service.id() != null
            && service.partyId() != null
            && service.instanceIds() != null
            && service.instanceIds().stream().noneMatch(Objects::isNull);
    }

    private static boolean hasRequiredInstancePageData(
        PagedResponse<InstanceSummary> response,
        UUID serviceId,
        long page
    ) {
        return response.content() != null
            && response.page() != null
            && response.page().number() == page
            && response.page().totalPages() >= 0
            && response.content().stream().allMatch(instance -> instance != null
                && instance.id() != null
                && serviceId.equals(instance.serviceId())
                && instance.relyingPartyEntitlements() != null);
    }

    private static boolean hasRequiredServiceSearchData(PagedResponse<ServiceSearchResult> searchResponse) {
        return searchResponse.content() != null
            && searchResponse.page() != null
            && searchResponse.content().stream().allMatch(V2RegisterClient::hasRequiredServiceSearchResultData);
    }

    private static boolean hasRequiredServiceSearchResultData(ServiceSearchResult relyingPartyService) {
        return relyingPartyService != null
            && relyingPartyService.id() != null
            && relyingPartyService.partyId() != null
            && relyingPartyService.orgno() != null
            && relyingPartyService.status() != null
            && relyingPartyService.entitlements() != null;
    }

    private static boolean hasRequiredCatalogData(Entitlements entitlementCatalog) {
        return entitlementCatalog.entitlements() != null
            && entitlementCatalog.entitlements().stream().allMatch(V2RegisterClient::hasRequiredEntitlementData);
    }

    private static boolean hasRequiredEntitlementData(Entitlement entitlement) {
        return entitlement != null && entitlement.entitlement() != null;
    }

    public record IntendedUsePurpose(String lang, String content) {
    }

    public record IntendedUsePolicy(String type, String policyURI) {
    }

    public record IntendedUseCredential(
        String format,
        @JsonInclude(JsonInclude.Include.NON_NULL) String displayName,
        Map<String, Object> meta,
        List<Map<String, Object>> claims
    ) {
        public IntendedUseCredential(String format, Map<String, Object> meta, List<Map<String, Object>> claims) {
            this(format, null, meta, claims);
        }
    }

    public record CreateIntendedUseRequest(
        List<IntendedUsePurpose> purpose,
        List<IntendedUsePolicy> privacyPolicy,
        List<IntendedUseCredential> credentials
    ) {
    }
}
