package no.eudiw.rp.register.service;

import no.eudiw.rp.register.api.v2.V2ApiService;
import no.eudiw.rp.register.api.v2.endpoints.entities.CreateInstanceRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyInstanceRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.RelyingPartyServiceInformationRequest;
import no.eudiw.rp.register.api.v2.resource.MultiLangStringResource;
import no.eudiw.rp.register.domain.Entitlement;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;
import no.eudiw.rp.register.exception.BadRequestException;
import no.eudiw.rp.register.exception.NotFoundException;
import no.eudiw.rp.register.repository.EntitlementRepository;
import no.eudiw.rp.register.repository.RelyingPartyInstanceRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyServiceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("junit")
class RegistrationStatusConcurrencyTest {

    private static final String ENTITLEMENT = "urn:test:concurrent-activation";

    @Autowired
    private RelyingPartyService relyingPartyService;

    @Autowired
    private V2ApiService v2ApiService;

    @Autowired
    private WalletRelyingPartyRepository partyRepository;

    @Autowired
    private WalletRelyingPartyServiceRepository serviceRepository;

    @Autowired
    private RelyingPartyInstanceRepository instanceRepository;

    @Autowired
    private EntitlementRepository entitlementRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void setUp() {
        partyRepository.deleteAll();
        entitlementRepository.findByEntitlement(ENTITLEMENT).ifPresent(entitlementRepository::delete);
        entitlementRepository.saveAndFlush(new Entitlement(ENTITLEMENT, true, "Test", "test-ca"));
    }

    @Test
    void setupPreservesSeededEntitlements() {
        assertTrue(entitlementRepository.existsByEntitlementAndActive(
            "https://uri.etsi.org/19475/Entitlement/QEAA_Provider", true));
    }

    @ParameterizedTest
    @EnumSource(HierarchyWrite.class)
    @DisplayName("Should reject a child write after an ancestor status change")
    void shouldRejectAChildWriteAfterAnAncestorStatusChange(HierarchyWrite write) throws Exception {
        Registration registration = createRegistration();
        var revoked = new CountDownLatch(1);
        var allowCommit = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<?> revocation = executor.submit(() -> transaction().executeWithoutResult(status -> {
                revokeAncestor(registration);
                revoked.countDown();
                await(allowCommit);
            }));
            try {
                assertTrue(revoked.await(10, TimeUnit.SECONDS));
                var writeStarted = new CountDownLatch(1);
                Future<?> childWrite = executor.submit(() -> {
                    writeStarted.countDown();
                    if (write == HierarchyWrite.SERVICE_INSTANCE_CREATION) {
                        assertThrows(NotFoundException.class, () -> writeChild(registration, write));
                    } else {
                        assertThrows(BadRequestException.class, () -> writeChild(registration, write));
                    }
                });
                assertTrue(writeStarted.await(10, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> childWrite.get(500, TimeUnit.MILLISECONDS));

                allowCommit.countDown();
                revocation.get(10, TimeUnit.SECONDS);
                childWrite.get(10, TimeUnit.SECONDS);
            } finally {
                allowCommit.countDown();
            }
        }

        assertChildrenAfterRevocation(registration);
        assertEquals(1, serviceRepository.count());
    }

    @ParameterizedTest
    @EnumSource(HierarchyWrite.class)
    @DisplayName("Should serialize an ancestor status change after a child write")
    void shouldSerializeAnAncestorStatusChangeAfterAChildWrite(HierarchyWrite write) throws Exception {
        Registration registration = createRegistration();
        var childWriteCommitted = new CountDownLatch(1);
        var allowCommit = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<?> childWrite = executor.submit(() -> transaction().executeWithoutResult(status -> {
                writeChild(registration, write);
                childWriteCommitted.countDown();
                await(allowCommit);
            }));
            try {
                assertTrue(childWriteCommitted.await(10, TimeUnit.SECONDS));
                var revocationStarted = new CountDownLatch(1);
                Future<?> revocation = executor.submit(() -> {
                    revocationStarted.countDown();
                    revokeAncestor(registration);
                });
                assertTrue(revocationStarted.await(10, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> revocation.get(500, TimeUnit.MILLISECONDS));

                allowCommit.countDown();
                childWrite.get(10, TimeUnit.SECONDS);
                revocation.get(10, TimeUnit.SECONDS);
            } finally {
                allowCommit.countDown();
            }
        }

        assertChildrenAfterRevocation(registration);
        assertEquals(write == HierarchyWrite.INSTANCE_CREATION ? 2 : 1, serviceRepository.count());
    }

    @Test
    @DisplayName("Should reject an instance update after a concurrent party revocation")
    void shouldRejectAnInstanceUpdateAfterAConcurrentPartyRevocation() throws Exception {
        Registration registration = createRegistration();
        var revoked = new CountDownLatch(1);
        var allowCommit = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<?> revocation = executor.submit(() -> transaction().executeWithoutResult(status -> {
                relyingPartyService.revokeRelyingParty(registration.partyId());
                revoked.countDown();
                await(allowCommit);
            }));
            try {
                assertTrue(revoked.await(10, TimeUnit.SECONDS));
                var updateStarted = new CountDownLatch(1);
                Future<?> update = executor.submit(() -> {
                    updateStarted.countDown();
                    assertThrows(BadRequestException.class, () -> v2ApiService.updateRelyingPartyInstance(
                        registration.instanceId(), new RelyingPartyInstanceRequest(List.of(), List.of())));
                });
                assertTrue(updateStarted.await(10, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> update.get(500, TimeUnit.MILLISECONDS));

                allowCommit.countDown();
                revocation.get(10, TimeUnit.SECONDS);
                update.get(10, TimeUnit.SECONDS);
            } finally {
                allowCommit.countDown();
            }
        }

        assertFalse(instanceRepository.findById(registration.instanceId()).orElseThrow().isActive());
    }

    private Registration createRegistration() {
        var instance = new RelyingPartyInstance(List.of(), List.of(), List.of());
        var service = new WalletRelyingPartyService("Service", null, List.of(instance));
        service.setEntitlements(List.of(ENTITLEMENT));
        var party = new WalletRelyingParty("Party", "123456789", false, List.of(service));
        partyRepository.saveAndFlush(party);
        return new Registration(party.getId(), service.getId(), instance.getId(), party.getOrgno());
    }

    private void writeChild(Registration registration, HierarchyWrite write) {
        switch (write) {
            case SERVICE_UPDATE -> v2ApiService.updateRelyingPartyServiceInformation(
                registration.serviceId(), new RelyingPartyServiceInformationRequest(
                    "Service", null, List.of(new MultiLangStringResource("nb", "Beskrivelse")),
                    "https://example.com/support", null, null));
            case SERVICE_INSTANCE_CREATION -> v2ApiService.createRelyingPartyInstance(
                registration.serviceId(), new RelyingPartyInstanceRequest(List.of(), List.of()));
            case INSTANCE_CREATION -> v2ApiService.createInstance(new CreateInstanceRequest(
                registration.orgno(), "New service", List.of(new CreateInstanceRequest.EntitlementRequest(ENTITLEMENT))));
        }
    }

    private void revokeAncestor(Registration registration) {
        relyingPartyService.revokeRelyingParty(registration.partyId());
    }

    private void assertChildrenAfterRevocation(Registration registration) {
        var party = partyRepository.findById(registration.partyId()).orElseThrow();
        assertNotNull(party.getRevokedAt());
        assertFalse(instanceRepository.findById(registration.instanceId()).orElseThrow().isActive());
        assertFalse(serviceRepository.findById(registration.serviceId()).orElseThrow().isActive());
    }

    private TransactionTemplate transaction() {
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return transaction;
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting to commit");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }

    private record Registration(UUID partyId, UUID serviceId, UUID instanceId, String orgno) { }

    private enum HierarchyWrite {
        SERVICE_UPDATE,
        SERVICE_INSTANCE_CREATION,
        INSTANCE_CREATION
    }
}
