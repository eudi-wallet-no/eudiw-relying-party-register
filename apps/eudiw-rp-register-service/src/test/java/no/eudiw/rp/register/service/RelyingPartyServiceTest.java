package no.eudiw.rp.register.service;

import no.eudiw.rp.register.domain.Entitlement;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEaa;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;
import no.eudiw.rp.register.exception.BadRequestException;
import no.eudiw.rp.register.repository.EntitlementRepository;
import no.eudiw.rp.register.repository.RelyingPartyInstanceRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyServiceRepository;
import no.eudiw.rp.register.testdata.EntityGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RelyingPartyServiceTest {

    private final EntitlementRepository entitlementRepository = mock(EntitlementRepository.class);
    private final RelyingPartyInstanceRepository repository = mock(RelyingPartyInstanceRepository.class);
    private final WalletRelyingPartyRepository walletRelyingPartyRepository = mock(WalletRelyingPartyRepository.class);
    private final WalletRelyingPartyLookupService walletRelyingPartyLookupService = mock(WalletRelyingPartyLookupService.class);
    private final WalletRelyingPartyServiceRepository walletRelyingPartyServiceRepository = mock(WalletRelyingPartyServiceRepository.class);
    private final RelyingPartyCertificateService certificateService = mock(RelyingPartyCertificateService.class);
    private final RelyingPartyService service =
        new RelyingPartyService(
            entitlementRepository, repository, walletRelyingPartyRepository, walletRelyingPartyLookupService,
            walletRelyingPartyServiceRepository, certificateService);

    @Test
    void createsRelyingPartyForActiveWalletRelyingPartyWithActiveEntitlement() {
        WalletRelyingParty walletRelyingParty = new WalletRelyingParty("Entity", "123456789", false, List.of());
        RelyingPartyEntitlement entitlement = new RelyingPartyEntitlement("active-entitlement");
        RelyingPartyEaa eaa = new RelyingPartyEaa("namespace", "intent");
        when(entitlementRepository.findAllByActive(true)).thenReturn(
            List.of(new Entitlement("active-entitlement", true, "Active", "test-ca")));
        when(walletRelyingPartyLookupService.findWalletRelyingPartyForOrgno("123456789"))
            .thenReturn(Optional.of(walletRelyingParty));
        when(repository.saveAndFlush(any(RelyingPartyInstance.class))).thenAnswer(call -> call.getArgument(0));

        RelyingPartyInstance result =
            service.createRelyingParty("123456789", "Trade name", List.of(entitlement), List.of(eaa));

        ArgumentCaptor<RelyingPartyInstance> saved = ArgumentCaptor.forClass(RelyingPartyInstance.class);
        verify(repository).saveAndFlush(saved.capture());
        assertSame(saved.getValue(), result);
        assertSame(walletRelyingParty, result.getWalletRelyingPartyService().getWalletRelyingParty());
        assertEquals("Trade name", result.getWalletRelyingPartyService().getServiceTradeName());
        assertSame(result, entitlement.getRelyingPartyInstance());
        assertSame(result, eaa.getRelyingPartyInstance());
        verify(walletRelyingPartyServiceRepository).save(result.getWalletRelyingPartyService());
        assertEquals(List.of(result.getWalletRelyingPartyService()), walletRelyingParty.getServices());
        verify(walletRelyingPartyLookupService, never()).createWalletRelyingParty(any());
    }

    @ParameterizedTest
    @MethodSource("missingCollections")
    void rejectsMissingCollectionsBeforeSaving(
        List<RelyingPartyEntitlement> entitlements, List<RelyingPartyEaa> eaas
    ) {
        assertThrows(BadRequestException.class,
            () -> service.createRelyingParty("123456789", "Name", entitlements, eaas));

        verifyNoInteractions(entitlementRepository, repository, walletRelyingPartyLookupService, walletRelyingPartyServiceRepository);
    }

    private static Stream<Arguments> missingCollections() {
        return Stream.of(
            arguments(null, List.of()),
            arguments(List.of(), null),
            arguments(null, null)
        );
    }

    @Test
    void rejectsUnrecognizedOrInactiveEntitlementBeforeSaving() {
        List<RelyingPartyEntitlement> entitlements =
            List.of(new RelyingPartyEntitlement("invalid-entitlement"));

        assertThrows(BadRequestException.class,
            () -> service.createRelyingParty("123456789", "Name", entitlements, List.of()));

        verify(entitlementRepository).findAllByActive(true);
        verify(repository, never()).saveAndFlush(any());
        verifyNoInteractions(walletRelyingPartyLookupService, walletRelyingPartyServiceRepository);
    }

    @Test
    @DisplayName("Should reject a case variant of an active catalog entitlement")
    void shouldRejectCaseVariantOfActiveCatalogEntitlement() {
        String canonicalEntitlement = "https://uri.etsi.org/19475/Entitlement/Service_Provider";
        String submittedEntitlement = "https://uri.etsi.org/19475/Entitlement/service_provider";
        when(entitlementRepository.existsByEntitlementAndActive(submittedEntitlement, true)).thenReturn(true);
        when(entitlementRepository.findAllByActive(true)).thenReturn(
            List.of(new Entitlement(canonicalEntitlement, true, "Service provider", "test-ca")));

        assertThrows(BadRequestException.class,
            () -> service.validateEntitlements(List.of(new RelyingPartyEntitlement(submittedEntitlement))));

        verify(entitlementRepository).findAllByActive(true);
        verify(entitlementRepository, never()).existsByEntitlementAndActive(any(), anyBoolean());
    }

    @Test
    void rejectsInactiveWalletRelyingPartyBeforeSaving() {
        WalletRelyingParty walletRelyingParty = new WalletRelyingParty("Entity", "123456789", false, List.of());
        walletRelyingParty.revoke();
        when(walletRelyingPartyLookupService.findWalletRelyingPartyForOrgno("123456789"))
            .thenReturn(Optional.of(walletRelyingParty));

        assertThrows(BadRequestException.class,
            () -> service.createRelyingParty("123456789", "Name", List.of(), List.of()));

        verifyNoInteractions(repository, walletRelyingPartyServiceRepository);
    }

    @Test
    @DisplayName("Should revoke service and instance when a party is revoked")
    void shouldRevokeServiceAndInstanceWhenAPartyIsRevoked() {
        var relyingPartyInstance = new RelyingPartyInstance(List.of(), List.of(), List.of());
        var walletRelyingPartyService =
            new WalletRelyingPartyService("Service", null, List.of(relyingPartyInstance));
        var walletRelyingParty =
            new WalletRelyingParty("Entity", "123456789", false, List.of(walletRelyingPartyService));
        var partyId = UUID.randomUUID();
        when(walletRelyingPartyRepository.findByIdForUpdate(partyId))
            .thenReturn(Optional.of(walletRelyingParty));

        service.revokeRelyingParty(partyId);

        assertEquals(
            WalletRelyingPartyService.STATUS_REVOKED, walletRelyingPartyService.getStatus());
        assertFalse(walletRelyingPartyService.isActive());
        assertFalse(relyingPartyInstance.isActive());
        assertNotNull(walletRelyingParty.getRevokedAt());
        verify(walletRelyingPartyRepository).saveAndFlush(walletRelyingParty);
    }

    @Test
    @DisplayName("Should not save or call the certificate service when the party is already revoked")
    void shouldNotSaveOrCallCertificateServiceWhenThePartyIsAlreadyRevoked() {
        var walletRelyingParty = new WalletRelyingParty("Entity", "123456789", false, List.of());
        walletRelyingParty.revoke();
        var revokedAt = walletRelyingParty.getRevokedAt();
        var partyId = UUID.randomUUID();
        when(walletRelyingPartyRepository.findByIdForUpdate(partyId))
            .thenReturn(Optional.of(walletRelyingParty));

        service.revokeRelyingParty(partyId);

        assertEquals(revokedAt, walletRelyingParty.getRevokedAt());
        verify(walletRelyingPartyRepository, never()).saveAndFlush(any());
        verifyNoInteractions(certificateService);
    }

    @Test
    @DisplayName("Should not save when the service is already revoked")
    void shouldNotSaveWhenTheServiceIsAlreadyRevoked() {
        var walletRelyingPartyService = new WalletRelyingPartyService("Service", null, List.of());
        walletRelyingPartyService.revoke();
        var walletRelyingParty =
            new WalletRelyingParty("Entity", "123456789", false, List.of(walletRelyingPartyService));
        var serviceId = UUID.randomUUID();
        when(walletRelyingPartyRepository.findByServiceIdForUpdate(serviceId))
            .thenReturn(Optional.of(walletRelyingParty));
        when(walletRelyingPartyServiceRepository.findById(serviceId))
            .thenReturn(Optional.of(walletRelyingPartyService));

        service.revokeRelyingPartyService(serviceId);

        verify(walletRelyingPartyServiceRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Service activation and deactivation update TS5 lifecycle fields")
    void serviceStatusOperationsUpdateTs5Fields() {
        var walletRelyingPartyService =
            new WalletRelyingPartyService("Service", null, List.of());
        var walletRelyingParty =
            new WalletRelyingParty("Entity", "123456789", false, List.of(walletRelyingPartyService));
        var serviceId = UUID.randomUUID();
        when(walletRelyingPartyRepository.findByServiceIdForUpdate(serviceId))
            .thenReturn(Optional.of(walletRelyingParty));
        when(walletRelyingPartyServiceRepository.findById(serviceId))
            .thenReturn(Optional.of(walletRelyingPartyService));

        service.deactivateRelyingPartyService(serviceId);
        assertEquals(
            WalletRelyingPartyService.STATUS_SUSPENDED, walletRelyingPartyService.getStatus());

        service.activateRelyingPartyService(serviceId);
        assertEquals(
            WalletRelyingPartyService.STATUS_ACTIVE, walletRelyingPartyService.getStatus());
        assertNull(walletRelyingPartyService.getSuspendedAt());
        verify(walletRelyingPartyServiceRepository, times(2)).saveAndFlush(walletRelyingPartyService);
    }

}
