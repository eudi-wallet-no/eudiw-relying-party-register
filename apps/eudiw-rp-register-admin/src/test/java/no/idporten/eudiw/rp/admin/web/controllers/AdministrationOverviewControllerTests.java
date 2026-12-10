package no.idporten.eudiw.rp.admin.web.controllers;

import no.idporten.eudiw.rp.admin.integrations.registerservice.ServiceStatus;
import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.service.exception.NotFoundException;
import no.idporten.eudiw.rp.admin.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.admin.web.security.UserAuthorityService;
import no.idporten.eudiw.rp.admin.web.security.exception.InsufficientAuthorityException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdministrationOverviewControllerTests {

    private final RelyingPartiesService service = mock(RelyingPartiesService.class);
    private final UserAuthorityService authority = mock(UserAuthorityService.class);
    private final AdministrationOverviewController controller =
        new AdministrationOverviewController(service, authority);

    @Test
    @DisplayName("Should deny access before loading services for another organisation")
    void shouldDenyAccessBeforeLoadingServicesForAnotherOrganisation() {
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(UUID.randomUUID());
        var relyingParty = registerParty(registration);
        doThrow(new InsufficientAuthorityException("Access denied"))
            .when(authority).assertUserHasAccessTo(registration.orgno());

        assertThrows(InsufficientAuthorityException.class,
            () -> controller.relyingParty(relyingParty.id(), "/search"));
        verify(service, never()).getServices(any());
    }

    @Test
    @DisplayName("Should deny access to party and service views for another organisation")
    void shouldDenyAccessToPartyAndServiceViewsForAnotherOrganisation() {
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(UUID.randomUUID());
        var serviceId = UUID.randomUUID();
        var relyingParty = registerParty(registration);
        doThrow(new InsufficientAuthorityException("Access denied"))
            .when(authority).assertUserHasAccessTo(registration.orgno());

        assertThrows(InsufficientAuthorityException.class,
            () -> controller.relyingParty(relyingParty.id(), "/search"));
        assertThrows(InsufficientAuthorityException.class,
            () -> controller.service(relyingParty.id(), serviceId, "/search"));
        verify(service, never()).getService(any());
    }

    @Test
    @DisplayName("Should reject a service belonging to another relying party")
    void shouldRejectAServiceBelongingToAnotherRelyingParty() {
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(UUID.randomUUID());
        var serviceId = UUID.randomUUID();
        var relyingParty = registerParty(registration);
        when(service.getService(serviceId))
            .thenReturn(serviceSummary(serviceId, UUID.randomUUID(), List.of(), List.of()));

        assertThrows(NotFoundException.class, () -> controller.service(relyingParty.id(), serviceId, "/search"));
        verify(service, never()).getIntendedUses(any());
    }

    @Test
    @DisplayName("Should show a service without instances")
    void shouldShowAServiceWithoutInstances() {
        var partyId = UUID.randomUUID();
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(partyId);
        var serviceId = UUID.randomUUID();
        registerParty(registration);
        var selectedService = serviceSummary(serviceId, partyId, List.of(), List.of());
        when(service.getService(serviceId)).thenReturn(selectedService);
        when(service.getIntendedUses(serviceId)).thenReturn(List.of());

        var result = controller.service(partyId, serviceId, "/search");

        assertEquals(selectedService, result.getModel().get("service"));
        assertEquals(List.of(), result.getModel().get("instances"));
        verify(service, never()).getInstances(any());
    }

    @Test
    @DisplayName("Should show service roles and issuer URLs without a duplicate service lookup")
    void shouldShowServiceRolesAndIssuerUrlsWithoutADuplicateServiceLookup() {
        var partyId = UUID.randomUUID();
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(partyId);
        var serviceId = UUID.randomUUID();
        var provider = "https://uri.etsi.org/19475/Entitlement/Service_Provider";
        var issuer = "urn:issuer";
        var unknown = "urn:unknown";
        registerParty(registration);
        when(service.getService(serviceId)).thenReturn(
            serviceSummary(serviceId, partyId, List.of(), List.of(provider, issuer, unknown)));
        when(service.getEntitlementDisplayNames()).thenReturn(Map.of(provider, "Provider", issuer, "Issuer"));
        when(service.getServiceCredentialIssuerUrls(serviceId)).thenReturn(List.of(
            new V2RegisterClient.ServiceCredentialIssuerUrl(issuer, "https://issuer.example"),
            new V2RegisterClient.ServiceCredentialIssuerUrl(unknown, null)));

        var result = controller.service(partyId, serviceId, "/search");

        assertEquals(List.of(
            new AdministrationOverviewController.ServiceRole("Provider", null, false),
            new AdministrationOverviewController.ServiceRole("Issuer", "https://issuer.example", true),
            new AdministrationOverviewController.ServiceRole("urn:unknown", null, true)),
            result.getModel().get("roles"));
        assertTrue(Boolean.TRUE.equals(result.getModel().get("hasIssuerEntitlements")));
        verify(service, never()).getServiceEntitlements(any());
        verify(service, never()).getInstances(any());
    }

    @Test
    @DisplayName("Should list services without loading purposes per service")
    void shouldListServicesWithoutLoadingPurposesPerService() {
        var partyId = UUID.randomUUID();
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(partyId);
        var first = serviceSummary(UUID.randomUUID(), partyId, List.of(), List.of());
        var second = serviceSummary(UUID.randomUUID(), partyId, List.of(), List.of());
        registerParty(registration);
        when(service.getServices(partyId)).thenReturn(List.of(first, second));

        var result = controller.relyingParty(partyId, "/search");

        assertEquals(List.of(first, second), result.getModel().get("services"));
        verify(service, never()).getIntendedUses(any());
    }

    @Test
    @DisplayName("Should show all instances of the selected service from a single paged lookup")
    void shouldShowAllInstancesOfTheSelectedService() {
        var partyId = UUID.randomUUID();
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(partyId);
        var serviceId = UUID.randomUUID();
        var first = new V2RegisterClient.InstanceSummary(UUID.randomUUID(), serviceId, null, 1, List.of());
        var second = new V2RegisterClient.InstanceSummary(UUID.randomUUID(), serviceId, "2026-01-01", 2, List.of());
        registerParty(registration);
        when(service.getService(serviceId)).thenReturn(
            serviceSummary(serviceId, partyId, List.of(first.id(), second.id()), List.of()));
        when(service.getInstances(serviceId)).thenReturn(List.of(first, second));
        when(service.getIntendedUses(serviceId)).thenReturn(List.of());

        var result = controller.service(partyId, serviceId, "/search");

        assertEquals(List.of(first, second), result.getModel().get("instances"));
    }

    @Test
    @DisplayName("Should list active purposes before revoked purposes")
    void shouldListActivePurposesBeforeRevokedPurposes() {
        var partyId = UUID.randomUUID();
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(partyId);
        var serviceId = UUID.randomUUID();
        var firstActive = new RelyingPartyResource.IntendedUseDetails(
            UUID.randomUUID(), "first", "2026-01-01", null, List.of(), List.of(), List.of());
        var revoked = new RelyingPartyResource.IntendedUseDetails(
            UUID.randomUUID(), "revoked", "2026-01-02", "2026-02-01", List.of(), List.of(), List.of());
        var secondActive = new RelyingPartyResource.IntendedUseDetails(
            UUID.randomUUID(), "second", "2026-01-03", null, List.of(), List.of(), List.of());
        registerParty(registration);
        when(service.getService(serviceId)).thenReturn(serviceSummary(serviceId, partyId, List.of(), List.of()));
        when(service.getIntendedUses(serviceId)).thenReturn(List.of(firstActive, revoked, secondActive));

        var result = controller.service(partyId, serviceId, "/search");

        assertEquals(List.of(firstActive, secondActive, revoked), result.getModel().get("purposes"));
    }

    @Test
    @DisplayName("Should enable purpose revocation for an active service without instances")
    void shouldEnablePurposeRevocationForActiveServiceWithoutInstances() {
        var partyId = UUID.randomUUID();
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(partyId);
        var serviceId = UUID.randomUUID();
        var purposeId = UUID.randomUUID();
        var relyingParty = registerParty(registration);
        when(service.getService(serviceId)).thenReturn(serviceSummary(serviceId, partyId, List.of(), List.of()));
        when(service.getIntendedUses(serviceId)).thenReturn(List.of(new RelyingPartyResource.IntendedUseDetails(
            purposeId, "active-purpose", null, null, List.of(), List.of(), List.of())));

        var result = controller.service(relyingParty.id(), serviceId, "/search");

        assertTrue(Boolean.TRUE.equals(result.getModel().get("canRevokeIntendedUse")));
        verify(service, never()).get(any());
    }

    @Test
    @DisplayName("Should enable purpose revocation for a suspended service")
    void shouldEnablePurposeRevocationForSuspendedService() {
        var partyId = UUID.randomUUID();
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(partyId);
        var serviceId = UUID.randomUUID();
        var purposeId = UUID.randomUUID();
        var relyingParty = registerParty(registration);
        when(service.getService(serviceId))
            .thenReturn(serviceSummary(serviceId, partyId, List.of(), List.of(), ServiceStatus.SUSPENDED));
        when(service.getIntendedUses(serviceId)).thenReturn(List.of(new RelyingPartyResource.IntendedUseDetails(
            purposeId, "active-purpose", null, null, List.of(), List.of(), List.of())));

        var result = controller.service(relyingParty.id(), serviceId, "/search");

        assertTrue(Boolean.TRUE.equals(result.getModel().get("canRevokeIntendedUse")));
    }

    @Test
    @DisplayName("Should not enable purpose revocation for a revoked service")
    void shouldNotEnablePurposeRevocationForRevokedService() {
        var partyId = UUID.randomUUID();
        var registration = ResourceGenerator.generateRelyingPartyResource().withRelyingPartyId(partyId);
        var serviceId = UUID.randomUUID();
        var purposeId = UUID.randomUUID();
        var relyingParty = registerParty(registration);
        when(service.getService(serviceId))
            .thenReturn(serviceSummary(serviceId, partyId, List.of(), List.of(), ServiceStatus.REVOKED));
        when(service.getIntendedUses(serviceId)).thenReturn(List.of(new RelyingPartyResource.IntendedUseDetails(
            purposeId, "active-purpose", null, null, List.of(), List.of(), List.of())));

        var result = controller.service(relyingParty.id(), serviceId, "/search");

        assertFalse(Boolean.TRUE.equals(result.getModel().get("canRevokeIntendedUse")));
    }

    private V2RegisterClient.RelyingParty registerParty(RelyingPartyResource registration) {
        var relyingParty = new V2RegisterClient.RelyingParty(
            registration.relyingPartyId(), registration.orgno(), null, null, registration.publicSector(),
            null, null, null, null, null);
        when(service.getRelyingPartyInformation(relyingParty.id())).thenReturn(relyingParty);

        return relyingParty;
    }

    private static V2RegisterClient.ServiceSummary serviceSummary(UUID serviceId, UUID partyId, List<UUID> instanceIds,
                                                                  List<String> entitlements) {
        return serviceSummary(serviceId, partyId, instanceIds, entitlements, ServiceStatus.ACTIVE);
    }

    private static V2RegisterClient.ServiceSummary serviceSummary(UUID serviceId, UUID partyId, List<UUID> instanceIds,
                                                                  List<String> entitlements, ServiceStatus status) {
        return new V2RegisterClient.ServiceSummary(
            serviceId, partyId, "Service", null, null, List.of(), instanceIds,
            null, null, entitlements, List.of(), List.of(), false, List.of(), List.of(), status);
    }
}
