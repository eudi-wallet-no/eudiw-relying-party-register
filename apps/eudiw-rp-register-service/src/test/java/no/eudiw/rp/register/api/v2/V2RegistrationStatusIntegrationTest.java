package no.eudiw.rp.register.api.v2;

import no.eudiw.rp.register.api.v2.endpoints.entities.AccessCertificateRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.IssuerCertificateRequest;
import no.eudiw.rp.register.domain.Entitlement;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.certificates.AccessCertificate;
import no.eudiw.rp.register.domain.certificates.IssuerCertificate;
import no.eudiw.rp.register.domain.certificates.PKCS10CertificationRequestConverter;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;
import no.eudiw.rp.register.repository.AccessCertificateRepository;
import no.eudiw.rp.register.repository.IssuerCertificateRepository;
import no.eudiw.rp.register.service.RelyingPartyCertificateService;
import no.eudiw.rp.register.testdata.CertificatesGenerator;
import no.eudiw.rp.register.testdata.TestDataGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("junit")
@DisplayName("Registration status")
class V2RegistrationStatusIntegrationTest extends V2ApiIntegrationTestSupport {

    @Autowired
    private AccessCertificateRepository accessCertificateRepository;

    @Autowired
    private IssuerCertificateRepository issuerCertificateRepository;

    @Autowired
    private RelyingPartyCertificateService relyingPartyCertificateService;

    @BeforeEach
    void stubCertificateRevocation() {
        when(certificateServiceClient.revokeCertificate(anyString(), anyInt(), anyString()))
            .thenReturn(HttpStatus.NO_CONTENT);
    }

    @Override
    protected void clearRegistrationData() {
        accessCertificateRepository.deleteAll();
        issuerCertificateRepository.deleteAll();
        super.clearRegistrationData();
    }

    @Nested
    @DisplayName("Suspend a service")
    class SuspendService {

        @ParameterizedTest
        @CsvSource({
            "deactivate, Service suspension is not supported yet",
            "activate, Service activation is not supported yet"
        })
        @DisplayName("Should reject suspension and activation of a service as not supported")
        void shouldRejectServiceSuspensionAndActivationAsNotSupported(String operation, String errorDescription)
            throws Exception {
            DomainRegistration registration = createDomainRegistration();
            UUID serviceId = registration.walletRelyingPartyService().getId();

            mockMvc.perform(patch("/v2/services/%s/%s".formatted(serviceId, operation)).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.error").value("server_error"))
                .andExpect(jsonPath("$.error_description").value(errorDescription));

            var service = relyingPartyServiceRepository.findById(serviceId).orElseThrow();
            assertEquals(WalletRelyingPartyService.STATUS_ACTIVE, service.getStatus());
            assertNull(service.getSuspendedAt());
            verifyNoInteractions(certificateServiceClient);
        }
    }

    @Nested
    @DisplayName("Revoke a registration")
    class RevokeRegistration {

        @Test
        @DisplayName("Should revoke a party and its services, instances and certificates")
        void shouldRevokeAPartyAndItsServicesInstancesAndCertificates() throws Exception {
            DomainRegistration registration = createDomainRegistration();
            UUID partyId = registration.walletRelyingParty().getId();
            String path = "/v2/relying-parties/%s".formatted(partyId);

            changeRegistrationStatus(path + "/revoke");
            var party = relyingPartyRepository.findById(partyId).orElseThrow();
            assertEquals(LocalDate.now(ZoneOffset.UTC), party.getRevokedAt());
            assertRegistrationStatus(registration, false, false, false, false, false, false);
            assertEquals(0, accessCertificateRepository.findById(registration.accessCertificate().getId())
                .orElseThrow().getRevocationStatus());
            assertEquals(0, issuerCertificateRepository.findById(registration.issuerCertificate().getId())
                .orElseThrow().getRevocationStatus());

            changeRegistrationStatus(path + "/revoke");
            verify(certificateServiceClient, times(2)).revokeCertificate(anyString(), anyInt(), anyString());
            assertEquals(party.getRevokedAt(), relyingPartyRepository.findById(partyId).orElseThrow().getRevokedAt());
            mockMvc.perform(get(path).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revokedAt").value(party.getRevokedAt().toString()))
                .andExpect(jsonPath("$.active").doesNotExist());
            mockMvc.perform(patch(path + "/activate").header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isNotFound());
            mockMvc.perform(patch(path + "/deactivate").header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isNotFound());
        }

        @ParameterizedTest
        @EnumSource(RegistrationLevel.class)
        @DisplayName("Should revoke remaining certificates and preserve previously revoked certificates")
        void shouldRevokeRemainingCertificatesAndPreservePreviouslyRevokedCertificates(RegistrationLevel level) throws Exception {
            DomainRegistration registration = createDomainRegistration();
            registration.issuerCertificate().revoke(1);
            issuerCertificateRepository.saveAndFlush(registration.issuerCertificate());
            String path = switch (level) {
                case WALLET_RELYING_PARTY -> "/v2/relying-parties/%s/revoke".formatted(registration.walletRelyingParty().getId());
                case WALLET_RELYING_PARTY_SERVICE -> "/v2/services/%s/revoke".formatted(registration.walletRelyingPartyService().getId());
                case RELYING_PARTY_INSTANCE -> "/v2/instances/%s/revoke".formatted(registration.relyingPartyInstance().getId());
            };

            changeRegistrationStatus(path);

            assertEquals(0, relyingPartyCertificateService.getCertificate(
                registration.accessCertificate().getId(), registration.relyingPartyInstance().getId()).getRevocationStatus());
            assertEquals(1, relyingPartyCertificateService.getIssuerCertificate(
                registration.issuerCertificate().getId(), registration.relyingPartyInstance().getId()).getRevocationStatus());
            verify(certificateServiceClient).revokeCertificate(anyString(), anyInt(), anyString());
        }

        @ParameterizedTest
        @EnumSource(RegistrationLevel.class)
        @DisplayName("Should revoke only the selected hierarchy")
        void shouldRevokeOnlyTheSelectedHierarchy(RegistrationLevel level) throws Exception {
            DomainRegistration registration = createDomainRegistration();
            String path = switch (level) {
                case WALLET_RELYING_PARTY -> "/v2/relying-parties/%s/revoke".formatted(registration.walletRelyingParty().getId());
                case WALLET_RELYING_PARTY_SERVICE -> "/v2/services/%s/revoke".formatted(registration.walletRelyingPartyService().getId());
                case RELYING_PARTY_INSTANCE -> "/v2/instances/%s/revoke".formatted(registration.relyingPartyInstance().getId());
            };

            changeRegistrationStatus(path);

            assertRegistrationStatus(registration,
                level != RegistrationLevel.WALLET_RELYING_PARTY,
                level == RegistrationLevel.RELYING_PARTY_INSTANCE,
                false,
                level == RegistrationLevel.RELYING_PARTY_INSTANCE,
                level != RegistrationLevel.WALLET_RELYING_PARTY,
                level != RegistrationLevel.WALLET_RELYING_PARTY);
        }

        @Test
        @DisplayName("Should revoke a suspended service and its instances and certificates")
        void shouldRevokeASuspendedServiceAndItsInstancesAndCertificates() throws Exception {
            DomainRegistration registration = createDomainRegistration();
            UUID serviceId = registration.walletRelyingPartyService().getId();
            suspendService(serviceId);

            changeRegistrationStatus("/v2/services/%s/revoke".formatted(serviceId));

            var revokedService = relyingPartyServiceRepository.findById(serviceId).orElseThrow();
            assertEquals(WalletRelyingPartyService.STATUS_REVOKED, revokedService.getStatus());
            assertEquals(LocalDate.now(ZoneOffset.UTC), revokedService.getRevokedAt());
            assertRegistrationStatus(registration, true, false, false, false, true, true);
            assertEquals(0, accessCertificateRepository.findById(registration.accessCertificate().getId())
                .orElseThrow().getRevocationStatus());
            assertEquals(0, issuerCertificateRepository.findById(registration.issuerCertificate().getId())
                .orElseThrow().getRevocationStatus());
            verify(certificateServiceClient, times(2)).revokeCertificate(anyString(), anyInt(), anyString());
        }

        @ParameterizedTest
        @ValueSource(strings = {"/v2/relying-parties/%s/revoke", "/v2/services/%s/revoke", "/v2/instances/%s/revoke"})
        @DisplayName("Should require an API key to revoke a registration")
        void shouldRequireAnApiKeyToRevokeARegistration(String path) throws Exception {
            mockMvc.perform(patch(path.formatted(UUID.randomUUID())))
                .andExpect(status().isUnauthorized());

            verifyNoInteractions(certificateServiceClient);
        }
    }

    @Nested
    @DisplayName("Read registration status")
    class ReadRegistrationStatus {

        @ParameterizedTest
        @ValueSource(strings = {"active", "suspended", "revoked"})
        @DisplayName("Should use service status for registration operations")
        void shouldUseServiceStatusForRegistrationOperations(String serviceStatus) throws Exception {
            DomainRegistration registration = createDomainRegistration();
            UUID serviceId = registration.walletRelyingPartyService().getId();
            UUID instanceId = registration.relyingPartyInstance().getId();
            String issuerUrl = "https://issuer.example/" + serviceId;
            jdbcTemplate.update("""
                UPDATE wallet_relying_party_service_entitlement SET credential_issuer_url = ?
                WHERE wallet_relying_party_service_id = ? AND entitlement = ?
                """, issuerUrl, serviceId.toString(), registration.entitlement().getEntitlement());
            boolean active = serviceStatus.equals("active");
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            jdbcTemplate.update("""
                UPDATE wallet_relying_party_service SET status = ?, suspended_at = ?, revoked_at = ?
                WHERE id = ?
                """, serviceStatus, serviceStatus.equals("suspended") ? today : null,
                serviceStatus.equals("revoked") ? today : null, serviceId.toString());

            mockMvc.perform(get("/v2/services/{id}", serviceId).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(serviceStatus))
                .andExpect(jsonPath("$.active").doesNotExist());
            mockMvc.perform(get("/v2/registrations/{id}", instanceId).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.relyingPartyService.status").value(serviceStatus))
                .andExpect(jsonPath("$.relyingPartyService.active").doesNotExist());
            assertEquals(active, relyingPartyServiceRepository.findActiveById(serviceId).isPresent());
            assertEquals(active, relyingPartyInstanceRepository.findActiveRegistrationById(instanceId).isPresent());
            assertEquals(active, relyingPartyInstanceRepository.findActiveCredentialIssuerUrls().contains(issuerUrl));
            mockMvc.perform(get("/v2/instances").param("serviceId", serviceId.toString())
                    .header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isOk())
                .andExpect(active ? jsonPath("$.content").isNotEmpty() : jsonPath("$.content").isEmpty());

            if (!active) {
                assertTrue(isRelyingPartyInstanceActive(registration));
                assertCertificateRequestsRejected(registration);
                mockMvc.perform(post("/v2/services/{id}/instances", serviceId)
                        .header(API_KEY_HEADER, API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"relyingPartyEntitlements\":[]}"))
                    .andExpect(status().isNotFound());
            }
        }

        @Test
        @DisplayName("Should expose the revocation date of the instance instead of the active field")
        void shouldExposeTheRevocationDateOfTheInstanceInsteadOfTheActiveField() throws Exception {
            DomainRegistration registration = createDomainRegistration();
            UUID instanceId = registration.relyingPartyInstance().getId();
            LocalDate today = LocalDate.now(ZoneOffset.UTC);

            mockMvc.perform(get("/v2/instances/{id}", instanceId).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revokedAt").doesNotExist())
                .andExpect(jsonPath("$.active").doesNotExist());

            changeRegistrationStatus("/v2/instances/%s/revoke".formatted(instanceId));

            mockMvc.perform(get("/v2/instances/{id}", instanceId).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revokedAt").value(today.toString()))
                .andExpect(jsonPath("$.active").doesNotExist());
            mockMvc.perform(get("/v2/registrations/{id}", instanceId).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revokedAt").value(today.toString()))
                .andExpect(jsonPath("$.active").doesNotExist());
        }
    }

    @Nested
    @DisplayName("Delete a registration")
    class DeleteRegistration {

        @ParameterizedTest
        @EnumSource(RegistrationLevel.class)
        @DisplayName("Should not offer physical deletion of a registration")
        void v2DoesNotOfferPhysicalDeletion(RegistrationLevel level) throws Exception {
            DomainRegistration registration = createDomainRegistration();
            String path = switch (level) {
                case WALLET_RELYING_PARTY -> "/v2/relying-parties/%s".formatted(registration.walletRelyingParty().getId());
                case WALLET_RELYING_PARTY_SERVICE -> "/v2/services/%s".formatted(registration.walletRelyingPartyService().getId());
                case RELYING_PARTY_INSTANCE -> "/v2/instances/%s".formatted(registration.relyingPartyInstance().getId());
            };

            mockMvc.perform(delete(path).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isMethodNotAllowed());

            assertTrue(isWalletRelyingPartyActive(registration));
            assertTrue(isWalletRelyingPartyServiceActive(registration));
            assertTrue(isRelyingPartyInstanceActive(registration));
            assertTrue(accessCertificateRepository.existsById(registration.accessCertificate().getId()));
            assertTrue(issuerCertificateRepository.existsById(registration.issuerCertificate().getId()));
        }
    }

    @Nested
    @DisplayName("Issue certificates")
    class IssueCertificates {

        @ParameterizedTest
        @EnumSource(RegistrationLevel.class)
        @DisplayName("Should reject certificate issuance when any registration level is inactive")
        void rejectsCertificateIssuanceWhenAnyRegistrationLevelIsInactive(RegistrationLevel level) throws Exception {
            DomainRegistration registration = createDomainRegistration();
            switch (level) {
                case WALLET_RELYING_PARTY -> changeRegistrationStatus(
                    "/v2/relying-parties/%s/revoke".formatted(registration.walletRelyingParty().getId()));
                case WALLET_RELYING_PARTY_SERVICE -> suspendService(registration.walletRelyingPartyService().getId());
                case RELYING_PARTY_INSTANCE -> changeRegistrationStatus(
                    "/v2/instances/%s/revoke".formatted(registration.relyingPartyInstance().getId()));
            }

            clearInvocations(certificateServiceClient);
            assertCertificateRequestsRejected(registration);
        }

        @Test
        @DisplayName("Should allow retry after a certificate authority failure")
        void shouldAllowRetryAfterACertificateAuthorityFailure() throws Exception {
            DomainRegistration registration = createDomainRegistration();
            String path = "/v2/instances/%s/revoke".formatted(registration.relyingPartyInstance().getId());
            when(certificateServiceClient.revokeCertificate(anyString(), anyInt(), anyString()))
                .thenReturn(HttpStatus.NO_CONTENT, HttpStatus.INTERNAL_SERVER_ERROR, HttpStatus.NO_CONTENT, HttpStatus.NO_CONTENT);

            mockMvc.perform(patch(path).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error_description")
                    .value("Revocation failed. Some certificates may already be revoked. Retry the same revocation."));

            assertTrue(isRelyingPartyInstanceActive(registration));
            assertEquals(-1, accessCertificateRepository.findById(registration.accessCertificate().getId())
                .orElseThrow().getRevocationStatus());
            assertEquals(-1, issuerCertificateRepository.findById(registration.issuerCertificate().getId())
                .orElseThrow().getRevocationStatus());

            changeRegistrationStatus(path);

            assertFalse(isRelyingPartyInstanceActive(registration));
            assertEquals(0, accessCertificateRepository.findById(registration.accessCertificate().getId())
                .orElseThrow().getRevocationStatus());
            assertEquals(0, issuerCertificateRepository.findById(registration.issuerCertificate().getId())
                .orElseThrow().getRevocationStatus());
            verify(certificateServiceClient, times(4)).revokeCertificate(anyString(), anyInt(), anyString());
        }
    }

    @Nested
    @DisplayName("Read and revoke certificates")
    class ReadAndRevokeCertificates {

        @Test
        @DisplayName("Should read and revoke both certificate types through V2 when the entire hierarchy is inactive")
        void shouldReadAndRevokeCertificatesThroughV2ForInactiveRegistration() throws Exception {
            DomainRegistration registration = createDomainRegistration();
            suspendService(registration.walletRelyingPartyService().getId());
            assertRegistrationStatus(registration, true, false, true, true, true, true);

            for (String certificateType : List.of("access", "issuer")) {
                UUID certificateId = certificateType.equals("access")
                    ? registration.accessCertificate().getId() : registration.issuerCertificate().getId();
                String certificatesPath = "/v2/instances/%s/certificates/%s".formatted(
                    registration.relyingPartyInstance().getId(), certificateType);
                String certificatePath = certificatesPath + "/" + certificateId;

                mockMvc.perform(get(certificatesPath).header(API_KEY_HEADER, API_KEY))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.certificates[0].id").value(certificateId.toString()));
                mockMvc.perform(get(certificatePath).header(API_KEY_HEADER, API_KEY))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(certificateId.toString()))
                    .andExpect(jsonPath("$.revocation_status").value(-1));

                mockMvc.perform(patch(certificatePath + "/revoke").header(API_KEY_HEADER, API_KEY))
                    .andExpect(status().isNoContent());

                mockMvc.perform(get(certificatePath).header(API_KEY_HEADER, API_KEY))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.revocation_status").value(0));
            }

            assertEquals(0, accessCertificateRepository.findById(registration.accessCertificate().getId())
                .orElseThrow().getRevocationStatus());
            assertEquals(0, issuerCertificateRepository.findById(registration.issuerCertificate().getId())
                .orElseThrow().getRevocationStatus());
            verify(certificateServiceClient, times(2)).revokeCertificate(anyString(), anyInt(), anyString());
        }

        @ParameterizedTest
        @ValueSource(strings = {"access", "issuer"})
        @DisplayName("Should restrict V2 certificate reads and revocation to the owning instance")
        void shouldRestrictV2CertificateReadsAndRevocationToOwningInstance(String certificateType) throws Exception {
            DomainRegistration owner = createDomainRegistration();
            DomainRegistration other = createDomainRegistration();
            UUID certificateId = certificateType.equals("access")
                ? owner.accessCertificate().getId() : owner.issuerCertificate().getId();
            UUID otherCertificateId = certificateType.equals("access")
                ? other.accessCertificate().getId() : other.issuerCertificate().getId();
            String ownerCertificatesPath = "/v2/instances/%s/certificates/%s".formatted(
                owner.relyingPartyInstance().getId(), certificateType);
            String otherCertificatesPath = "/v2/instances/%s/certificates/%s".formatted(
                other.relyingPartyInstance().getId(), certificateType);

            mockMvc.perform(get(ownerCertificatesPath).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.certificates.length()").value(1))
                .andExpect(jsonPath("$.certificates[0].id").value(certificateId.toString()));
            mockMvc.perform(get(otherCertificatesPath).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.certificates.length()").value(1))
                .andExpect(jsonPath("$.certificates[0].id").value(otherCertificateId.toString()));
            mockMvc.perform(get(otherCertificatesPath + "/" + certificateId).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isNotFound());
            mockMvc.perform(patch(otherCertificatesPath + "/" + certificateId + "/revoke")
                    .header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isNotFound());

            mockMvc.perform(get(ownerCertificatesPath + "/" + certificateId).header(API_KEY_HEADER, API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(certificateId.toString()))
                .andExpect(jsonPath("$.revocation_status").value(-1));
            verifyNoInteractions(certificateServiceClient);
        }
    }

    @Nested
    @DisplayName("Reject writes under an inactive registration")
    class RejectWritesUnderInactiveRegistration {

        @Test
        @DisplayName("Should reject updates to revoked registration data")
        void shouldRejectUpdatesToRevokedRegistrationData() throws Exception {
            Registration registration = createRegistration();
            request(patch(registration.relyingPartyPath() + "/revoke")).andExpect(status().isNoContent());
            JsonNode partyBefore = read(get(registration.relyingPartyPath()));
            JsonNode serviceBefore = read(get(registration.relyingPartyServicePath()));
            JsonNode instanceBefore = read(get(registration.relyingPartyInstancePath()));

            request(put(registration.relyingPartyPath()), RELYING_PARTY).andExpect(status().isBadRequest());
            request(patch(registration.informationPath()), "{\"tradeName\":\"Changed\",\"country\":\"NO\"}")
                .andExpect(status().isBadRequest());
            request(put(registration.relyingPartyServicePath()), RELYING_PARTY_SERVICE).andExpect(status().isBadRequest());
            request(patch(registration.relyingPartyServicePath()),
                "{\"serviceTradeName\":\"Changed\",\"srvDescription\":[{\"lang\":\"en\",\"content\":\"Service\"}],\"supportURI\":\"https://example.test\"}")
                .andExpect(status().isBadRequest());
            request(patch(registration.relyingPartyServicePath() + "/entitlements"), "{\"entitlements\":[]}")
                .andExpect(status().isBadRequest());
            request(patch(registration.relyingPartyServicePath() + "/credential-issuer-urls"), "[]")
                .andExpect(status().isBadRequest());
            request(put(registration.relyingPartyInstancePath()), RELYING_PARTY_INSTANCE).andExpect(status().isBadRequest());
            request(patch(registration.relyingPartyInstancePath() + "/entitlements"), "{\"relyingPartyEntitlements\":[]}")
                .andExpect(status().isBadRequest());

            assertEquals(partyBefore, read(get(registration.relyingPartyPath())));
            assertEquals(serviceBefore, read(get(registration.relyingPartyServicePath())));
            assertEquals(instanceBefore, read(get(registration.relyingPartyInstancePath())));
        }

        @ParameterizedTest
        @ValueSource(strings = {"party", "service"})
        @DisplayName("Should reject edits to descendants of a revoked party or service")
        void shouldRejectEditsToDescendantsOfARevokedPartyOrService(String owner) throws Exception {
            Registration registration = createRegistration();
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                if (owner.equals("party")) {
                    relyingPartyRepository.findById(UUID.fromString(registration.relyingPartyId())).orElseThrow().revoke();
                } else {
                    relyingPartyServiceRepository.findById(UUID.fromString(registration.relyingPartyServiceId()))
                        .orElseThrow().revoke();
                }
            });
            JsonNode serviceBefore = read(get(registration.relyingPartyServicePath()));
            JsonNode instanceBefore = read(get(registration.relyingPartyInstancePath()));

            request(put(registration.relyingPartyServicePath()), RELYING_PARTY_SERVICE).andExpect(status().isBadRequest());
            request(patch(registration.relyingPartyServicePath()),
                "{\"serviceTradeName\":\"Changed\",\"srvDescription\":[{\"lang\":\"en\",\"content\":\"Service\"}],\"supportURI\":\"https://example.test\"}")
                .andExpect(status().isBadRequest());
            request(patch(registration.relyingPartyServicePath() + "/entitlements"), "{\"entitlements\":[]}")
                .andExpect(status().isBadRequest());
            request(patch(registration.relyingPartyServicePath() + "/credential-issuer-urls"), "[]")
                .andExpect(status().isBadRequest());
            request(put(registration.relyingPartyInstancePath()), RELYING_PARTY_INSTANCE).andExpect(status().isBadRequest());
            request(patch(registration.relyingPartyInstancePath() + "/entitlements"), "{\"relyingPartyEntitlements\":[]}")
                .andExpect(status().isBadRequest());

            assertEquals(serviceBefore, read(get(registration.relyingPartyServicePath())));
            assertEquals(instanceBefore, read(get(registration.relyingPartyInstancePath())));
        }

        @Test
        @DisplayName("Should reject updates to a revoked instance while allowing updates to an active sibling")
        void shouldRejectUpdatesToARevokedInstanceWhileAllowingUpdatesToAnActiveSibling() throws Exception {
            Registration registration = createRegistration();
            JsonNode sibling = read(post(registration.relyingPartyServicePath() + "/instances"), RELYING_PARTY_INSTANCE);
            String siblingPath = "/v2/instances/" + sibling.get("id").asString();
            request(patch(registration.relyingPartyInstancePath() + "/revoke")).andExpect(status().isNoContent());
            JsonNode before = read(get(registration.relyingPartyInstancePath()));

            request(put(registration.relyingPartyInstancePath()), RELYING_PARTY_INSTANCE).andExpect(status().isBadRequest());
            request(patch(registration.relyingPartyInstancePath() + "/entitlements"), "{\"relyingPartyEntitlements\":[]}")
                .andExpect(status().isBadRequest());
            String siblingRole = "urn:test:sibling-role:" + UUID.randomUUID();
            String siblingUrl = "https://sibling.example.test/Issuer";
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(siblingRole, true, "Issuer"));
            registerServiceEntitlements(registration, siblingRole);
            setServiceIssuerUrl(registration, siblingRole, siblingUrl);
            read(patch(siblingPath + "/entitlements"),
                "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + siblingRole + "\","
                    + "\"credentialIssuerUrl\":\"" + siblingUrl + "\"}]}");

            assertEquals(before, read(get(registration.relyingPartyInstancePath())));
            assertEquals(siblingUrl, read(get(siblingPath)).at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
        }

        @ParameterizedTest
        @ValueSource(strings = {"relying-parties", "services"})
        @DisplayName("Should reject child and intended use writes under an inactive ancestor")
        void shouldRejectChildAndIntendedUseWritesUnderInactiveAncestors(String level) throws Exception {
            Registration registration = createRegistration();
            JsonNode intendedUse = read(post(registration.intendedUsesPath()), INTENDED_USE);
            if (level.equals("relying-parties")) {
                request(patch(registration.relyingPartyPath() + "/revoke")).andExpect(status().isNoContent());
            } else {
                suspendService(registration);
            }

            request(post(registration.relyingPartyServicePath() + "/instances"), RELYING_PARTY_INSTANCE)
                .andExpect(status().isNotFound());
            if (level.equals("relying-parties")) {
                request(post(registration.relyingPartyPath() + "/services"), RELYING_PARTY_SERVICE)
                    .andExpect(status().isNotFound());
            }
            request(post(registration.intendedUsesPath()), INTENDED_USE).andExpect(status().isNotFound());
            request(post(registration.intendedUsesPath() + "/" + intendedUse.get("id").asString() + "/replace"), INTENDED_USE)
                .andExpect(status().isNotFound());
            JsonNode updatedIntendedUse = read(get(registration.intendedUsesPath())).get(0);
            if (level.equals("relying-parties")) {
                assertEquals(intendedUse.get("id"), updatedIntendedUse.get("id"));
                assertEquals(intendedUse.get("intendedUseIdentifier"), updatedIntendedUse.get("intendedUseIdentifier"));
                assertEquals(intendedUse.get("createdAt"), updatedIntendedUse.get("createdAt"));
                assertEquals(intendedUse.get("purpose"), updatedIntendedUse.get("purpose"));
                assertEquals(intendedUse.get("privacyPolicy"), updatedIntendedUse.get("privacyPolicy"));
                assertEquals(intendedUse.get("credentials"), updatedIntendedUse.get("credentials"));
                assertFalse(updatedIntendedUse.get("revokedAt").isNull());
            } else {
                assertEquals(intendedUse, updatedIntendedUse);
            }
            assertEquals(1, relyingPartyServiceRepository.count());
            assertEquals(1, relyingPartyInstanceRepository.count());
        }
    }

    @Nested
    @DisplayName("Deactivate a registration during concurrent writes")
    class DeactivateDuringConcurrentWrites {

        @ParameterizedTest
        @ValueSource(strings = {"services", "instances", "certificates/access", "certificates/issuer"})
        @DisplayName("Should wait for deactivation and reject writes under an inactive parent")
        void shouldWaitForDeactivationAndRejectWritesUnderInactiveParent(String resource) throws Exception {
            Registration registration = createRegistration();
            String parentPath = switch (resource) {
                case "services" -> registration.relyingPartyPath();
                case "instances" -> registration.relyingPartyServicePath();
                default -> registration.relyingPartyInstancePath();
            };
            String content;
            if (resource.startsWith("certificates/")) {
                String entitlement = "urn:test:concurrent-issuer:" + UUID.randomUUID();
                testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlement, true, "Issuer"));
                registerServiceEntitlements(registration, entitlement);
                read(put(registration.relyingPartyInstancePath()), """
                    {"relyingPartyEntitlements":[{"entitlement":"%s"}]}
                    """.formatted(entitlement));
                String csr = PKCS10CertificationRequestConverter.convert(CertificatesGenerator.generatePKCS10Csr());
                content = objectMapper.writeValueAsString(resource.endsWith("issuer")
                    ? Map.of("csr", csr, "entitlement", entitlement) : Map.of("csr", csr));
            } else {
                content = resource.equals("services") ? RELYING_PARTY_SERVICE : RELYING_PARTY_INSTANCE;
            }
            CountDownLatch locked = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            TransactionTemplate transaction = new TransactionTemplate(transactionManager);
            transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            try (var executor = Executors.newFixedThreadPool(2)) {
                var deactivation = executor.submit(() -> transaction.executeWithoutResult(state -> {
                    try {
                        request(patch(registration.relyingPartyPath() + "/revoke")).andExpect(status().isNoContent());
                        locked.countDown();
                        assertTrue(release.await(10, TimeUnit.SECONDS));
                    } catch (Exception exception) {
                        throw new AssertionError(exception);
                    }
                }));
                try {
                    assertTrue(locked.await(10, TimeUnit.SECONDS));
                    CountDownLatch started = new CountDownLatch(1);
                    var creation = executor.submit(() -> {
                        started.countDown();
                        request(post(parentPath + "/" + resource), content).andExpect(status().isNotFound());
                        return null;
                    });
                    assertTrue(started.await(10, TimeUnit.SECONDS));
                    assertThrows(TimeoutException.class, () -> creation.get(500, TimeUnit.MILLISECONDS));
                    release.countDown();
                    deactivation.get(10, TimeUnit.SECONDS);
                    creation.get(10, TimeUnit.SECONDS);
                } finally {
                    release.countDown();
                }
            }
            assertEquals(1, relyingPartyServiceRepository.count());
            assertEquals(1, relyingPartyInstanceRepository.count());
            verifyNoInteractions(certificateServiceClient);
        }
    }

    private void changeRegistrationStatus(String path) throws Exception {
        mockMvc.perform(patch(path).header(API_KEY_HEADER, API_KEY))
            .andExpect(status().isNoContent());
    }

    private void suspendService(UUID serviceId) {
        jdbcTemplate.update(
            "UPDATE wallet_relying_party_service SET status = ?, suspended_at = ? WHERE id = ?",
            WalletRelyingPartyService.STATUS_SUSPENDED, LocalDate.now(ZoneOffset.UTC), serviceId.toString());
    }

    private void assertCertificateRequestsRejected(DomainRegistration registration) throws Exception {
        var certificateSigningRequest = CertificatesGenerator.generatePKCS10Csr();
        long accessCertificateCount = accessCertificateRepository.count();
        long issuerCertificateCount = issuerCertificateRepository.count();
        String certificatePath = "/v2/instances/%s/certificates".formatted(registration.relyingPartyInstance().getId());

        mockMvc.perform(post(certificatePath + "/access")
                .header(API_KEY_HEADER, API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new AccessCertificateRequest(certificateSigningRequest))))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error").value("not_found"))
            .andExpect(jsonPath("$.error_description")
                .value("Certificate registree does not exist or is inactive"));
        mockMvc.perform(post(certificatePath + "/issuer")
                .header(API_KEY_HEADER, API_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new IssuerCertificateRequest(
                    certificateSigningRequest, registration.entitlement().getEntitlement()))))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error").value("not_found"))
            .andExpect(jsonPath("$.error_description")
                .value("Certificate registree does not exist or is inactive"));

        assertEquals(accessCertificateCount, accessCertificateRepository.count());
        assertEquals(issuerCertificateCount, issuerCertificateRepository.count());
        verifyNoInteractions(certificateServiceClient);
    }

    private boolean isWalletRelyingPartyActive(DomainRegistration registration) {
        return relyingPartyRepository.findById(registration.walletRelyingParty().getId()).orElseThrow().isUsable();
    }

    private boolean isWalletRelyingPartyServiceActive(DomainRegistration registration) {
        return relyingPartyServiceRepository.findById(registration.walletRelyingPartyService().getId()).orElseThrow().isActive();
    }

    private boolean isRelyingPartyInstanceActive(DomainRegistration registration) {
        return relyingPartyInstanceRepository.findById(registration.relyingPartyInstance().getId()).orElseThrow().isActive();
    }

    private boolean isRelyingPartyInstanceActive(RelyingPartyInstance relyingPartyInstance) {
        return relyingPartyInstanceRepository.findById(relyingPartyInstance.getId()).orElseThrow().isActive();
    }

    private void assertRegistrationStatus(
        DomainRegistration registration,
        boolean walletRelyingPartyActive,
        boolean walletRelyingPartyServiceActive,
        boolean relyingPartyInstanceActive,
        boolean siblingRelyingPartyInstanceActive,
        boolean otherWalletRelyingPartyServiceActive,
        boolean otherRelyingPartyInstanceActive
    ) {
        assertEquals(walletRelyingPartyActive, isWalletRelyingPartyActive(registration));
        assertEquals(walletRelyingPartyServiceActive, isWalletRelyingPartyServiceActive(registration));
        assertEquals(relyingPartyInstanceActive, isRelyingPartyInstanceActive(registration));
        assertEquals(siblingRelyingPartyInstanceActive,
            isRelyingPartyInstanceActive(registration.siblingRelyingPartyInstance()));
        assertEquals(otherWalletRelyingPartyServiceActive,
            relyingPartyServiceRepository.findById(registration.otherWalletRelyingPartyService().getId())
                .orElseThrow().isActive());
        assertEquals(otherRelyingPartyInstanceActive,
            isRelyingPartyInstanceActive(registration.otherRelyingPartyInstance()));
    }

    private DomainRegistration createDomainRegistration() {
        var entitlement = new RelyingPartyEntitlement("urn:test:issuer:" + UUID.randomUUID());
        var relyingPartyInstance = new RelyingPartyInstance(List.of(entitlement), List.of());
        var siblingRelyingPartyInstance = new RelyingPartyInstance(List.of(), List.of());
        var walletRelyingPartyService = new WalletRelyingPartyService(
            "Service", null, List.of(relyingPartyInstance, siblingRelyingPartyInstance));
        var otherRelyingPartyInstance = new RelyingPartyInstance(List.of(), List.of());
        var otherWalletRelyingPartyService = new WalletRelyingPartyService(
            "Other service", null, List.of(otherRelyingPartyInstance));
        var walletRelyingParty = new WalletRelyingParty(
            "Party", TestDataGenerator.generateValidOrgno(), false, List.of(walletRelyingPartyService, otherWalletRelyingPartyService));
        var accessCertificate = new AccessCertificate(
            "test-ca", CertificatesGenerator.generateX509Certificate(), relyingPartyInstance);
        relyingPartyInstance.setAccessCertificates(List.of(accessCertificate));
        var issuerCertificate = new IssuerCertificate(
            CertificatesGenerator.generateX509Certificate(), "test-ca", entitlement);
        entitlement.addIssuerCertificate(issuerCertificate);
        relyingPartyRepository.saveAndFlush(walletRelyingParty);

        return new DomainRegistration(
            walletRelyingParty,
            walletRelyingPartyService,
            relyingPartyInstance,
            siblingRelyingPartyInstance,
            otherWalletRelyingPartyService,
            otherRelyingPartyInstance,
            entitlement,
            accessCertificate,
            issuerCertificate
        );
    }

    private record DomainRegistration(
        WalletRelyingParty walletRelyingParty,
        WalletRelyingPartyService walletRelyingPartyService,
        RelyingPartyInstance relyingPartyInstance,
        RelyingPartyInstance siblingRelyingPartyInstance,
        WalletRelyingPartyService otherWalletRelyingPartyService,
        RelyingPartyInstance otherRelyingPartyInstance,
        RelyingPartyEntitlement entitlement,
        AccessCertificate accessCertificate,
        IssuerCertificate issuerCertificate
    ) { }

    private enum RegistrationLevel {
        WALLET_RELYING_PARTY,
        WALLET_RELYING_PARTY_SERVICE,
        RELYING_PARTY_INSTANCE
    }
}
