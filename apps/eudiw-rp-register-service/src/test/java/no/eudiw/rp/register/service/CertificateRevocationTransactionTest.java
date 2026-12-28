package no.eudiw.rp.register.service;

import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.certificates.AccessCertificate;
import no.eudiw.rp.register.domain.certificates.IssuerCertificate;
import no.eudiw.rp.register.domain.certificates.RelyingPartyCertificate;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;
import no.eudiw.rp.register.exception.BadRequestException;
import no.eudiw.rp.register.exception.ErrorResponseException;
import no.eudiw.rp.register.exception.NotFoundException;
import no.eudiw.rp.register.exception.RegisterServiceException;
import no.eudiw.rp.register.integrations.certificateservice.CertificateServiceClient;
import no.eudiw.rp.register.repository.AccessCertificateRepository;
import no.eudiw.rp.register.repository.IssuerCertificateRepository;
import no.eudiw.rp.register.repository.RelyingPartyInstanceRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyRepository;
import no.eudiw.rp.register.testdata.CertificatesGenerator;
import no.eudiw.rp.register.testdata.EntityGenerator;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("junit")
@DisplayName("Certificate issuance and revocation")
class CertificateRevocationTransactionTest {

    private static final String ISSUER_ENTITLEMENT = "urn:test:v2:issuer-certificate";

    @Autowired
    private RelyingPartyCertificateService service;

    @Autowired
    private WalletRelyingPartyRepository walletRelyingParties;

    @Autowired
    private RelyingPartyService relyingPartyService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private RelyingPartyInstanceRepository instances;

    @MockitoSpyBean
    private AccessCertificateRepository accessCertificates;

    @MockitoSpyBean
    private IssuerCertificateRepository issuerCertificates;

    @MockitoBean
    private CertificateServiceClient client;

    private RelyingPartyInstance relyingParty;
    private AccessCertificate accessCertificate;
    private IssuerCertificate issuerCertificate;

    @BeforeEach
    void setUp() {
        walletRelyingParties.deleteAll();
        var entitlement = new RelyingPartyEntitlement(ISSUER_ENTITLEMENT);
        relyingParty = EntityGenerator.generateRelyingPartyInstance("Trade name", List.of(entitlement), List.of());
        relyingParty.getWalletRelyingPartyService().setEntitlements(List.of(ISSUER_ENTITLEMENT));
        accessCertificate = new AccessCertificate(
            "access-ca", CertificatesGenerator.generateX509Certificate(), relyingParty);
        issuerCertificate = new IssuerCertificate(
            CertificatesGenerator.generateX509Certificate(), "issuer-ca", entitlement);
        relyingParty.setAccessCertificates(List.of(accessCertificate));
        entitlement.addIssuerCertificate(issuerCertificate);
        walletRelyingParties.saveAndFlush(new WalletRelyingParty(
            "Entity", "123456789", false, List.of(relyingParty.getWalletRelyingPartyService())));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Should persist revocation after the CA confirms the selected certificate")
    void shouldPersistRevocationAfterTheCaConfirmsTheSelectedCertificate(boolean issuer) {
        when(client.revokeCertificate(anyString(), anyInt(), anyString())).thenReturn(HttpStatus.NO_CONTENT);

        revoke(issuer);

        assertEquals(0, storedStatus(issuer));
        assertEquals(-1, storedStatus(!issuer));
        var certificate = issuer ? issuerCertificate : accessCertificate;
        verify(client).revokeCertificate(certificate.getSerialNo(), 0, certificate.getCaId());
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Should reject HTTP 200 from the CA without recording local revocation")
    void shouldRejectHttp200FromTheCaWithoutRecordingLocalRevocation(boolean issuer) {
        when(client.revokeCertificate(anyString(), anyInt(), anyString())).thenReturn(HttpStatus.OK);

        var exception = assertThrows(BadRequestException.class, () -> revoke(issuer));

        assertEquals("Error when in contact with CA", exception.getMessage());
        assertEquals(-1, storedStatus(issuer));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Should reject an already revoked certificate without contacting the CA or changing its status")
    void shouldRejectAnAlreadyRevokedCertificateWithoutContactingTheCaOrChangingItsStatus(boolean issuer) {
        if (issuer) {
            issuerCertificate.revoke(1);
            issuerCertificates.saveAndFlush(issuerCertificate);
        } else {
            accessCertificate.revoke(1);
            accessCertificates.saveAndFlush(accessCertificate);
        }

        var exception = assertThrows(RegisterServiceException.class, () -> revoke(issuer));

        assertEquals("Certificate has already been revoked", exception.getMessage());
        assertEquals(1, storedStatus(issuer));
        verifyNoInteractions(client);
    }

    @ParameterizedTest
    @DisplayName("Leave the certificate unrevoked locally when the CA rejects revocation")
    @ValueSource(booleans = {false, true})
    void caRejectionDoesNotRevokeLocally(boolean issuer) {
        when(client.revokeCertificate(anyString(), anyInt(), anyString()))
            .thenThrow(new ErrorResponseException("CA rejected request"));

        assertThrows(ErrorResponseException.class, () -> revoke(issuer));

        assertEquals(-1, storedStatus(issuer));
    }

    @ParameterizedTest
    @DisplayName("Leave the certificate unrevoked locally when the CA times out")
    @ValueSource(booleans = {false, true})
    void caTimeoutDoesNotRevokeLocally(boolean issuer) {
        when(client.revokeCertificate(anyString(), anyInt(), anyString()))
            .thenThrow(new ResourceAccessException("Read timed out"));

        assertThrows(ResourceAccessException.class, () -> revoke(issuer));

        assertEquals(-1, storedStatus(issuer));
    }

    @ParameterizedTest
    @DisplayName("Roll back local revocation when the database fails after CA confirmation")
    @ValueSource(booleans = {false, true})
    void databaseFailureRollsBackLocalRevocationAfterCaConfirmed(boolean issuer) {
        when(client.revokeCertificate(anyString(), anyInt(), anyString())).thenReturn(HttpStatus.NO_CONTENT);
        if (issuer) {
            doThrow(new DataIntegrityViolationException("Failed to store revocation"))
                .when(issuerCertificates).saveAndFlush(any(IssuerCertificate.class));
        } else {
            doThrow(new DataIntegrityViolationException("Failed to store revocation"))
                .when(accessCertificates).saveAndFlush(any(AccessCertificate.class));
        }

        assertThrows(DataIntegrityViolationException.class, () -> revoke(issuer));

        assertEquals(-1, storedStatus(issuer));
        var certificate = issuer ? issuerCertificate : accessCertificate;
        verify(client).revokeCertificate(certificate.getSerialNo(), 0, certificate.getCaId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Should wait for an individual certificate revocation before revoking the instance")
    void shouldWaitForAnIndividualCertificateRevocationBeforeRevokingTheInstance(boolean issuer) throws Exception {
        var caCalled = new CountDownLatch(1);
        var allowCaResponse = new CountDownLatch(1);
        var firstCall = new AtomicBoolean(true);
        when(client.revokeCertificate(anyString(), anyInt(), anyString())).thenAnswer(invocation -> {
            if (firstCall.getAndSet(false)) {
                caCalled.countDown();
                assertTrue(allowCaResponse.await(10, TimeUnit.SECONDS));
            }
            return HttpStatus.NO_CONTENT;
        });

        try (var executor = Executors.newFixedThreadPool(2)) {
            var individual = executor.submit(() -> revoke(issuer));
            try {
                assertTrue(caCalled.await(10, TimeUnit.SECONDS));
                var cascade = executor.submit(() -> relyingPartyService.revokeRelyingPartyInstance(relyingParty.getId()));
                assertThrows(TimeoutException.class, () -> cascade.get(500, TimeUnit.MILLISECONDS));

                allowCaResponse.countDown();
                individual.get(10, TimeUnit.SECONDS);
                cascade.get(10, TimeUnit.SECONDS);
            } finally {
                allowCaResponse.countDown();
            }
        }

        assertEquals(0, storedStatus(false));
        assertEquals(0, storedStatus(true));
        verify(client, times(2)).revokeCertificate(anyString(), anyInt(), anyString());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(CertificateIssuance.class)
    @DisplayName("Should wait for certificate issuance before revoking the instance and the new certificate")
    void shouldWaitForCertificateIssuanceBeforeRevokingTheInstanceAndTheNewCertificate(
        CertificateIssuance issuance
    ) throws Exception {
        var csr = CertificatesGenerator.generatePKCS10Csr();
        when(client.requestCertificate(
            eq(csr), eq("123456789"), eq("Entity"), eq("Trade name"), anyString(), nullable(String.class)))
            .thenReturn(CertificatesGenerator.generateX509Certificate());
        when(client.revokeCertificate(anyString(), anyInt(), anyString())).thenReturn(HttpStatus.NO_CONTENT);
        var issued = new CountDownLatch(1);
        var allowCommit = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var issuanceResult = executor.submit(() -> transaction().execute(status -> {
                var certificate = issuance.request(service, relyingParty.getId(), csr);
                issued.countDown();
                await(allowCommit);

                return certificate;
            }));
            try {
                assertTrue(issued.await(10, TimeUnit.SECONDS));
                var revocationStarted = new CountDownLatch(1);
                var revocation = executor.submit(() -> {
                    revocationStarted.countDown();
                    relyingPartyService.revokeRelyingPartyInstance(relyingParty.getId());
                });
                assertTrue(revocationStarted.await(10, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> revocation.get(500, TimeUnit.MILLISECONDS));

                allowCommit.countDown();
                var certificate = issuanceResult.get(10, TimeUnit.SECONDS);
                revocation.get(10, TimeUnit.SECONDS);

                var storedCertificates = Stream.concat(
                    accessCertificates.findAll().stream(), issuerCertificates.findAll().stream()).toList();
                assertEquals(3, storedCertificates.size());
                assertTrue(storedCertificates.stream().anyMatch(stored -> stored.getId().equals(certificate.getId())));
                assertTrue(storedCertificates.stream().allMatch(RelyingPartyCertificate::isRevoked));
                verify(client).revokeCertificate(certificate.getSerialNo(), 0, certificate.getCaId());
            } finally {
                allowCommit.countDown();
            }
        }

        assertFalse(instances.findById(relyingParty.getId()).orElseThrow().isActive());
        verify(client).requestCertificate(
            eq(csr), eq("123456789"), eq("Entity"), eq("Trade name"), anyString(), nullable(String.class));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(CertificateIssuance.class)
    @DisplayName("Should wait for instance revocation and reject certificate issuance without requesting or storing a new certificate")
    void shouldWaitForInstanceRevocationAndRejectCertificateIssuanceWithoutRequestingOrStoringANewCertificate(
        CertificateIssuance issuance
    ) throws Exception {
        var csr = CertificatesGenerator.generatePKCS10Csr();
        when(client.requestCertificate(
            eq(csr), eq("123456789"), eq("Entity"), eq("Trade name"), anyString(), nullable(String.class)))
            .thenReturn(CertificatesGenerator.generateX509Certificate());
        when(client.revokeCertificate(anyString(), anyInt(), anyString())).thenReturn(HttpStatus.NO_CONTENT);
        long accessCertificateCount = accessCertificates.count();
        long issuerCertificateCount = issuerCertificates.count();
        var revoked = new CountDownLatch(1);
        var allowCommit = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var revocation = executor.submit(() -> transaction().executeWithoutResult(status -> {
                relyingPartyService.revokeRelyingPartyInstance(relyingParty.getId());
                revoked.countDown();
                await(allowCommit);
            }));
            try {
                assertTrue(revoked.await(10, TimeUnit.SECONDS));
                var issuanceStarted = new CountDownLatch(1);
                var issuanceResult = executor.submit(() -> {
                    issuanceStarted.countDown();
                    assertThrows(NotFoundException.class, () -> issuance.request(service, relyingParty.getId(), csr));
                });
                assertTrue(issuanceStarted.await(10, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> issuanceResult.get(500, TimeUnit.MILLISECONDS));

                allowCommit.countDown();
                revocation.get(10, TimeUnit.SECONDS);
                issuanceResult.get(10, TimeUnit.SECONDS);
            } finally {
                allowCommit.countDown();
            }
        }

        assertEquals(accessCertificateCount, accessCertificates.count());
        assertEquals(issuerCertificateCount, issuerCertificates.count());
        assertEquals(0, storedStatus(false));
        assertEquals(0, storedStatus(true));
        assertFalse(instances.findById(relyingParty.getId()).orElseThrow().isActive());
        verify(client, never()).requestCertificate(any(), any(), any(), any(), any(), any());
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

    private enum CertificateIssuance {
        ACCESS_CERTIFICATE("Access certificate") {
            @Override
            RelyingPartyCertificate request(RelyingPartyCertificateService service, UUID instanceId,
                PKCS10CertificationRequest csr) {
                return service.requestAccessCertificateForRelyingParty(instanceId, csr);
            }
        },
        ISSUER_CERTIFICATE("Issuer certificate") {
            @Override
            RelyingPartyCertificate request(RelyingPartyCertificateService service, UUID instanceId,
                PKCS10CertificationRequest csr) {
                return service.requestIssuerCertificate(instanceId, csr, ISSUER_ENTITLEMENT);
            }
        };

        private final String label;

        CertificateIssuance(String label) {
            this.label = label;
        }

        abstract RelyingPartyCertificate request(RelyingPartyCertificateService service, UUID instanceId,
            PKCS10CertificationRequest csr);

        @Override
        public String toString() {
            return label;
        }
    }

    private void revoke(boolean issuer) {
        if (issuer) {
            service.revokeIssuerCertificate(issuerCertificate.getId(), relyingParty.getId());
        } else {
            service.revokeAccessCertificate(accessCertificate.getId(), relyingParty.getId());
        }
    }

    private int storedStatus(boolean issuer) {
        if (issuer) {
            return issuerCertificates.findById(issuerCertificate.getId()).orElseThrow().getRevocationStatus();
        }
        return accessCertificates.findById(accessCertificate.getId()).orElseThrow().getRevocationStatus();
    }
}
