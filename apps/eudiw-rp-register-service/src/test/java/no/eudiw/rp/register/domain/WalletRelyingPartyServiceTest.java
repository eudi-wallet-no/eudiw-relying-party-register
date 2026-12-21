package no.eudiw.rp.register.domain;

import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("WalletRelyingPartyService intermediary configuration")
class WalletRelyingPartyServiceTest {

    private static final ServiceReference CLIENT_REFERENCE = new ServiceReference(
        List.of(new Identifier("urn:example:identifier", "client-party")),
        "client-service", "https://registry.example/wrp");
    private static final ServiceReference INTERMEDIARY_REFERENCE = new ServiceReference(
        List.of(new Identifier("urn:example:identifier", "party-1")),
        "proxy", "https://registry.example/wrp");

    @Test
    @DisplayName("Starts active and records its creation date")
    void startsActiveWithCreationDate() {
        var service = new WalletRelyingPartyService("Service", null, List.of());

        assertEquals(WalletRelyingPartyService.STATUS_ACTIVE, service.getStatus());
        assertTrue(service.isActive());
        assertEquals(LocalDate.now(ZoneOffset.UTC), service.getCreatedAt());
        assertNull(service.getSuspendedAt());
        assertNull(service.getRevokedAt());
    }

    @Test
    @DisplayName("Should revoke a service terminally and keep the first revocation date")
    void shouldRevokeServiceTerminallyAndKeepTheFirstRevocationDate() {
        var service = new WalletRelyingPartyService("Service", null, List.of());

        service.revoke();
        LocalDate revokedAt = service.getRevokedAt();

        assertEquals(WalletRelyingPartyService.STATUS_REVOKED, service.getStatus());
        assertFalse(service.isActive());
        assertEquals(LocalDate.now(ZoneOffset.UTC), revokedAt);

        service.revoke();
        assertEquals(revokedAt, service.getRevokedAt());
    }

    @Test
    @DisplayName("Default to a non-intermediary with empty lists in the legacy constructor")
    void legacyConstructorDefaultsToNonIntermediaryWithEmptyLists() {
        var service = new WalletRelyingPartyService("Service", null, List.of());

        assertFalse(isIntermediary(service));
        assertTrue(service.getUsesIntermediaries().isEmpty());
        assertTrue(service.getServedWRPServices().isEmpty());
    }

    @Test
    @DisplayName("Allow both lists to be empty for either intermediary flag")
    void allowsBothListsToBeEmptyForEitherIntermediaryFlag() {
        var regularService = new WalletRelyingPartyService(
            "Regular", null, List.of(), false, List.of(), List.of());
        var intermediaryService = new WalletRelyingPartyService(
            "Intermediary", null, List.of(), true, List.of(), List.of());

        assertFalse(isIntermediary(regularService));
        assertTrue(isIntermediary(intermediaryService));
    }

    @Test
    @DisplayName("Allow an intermediary reference for a non-intermediary service")
    void allowsUsesIntermediariesOnlyForNonIntermediaryServices() {
        var service = new WalletRelyingPartyService(
            "Client",
            null,
            List.of(),
            false,
            List.of(INTERMEDIARY_REFERENCE),
            List.of()
        );

        assertFalse(isIntermediary(service));
        assertEquals("proxy", service.getUsesIntermediaries().getFirst().serviceIdentifier());
    }

    @Test
    @DisplayName("Allow a served service reference for an intermediary service")
    void allowsServedServicesOnlyForIntermediaryServices() {
        var service = new WalletRelyingPartyService(
            "Proxy", null, List.of(), true, List.of(), List.of(CLIENT_REFERENCE));

        assertTrue(isIntermediary(service));
        assertEquals(List.of(CLIENT_REFERENCE), service.getServedWRPServices());
    }

    @Test
    @DisplayName("Reject an intermediary that uses another intermediary at construction")
    void rejectsIntermediaryThatUsesAnotherIntermediaryAtConstruction() {
        var intermediaryReference = INTERMEDIARY_REFERENCE;

        assertThrows(IllegalArgumentException.class, () -> new WalletRelyingPartyService(
            "Invalid",
            null,
            List.of(),
            true,
            List.of(intermediaryReference),
            List.of()
        ));
    }

    @Test
    @DisplayName("Reject served services for a non-intermediary at construction")
    void rejectsServedServicesForNonIntermediaryAtConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new WalletRelyingPartyService(
            "Invalid", null, List.of(), false, List.of(), List.of(CLIENT_REFERENCE)));
    }

    @Test
    @DisplayName("Leave the previous state unchanged when reconfiguration is rejected")
    void rejectedReconfigurationLeavesPreviousStateUnchanged() {
        var service = new WalletRelyingPartyService(
            "Proxy", null, List.of(), true, List.of(), List.of(CLIENT_REFERENCE));

        assertThrows(IllegalArgumentException.class, () ->
            service.setIntermediaryConfiguration(false, List.of(), List.of(CLIENT_REFERENCE)));

        assertTrue(isIntermediary(service));
        assertEquals(List.of(CLIENT_REFERENCE), service.getServedWRPServices());
        assertTrue(service.getUsesIntermediaries().isEmpty());
    }

    @Test
    @DisplayName("Copy incoming lists and not expose mutable state")
    void copiesIncomingListsAndDoesNotExposeMutableState() {
        var servedServices = new ArrayList<>(List.of(CLIENT_REFERENCE));
        var service = new WalletRelyingPartyService(
            "Proxy", null, List.of(), true, List.of(), servedServices);
        servedServices.clear();

        assertEquals(List.of(CLIENT_REFERENCE), service.getServedWRPServices());
        assertThrows(UnsupportedOperationException.class,
            () -> service.getServedWRPServices().add(new ServiceReference(
                List.of(new Identifier("urn:example:identifier", "other-party")),
                "another-service", "https://registry.example/wrp")));
        assertThrows(UnsupportedOperationException.class,
            () -> service.getUsesIntermediaries().add(
                INTERMEDIARY_REFERENCE));
    }

    @Test
    @DisplayName("Should keep party identifiers the same in a service reference")
    void shouldPreserveServiceReferenceIdentifiersAndPreventChangesThroughTheReference() {
        var partyIdentifier = new Identifier("urn:example:identifier", "client-party");
        var identifiers = new ArrayList<>(List.of(partyIdentifier));
        var reference = new ServiceReference(identifiers, "client-service", "https://registry.example/wrp");
        identifiers.clear();

        assertEquals(List.of(partyIdentifier), reference.identifier());
        assertThrows(UnsupportedOperationException.class, () -> reference.identifier().clear());
    }

    private boolean isIntermediary(WalletRelyingPartyService service) {
        return Boolean.TRUE.equals(ReflectionTestUtils.getField(service, "isIntermediary"));
    }
}
