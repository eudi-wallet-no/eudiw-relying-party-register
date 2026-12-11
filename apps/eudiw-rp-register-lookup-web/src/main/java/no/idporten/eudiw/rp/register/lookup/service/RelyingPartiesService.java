package no.idporten.eudiw.rp.register.lookup.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import no.idporten.eudiw.rp.register.lookup.exception.LookupServiceException;
import no.idporten.eudiw.rp.register.lookup.service.exception.NotFoundException;
import no.idporten.eudiw.rp.register.lookup.service.exception.RelyingPartyNotFoundException;
import no.idporten.eudiw.rp.register.lookup.web.resource.PagedResponse;
import no.idporten.eudiw.rp.register.lookup.web.resource.PartyResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.RelyingPartyEntitlementResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.SearchRelyingPartyResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.entitlement.EntitlementResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.entitlement.EntitlementsResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse.IntendedUseResource;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@RequiredArgsConstructor
public class RelyingPartiesService {

    private final RestClient restClient;

    public PagedResponse<RelyingPartyResource> search(SearchRelyingPartyResource searchResource) {
        return restClient.get()
                .uri(uriBuilder -> {
                    var builder = uriBuilder.path("/services")
                        .queryParam("includeInactive", searchResource.includeInactive())
                        .queryParamIfPresent("partyId", Optional.ofNullable(searchResource.partyId()))
                        .queryParam("searchTerm", searchResource.searchTerm())
                        .queryParam("hideSyntheticOrgnos", searchResource.hideSyntheticOrgnos())
                        .queryParam("page", searchResource.page())
                        .queryParam("pageSize", searchResource.pageSize())
                        .queryParam("sort", searchResource.ordering());
                    searchResource.requiredEntitlements()
                        .forEach(entitlement -> builder.queryParam("requiredEntitlements", entitlement));
                    return builder.build();
                })
                .retrieve()
                .toEntity(new ParameterizedTypeReference<PagedResponse<RelyingPartyResource>>() {})
                .getBody();
    }

    public PagedResponse<RelyingPartyResource> searchWithEntitlementDisplayNames(
        SearchRelyingPartyResource searchResource
    ) {
        PagedResponse<RelyingPartyResource> page = search(searchResource);
        if (page.content().isEmpty()) {
            return page;
        }

        Map<String, String> displayNames = getEntitlementDisplayNames();
        List<RelyingPartyResource> content = page.content().stream()
            .map(service -> withEntitlementDisplayNames(service, displayNames))
            .toList();

        return new PagedResponse<>(content, page.page());
    }

    public long count() {
        PagedResponse<RelyingPartyResource> page =
            search(new SearchRelyingPartyResource()
                .withPage(0)
                .withPageSize(1));
        return page.page().totalElements();
    }

    public RelyingPartyResource get(UUID id) {
        RelyingPartyResource service;
        try {
            service = restClient.get()
                .uri("/services/{id}", id)
                .retrieve()
                .body(RelyingPartyResource.class);
        } catch (NotFoundException e) {
            throw new RelyingPartyNotFoundException(e.getErrorDescription(), id.toString());
        }

        if (service == null) {
            throw new LookupServiceException("Service response is empty");
        }

        return service.relyingPartyEntitlements().isEmpty()
            ? service
            : withEntitlementDisplayNames(service, getEntitlementDisplayNames());
    }

    public PartyResource getParty(UUID id) {
        try {
            return restClient.get()
                .uri("/relying-parties/{id}", id)
                .retrieve()
                .body(PartyResource.class);
        } catch (NotFoundException e) {
            throw new RelyingPartyNotFoundException(e.getErrorDescription(), id.toString());
        }
    }

    public UUID getRegistrationServiceId(UUID id) {
        try {
            RegistrationService registration = restClient.get()
                .uri("/registrations/{id}", id)
                .retrieve()
                .body(RegistrationService.class);

            if (registration == null || registration.relyingPartyServiceId() == null) {
                throw new LookupServiceException("Registration response has no service ID");
            }

            return registration.relyingPartyServiceId();
        } catch (NotFoundException e) {
            throw new RelyingPartyNotFoundException(e.getErrorDescription(), id.toString());
        }
    }

    public RelyingPartyResource withIntendedUses(RelyingPartyResource relyingParty) {
        return relyingParty.withIntendedUses(readIntendedUses(relyingParty.id()));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RegistrationService(UUID relyingPartyServiceId) { }

    @Nullable
    private List<IntendedUseResource> readIntendedUses(UUID serviceId) {
        if (serviceId == null) {
            return null;
        }

        try {
            return restClient.get()
                .uri("/services/{serviceId}/intended-uses", serviceId)
                .retrieve()
                .toEntity(new ParameterizedTypeReference<List<IntendedUseResource>>() {})
                .getBody();
        } catch (LookupServiceException | RestClientException e) {
            log.warn("Could not read the intended uses of service {}. The purpose is shown as unavailable.", serviceId, e);
            return null;
        }
    }

    public List<EntitlementResource> getValidEntitlements() {
        return getEntitlements(false).stream()
            .filter(EntitlementResource::active)
            .toList();
    }

    private Map<String, String> getEntitlementDisplayNames() {
        try {
            return getEntitlements(true).stream()
                .collect(Collectors.toMap(
                    EntitlementResource::entitlement,
                    EntitlementResource::displayName,
                    (first, _) -> first));
        } catch (NotFoundException e) {
            throw new LookupServiceException("Role catalogue could not be read", e);
        }
    }

    private RelyingPartyResource withEntitlementDisplayNames(
        RelyingPartyResource service,
        Map<String, String> displayNames
    ) {
        return service.withRelyingPartyEntitlements(service.relyingPartyEntitlements().stream()
            .map(entitlement -> new RelyingPartyEntitlementResource(
                entitlement.entitlement(),
                displayNames.getOrDefault(entitlement.entitlement(), entitlement.entitlement())))
            .toList());
    }

    private List<EntitlementResource> getEntitlements(boolean includeInactive) {
        return Objects.requireNonNull( // should never fire since the ResponseErrorHandler would fire first.
                restClient.get()
                    .uri("/entitlements?includeInactive={includeInactive}", includeInactive)
                    .retrieve()
                    .toEntity(EntitlementsResource.class)
                    .getBody())
            .entitlements();
    }

    @ExceptionHandler(Exception.class)
    public void wrapUnexpectedRestClientException(Exception e) {
        throw new LookupServiceException("Register service REST client exception", e);
    }
}
