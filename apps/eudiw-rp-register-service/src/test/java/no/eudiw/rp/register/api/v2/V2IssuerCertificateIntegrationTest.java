package no.eudiw.rp.register.api.v2;

import no.eudiw.rp.register.api.v2.endpoints.entities.CertificateResponse;
import no.eudiw.rp.register.api.v2.endpoints.entities.IssuerCertificateRequest;
import no.eudiw.rp.register.domain.Entitlement;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.certificates.PKCS10CertificationRequestConverter;
import no.eudiw.rp.register.domain.certificates.X509CertificateConverter;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;
import no.eudiw.rp.register.repository.EntitlementRepository;
import no.eudiw.rp.register.repository.IssuerCertificateRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyRepository;
import no.eudiw.rp.register.testdata.CertificatesGenerator;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("junit")
class V2IssuerCertificateIntegrationTest {

    private static final String ENTITLEMENT = "urn:test:v2:issuer-certificate";
    private static final MockWebServer CA_SERVER = new MockWebServer();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private WalletRelyingPartyRepository walletRelyingPartyRepository;

    @Autowired
    private EntitlementRepository entitlementRepository;

    @Autowired
    private IssuerCertificateRepository issuerCertificateRepository;

    @DynamicPropertySource
    static void configureCa(DynamicPropertyRegistry registry) {
        registry.add("TEST_MOCK_CA_SERVER_PORT", CA_SERVER::getPort);
    }

    @AfterAll
    static void stopCa() throws IOException {
        CA_SERVER.close();
    }

    @ParameterizedTest
    @CsvSource({
            "https://uri.etsi.org/19475/Entitlement/PID_Provider, eudi_issuer2",
            "https://uri.etsi.org/19475/Entitlement/QEAA_Provider, eudi_issuer2",
            "https://uri.etsi.org/19475/Entitlement/Non_Q_EAA_Provider, eudi_issuer2",
            "https://uri.etsi.org/19475/Entitlement/PUB_EAA_Provider, eudi_issuer2"
    })
    @DisplayName("Should issue and store an issuer certificate using the CA for the entitlement")
    void shouldIssueAndStoreAnIssuerCertificateUsingTheCaForTheEntitlement(
            String entitlement, String expectedCaId
    ) throws Exception {
        var instance = new RelyingPartyInstance(
                List.of(new RelyingPartyEntitlement(entitlement)), List.of());
        var service = new WalletRelyingPartyService("Service", null, List.of(instance));
        service.setEntitlements(List.of(entitlement));
        var party = walletRelyingPartyRepository.saveAndFlush(new WalletRelyingParty(
                "Party", no.eudiw.rp.register.testdata.TestDataGenerator.generateValidOrgno(), true, List.of(service)));
        var csr = CertificatesGenerator.generatePKCS10Csr();
        var certificate = CertificatesGenerator.generateX509Certificate();
        CA_SERVER.enqueue(new MockResponse()
                .setHeader("Content-Type", "application/x-pem-file")
                .setBody(X509CertificateConverter.convert(certificate)));

        try {
            var result = mockMvc.perform(post("/v2/instances/{instanceId}/certificates/issuer", instance.getId())
                            .header("X-API-KEY", "junit-api-key")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new IssuerCertificateRequest(csr, entitlement))))
                    .andExpect(status().isOk())
                    .andReturn();

            var caRequest = CA_SERVER.takeRequest(5, TimeUnit.SECONDS);
            assertNotNull(caRequest);
            String expectedProfile = entitlement.endsWith("PID_Provider") ? "pid_issuer" : "eaa_issuer";
            assertEquals("/v1/internal/issue/" + expectedCaId + "/" + expectedProfile, caRequest.getPath());
            var caBody = objectMapper.readTree(caRequest.getBody().readUtf8());
            assertEquals(PKCS10CertificationRequestConverter.convert(csr), caBody.get("csr").asString());

            var response = objectMapper.readValue(result.getResponse().getContentAsByteArray(), CertificateResponse.class);
            assertNotNull(response.id());
            assertEquals(entitlement, response.entitlement());
            assertEquals(certificate, response.certificate());
            var stored = issuerCertificateRepository.findById(response.id()).orElseThrow();
            assertEquals(certificate, stored.getCertificate());
            assertEquals(entitlement, stored.getEntitlement().getEntitlement());
        } finally {
            walletRelyingPartyRepository.deleteById(party.getId());
        }
    }

    @ParameterizedTest
    @MethodSource("caIssuanceFailures")
    @DisplayName("Should not store an issuer certificate when the CA response is invalid")
    void shouldNotStoreAnIssuerCertificateWhenTheCaResponseIsInvalid(
            int caStatus,
            String contentType,
            String body,
            int expectedStatus
    ) throws Exception {
        var entitlement = entitlementRepository.saveAndFlush(new Entitlement(ENTITLEMENT, true, "Issuer"));
        var instance = new RelyingPartyInstance(
                List.of(new RelyingPartyEntitlement(ENTITLEMENT)), List.of());
        var service = new WalletRelyingPartyService("Service", null, List.of(instance));
        service.setEntitlements(List.of(ENTITLEMENT));
        var party = walletRelyingPartyRepository.saveAndFlush(new WalletRelyingParty(
                "Party", "123456789", true, List.of(service)));
        long certificateCount = issuerCertificateRepository.count();

        var caResponse = new MockResponse()
                .setResponseCode(caStatus)
                .setHeader("Content-Type", contentType);
        if (body != null) {
            caResponse.setBody(body);
        }
        CA_SERVER.enqueue(caResponse);

        try {
            mockMvc.perform(post("/v2/instances/{instanceId}/certificates/issuer", instance.getId())
                            .header("X-API-KEY", "junit-api-key")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new IssuerCertificateRequest(
                                    CertificatesGenerator.generatePKCS10Csr(), ENTITLEMENT))))
                    .andExpect(status().is(expectedStatus));

            assertNotNull(CA_SERVER.takeRequest(5, TimeUnit.SECONDS));
            assertEquals(certificateCount, issuerCertificateRepository.count());
        } finally {
            walletRelyingPartyRepository.deleteById(party.getId());
            entitlementRepository.delete(entitlement);
        }
    }

    private static Stream<Arguments> caIssuanceFailures() {
        String invalidCertificatePem = X509CertificateConverter
                .convert(CertificatesGenerator.generateX509Certificate())
                .toLowerCase();

        return Stream.of(
                Arguments.of(400, "application/json", "{\"error\":\"invalid_request\"}", 500),
                Arguments.of(200, "application/x-pem-file", invalidCertificatePem, 400),
                Arguments.of(200, "application/x-pem-file", null, 500)
        );
    }
}
