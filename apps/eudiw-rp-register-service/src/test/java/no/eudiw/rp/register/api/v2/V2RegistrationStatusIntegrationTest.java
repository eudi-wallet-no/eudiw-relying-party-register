package no.eudiw.rp.register.api.v2;

import no.eudiw.rp.register.api.v2.endpoints.entities.IssuerCertificateRequest;
import no.eudiw.rp.register.api.v2.endpoints.entities.AccessCertificateRequest;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.certificates.AccessCertificate;
import no.eudiw.rp.register.domain.certificates.IssuerCertificate;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;
import no.eudiw.rp.register.integrations.certificateservice.CertificateServiceClient;
import no.eudiw.rp.register.repository.AccessCertificateRepository;
import no.eudiw.rp.register.repository.IssuerCertificateRepository;
import no.eudiw.rp.register.repository.RelyingPartyInstanceRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyServiceRepository;
import no.eudiw.rp.register.service.RelyingPartyCertificateService;
import no.eudiw.rp.register.testdata.CertificatesGenerator;
import no.eudiw.rp.register.testdata.TestDataGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("junit")
class V2RegistrationStatusIntegrationTest {

    private static final String API_KEY_HEADER = "X-API-KEY";
    private static final String API_KEY = "junit-api-key";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WalletRelyingPartyRepository walletRelyingPartyRepository;

    @Autowired
    private RelyingPartyInstanceRepository relyingPartyInstanceRepository;

    @Autowired
    private WalletRelyingPartyServiceRepository walletRelyingPartyServiceRepository;

    @Autowired
    private AccessCertificateRepository accessCertificateRepository;

    @Autowired
    private IssuerCertificateRepository issuerCertificateRepository;

    @Autowired
    private RelyingPartyCertificateService relyingPartyCertificateService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private CertificateServiceClient certificateServiceClient;

    @BeforeEach
    void clearRepositoryBeforeEachTest() {
        accessCertificateRepository.deleteAll();
        issuerCertificateRepository.deleteAll();
        relyingPartyInstanceRepository.deleteAll();
        walletRelyingPartyRepository.deleteAll();
        when(certificateServiceClient.revokeCertificate(anyString(), anyInt(), anyString()))
            .thenReturn(HttpStatus.NO_CONTENT);
    }

    @Test
    @DisplayName("Should preserve instance and certificate status when a service is suspended and activated")
    void shouldPreserveInstanceAndCertificateStatusWhenAServiceIsSuspendedAndActivated() throws Exception {
        Registration registration = createRegistration();

        changeRegistrationStatus("/v2/services/%s/deactivate".formatted(registration.walletRelyingPartyService().getId()));

        assertRegistrationStatus(registration, true, false, true, true, true, true);
        var suspendedService = walletRelyingPartyServiceRepository
            .findById(registration.walletRelyingPartyService().getId()).orElseThrow();
        assertEquals(WalletRelyingPartyService.STATUS_SUSPENDED, suspendedService.getStatus());
        assertEquals(LocalDate.now(ZoneOffset.UTC), suspendedService.getSuspendedAt());
        changeRegistrationStatus("/v2/services/%s/activate".formatted(registration.walletRelyingPartyService().getId()));

        assertRegistrationStatus(registration, true, true, true, true, true, true);
        var reactivatedService = walletRelyingPartyServiceRepository.findById(suspendedService.getId()).orElseThrow();
        assertEquals(WalletRelyingPartyService.STATUS_ACTIVE, reactivatedService.getStatus());
        assertNull(reactivatedService.getSuspendedAt());

        verifyNoInteractions(certificateServiceClient);
    }

    @Test
    @DisplayName("Should revoke a party and its services, instances and certificates")
    void shouldRevokeAPartyAndItsServicesInstancesAndCertificates() throws Exception {
        Registration registration = createRegistration();
        UUID partyId = registration.walletRelyingParty().getId();
        String path = "/v2/relying-parties/%s".formatted(partyId);

        changeRegistrationStatus(path + "/revoke");
        var party = walletRelyingPartyRepository.findById(partyId).orElseThrow();
        assertEquals(LocalDate.now(ZoneOffset.UTC), party.getRevokedAt());
        assertRegistrationStatus(registration, false, false, false, false, false, false);
        assertEquals(0, accessCertificateRepository.findById(registration.accessCertificate().getId())
            .orElseThrow().getRevocationStatus());
        assertEquals(0, issuerCertificateRepository.findById(registration.issuerCertificate().getId())
            .orElseThrow().getRevocationStatus());

        changeRegistrationStatus(path + "/revoke");
        verify(certificateServiceClient, times(2)).revokeCertificate(anyString(), anyInt(), anyString());
        assertEquals(party.getRevokedAt(), walletRelyingPartyRepository.findById(partyId).orElseThrow().getRevokedAt());
        mockMvc.perform(get(path).header(API_KEY_HEADER, API_KEY))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.revokedAt").value(party.getRevokedAt().toString()))
            .andExpect(jsonPath("$.active").doesNotExist());
        mockMvc.perform(patch(path + "/activate").header(API_KEY_HEADER, API_KEY))
            .andExpect(status().isNotFound());
        mockMvc.perform(patch(path + "/deactivate").header(API_KEY_HEADER, API_KEY))
            .andExpect(status().isNotFound());
    }

    @Test
    void cannotReactivateChildWhileAnyAncestorIsInactive() throws Exception {
        Registration registration = createRegistration();
        changeRegistrationStatus("/v2/services/%s/deactivate".formatted(registration.walletRelyingPartyService().getId()));
        changeRegistrationStatus("/v2/relying-parties/%s/revoke".formatted(registration.walletRelyingParty().getId()));

        mockMvc.perform(patch("/v2/services/%s/activate".formatted(registration.walletRelyingPartyService().getId()))
                .header(API_KEY_HEADER, API_KEY))
            .andExpect(status().isBadRequest());
        assertFalse(isWalletRelyingPartyServiceActive(registration));

        mockMvc.perform(patch("/v2/instances/%s/activate".formatted(registration.relyingPartyInstance().getId()))
                .header(API_KEY_HEADER, API_KEY))
            .andExpect(status().isNotFound());

        assertFalse(isWalletRelyingPartyActive(registration));
        assertFalse(isWalletRelyingPartyServiceActive(registration));
        assertFalse(isRelyingPartyInstanceActive(registration));
    }

    @ParameterizedTest
    @EnumSource(RegistrationLevel.class)
    void rejectsCertificateIssuanceWhenAnyRegistrationLevelIsInactive(RegistrationLevel level) throws Exception {
        Registration registration = createRegistration();
        String path = switch (level) {
            case WALLET_RELYING_PARTY -> "/v2/relying-parties/%s/revoke".formatted(registration.walletRelyingParty().getId());
            case WALLET_RELYING_PARTY_SERVICE -> "/v2/services/%s/deactivate".formatted(registration.walletRelyingPartyService().getId());
            case RELYING_PARTY_INSTANCE -> "/v2/instances/%s/revoke".formatted(registration.relyingPartyInstance().getId());
        };
        changeRegistrationStatus(path);

        clearInvocations(certificateServiceClient);
        assertCertificateRequestsRejected(registration);
    }

    @ParameterizedTest
    @ValueSource(strings = {"active", "suspended", "revoked"})
    @DisplayName("Should use service status for registration operations")
    void shouldUseServiceStatusForRegistrationOperations(String serviceStatus) throws Exception {
        Registration registration = createRegistration();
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
        assertEquals(active, walletRelyingPartyServiceRepository.findActiveById(serviceId).isPresent());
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
                    .content("{\"relyingPartyEntitlements\":[],\"relyingPartyEaas\":[]}"))
                .andExpect(status().isNotFound());
        }
    }

    @Test
    @DisplayName("Should expose the revocation date of the instance instead of the active field")
    void shouldExposeTheRevocationDateOfTheInstanceInsteadOfTheActiveField() throws Exception {
        Registration registration = createRegistration();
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

    @ParameterizedTest
    @EnumSource(RegistrationLevel.class)
    @DisplayName("Should revoke remaining certificates and preserve previously revoked certificates")
    void shouldRevokeRemainingCertificatesAndPreservePreviouslyRevokedCertificates(RegistrationLevel level) throws Exception {
        Registration registration = createRegistration();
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
        Registration registration = createRegistration();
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
        Registration registration = createRegistration();
        UUID serviceId = registration.walletRelyingPartyService().getId();
        changeRegistrationStatus("/v2/services/%s/deactivate".formatted(serviceId));

        changeRegistrationStatus("/v2/services/%s/revoke".formatted(serviceId));

        var revokedService = walletRelyingPartyServiceRepository.findById(serviceId).orElseThrow();
        assertEquals(WalletRelyingPartyService.STATUS_REVOKED, revokedService.getStatus());
        assertEquals(LocalDate.now(ZoneOffset.UTC), revokedService.getRevokedAt());
        assertRegistrationStatus(registration, true, false, false, false, true, true);
        assertEquals(0, accessCertificateRepository.findById(registration.accessCertificate().getId())
            .orElseThrow().getRevocationStatus());
        assertEquals(0, issuerCertificateRepository.findById(registration.issuerCertificate().getId())
            .orElseThrow().getRevocationStatus());
        verify(certificateServiceClient, times(2)).revokeCertificate(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("Should allow retry after a certificate authority failure")
    void shouldAllowRetryAfterACertificateAuthorityFailure() throws Exception {
        Registration registration = createRegistration();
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

    @ParameterizedTest
    @EnumSource(RegistrationLevel.class)
    void v2DoesNotOfferPhysicalDeletion(RegistrationLevel level) throws Exception {
        Registration registration = createRegistration();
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

    @Test
    @DisplayName("Should read and revoke both certificate types through V2 when the entire hierarchy is inactive")
    void shouldReadAndRevokeCertificatesThroughV2ForInactiveRegistration() throws Exception {
        Registration registration = createRegistration();
        changeRegistrationStatus("/v2/services/%s/deactivate".formatted(registration.walletRelyingPartyService().getId()));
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
        Registration owner = createRegistration();
        Registration other = createRegistration();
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

    @ParameterizedTest
    @ValueSource(strings = {"/v2/relying-parties/%s/revoke", "/v2/services/%s/revoke", "/v2/instances/%s/revoke"})
    @DisplayName("Should require an API key to revoke a registration")
    void shouldRequireAnApiKeyToRevokeARegistration(String path) throws Exception {
        mockMvc.perform(patch(path.formatted(UUID.randomUUID())))
            .andExpect(status().isUnauthorized());

        verifyNoInteractions(certificateServiceClient);
    }

    private void changeRegistrationStatus(String path) throws Exception {
        mockMvc.perform(patch(path).header(API_KEY_HEADER, API_KEY))
            .andExpect(status().isNoContent());
    }

    private void assertCertificateRequestsRejected(Registration registration) throws Exception {
        var certificateSigningRequest = CertificatesGenerator.generatePKCS10Csr();
        var objectMapper = new ObjectMapper();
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

    private boolean isWalletRelyingPartyActive(Registration registration) {
        return walletRelyingPartyRepository.findById(registration.walletRelyingParty().getId()).orElseThrow().isUsable();
    }

    private boolean isWalletRelyingPartyServiceActive(Registration registration) {
        return walletRelyingPartyServiceRepository.findById(registration.walletRelyingPartyService().getId()).orElseThrow().isActive();
    }

    private boolean isRelyingPartyInstanceActive(Registration registration) {
        return relyingPartyInstanceRepository.findById(registration.relyingPartyInstance().getId()).orElseThrow().isActive();
    }

    private boolean isRelyingPartyInstanceActive(RelyingPartyInstance relyingPartyInstance) {
        return relyingPartyInstanceRepository.findById(relyingPartyInstance.getId()).orElseThrow().isActive();
    }

    private void assertRegistrationStatus(
        Registration registration,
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
            walletRelyingPartyServiceRepository.findById(registration.otherWalletRelyingPartyService().getId())
                .orElseThrow().isActive());
        assertEquals(otherRelyingPartyInstanceActive,
            isRelyingPartyInstanceActive(registration.otherRelyingPartyInstance()));
    }

    private Registration createRegistration() {
        var entitlement = new RelyingPartyEntitlement("urn:test:issuer:" + UUID.randomUUID());
        var relyingPartyInstance = new RelyingPartyInstance(List.of(entitlement), List.of(), List.of());
        var siblingRelyingPartyInstance = new RelyingPartyInstance(List.of(), List.of(), List.of());
        var walletRelyingPartyService = new WalletRelyingPartyService(
            "Service", null, List.of(relyingPartyInstance, siblingRelyingPartyInstance));
        var otherRelyingPartyInstance = new RelyingPartyInstance(List.of(), List.of(), List.of());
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
        walletRelyingPartyRepository.saveAndFlush(walletRelyingParty);

        return new Registration(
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

    private record Registration(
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
