package no.idporten.eudiw.ca.api;

import no.idporten.eudiw.ca.config.CertificateAuthorities;
import no.idporten.eudiw.ca.data.CertificateRepository;
import no.idporten.eudiw.ca.util.CertificateEncodingUtils;
import org.bouncycastle.cert.X509CRLHolder;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;


@DisplayName("When using the Certificate Authority API")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@SpringBootTest
public class CertificateAuthorityApiControllerTest {

    private static final String CERTIFICATE_REQUEST = """
            {
              "orgno": "991825827",
              "legal_name": "Digdir",
              "trade_name": "Junit",
              "csr": "-----BEGIN NEW CERTIFICATE REQUEST-----\\nMIIBbTCCARQCAQAwXzELMAkGA1UEBhMCbm8xDTALBgNVBAgTBFNvZ24xEjAQBgNV\\nBAcTCUxlaWthbmdlcjEPMA0GA1UEChMGRGlnZGlyMQ4wDAYDVQQLEwVFVURJVzEM\\nMAoGA1UEAxMDcnAyMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAELKyeEr6OlEgW\\nE0cRI3aCgzRnPu9IjoYCsPuV53/QwBe0pymYVafMPssBqiLEyuylH/AQ3Teltq66\\nL96/KVs1bqBTMFEGCSqGSIb3DQEJDjFEMEIwHQYDVR0OBBYEFFLDKogDLA5GDhgY\\noiRDkMpjeQDNMCEGA1UdEQQaMBiCFmp1bml0LnJwMS5pZHBvcnRlbi5kZXYwCgYI\\nKoZIzj0EAwMDRwAwRAIgVIhOFcOMK0KR9MvK3a76Hgma6susPfXDJ+HfZZe50N8C\\nIF5nyI5eYXYbBBQvdAZFJStX4YgEc+7j/QV3BlIGz2HE\\n-----END NEW CERTIFICATE REQUEST-----"
            }""";

    @BeforeEach
    void setUp() {
        Security.addProvider(new BouncyCastleProvider());
    }

    @Autowired
    private CertificateAuthorities certificateAuthorities;

    @Autowired
    private CertificateRepository certificateRepository;

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void clearDb() {
        certificateRepository.deleteAll();
    }

    @DisplayName("then root certificate can be downloaded")
    @ValueSource(strings = {"root2", "root3"})
    @ParameterizedTest
    void testGetRootCertificate(String caId) throws Exception {
        MvcResult result = mockMvc.perform(get("/v1/certs/{root}.cer", caId))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pkix-cert"))
                .andReturn();
        byte[] content = result.getResponse().getContentAsByteArray();
        X509CertificateHolder certificate = new X509CertificateHolder(content);
        assertEquals(certificate.getIssuer(), certificate.getSubject());
    }

    @DisplayName("then root certificate's CRL can be downloaded")
    @ValueSource(strings = {"root2", "root3"})
    @ParameterizedTest
    void testGetRootCertificateCRL(String caId) throws Exception {
        MvcResult result = mockMvc.perform(get("/v1/certs/{root}.crl", caId))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pkix-crl"))
                .andReturn();
        byte[] content = result.getResponse().getContentAsByteArray();
        X509CRLHolder crl = new X509CRLHolder(content);
        assertTrue(crl.getRevokedCertificates().isEmpty());
    }

    @DisplayName("then the intermediate CA certificates can be downloaded in binary format")
    @Test
    void testGetIntermediateAccessCertificate() throws Exception {
        MvcResult result = mockMvc.perform(get("/v1/certs/intermediates/access2.cer"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pkix-cert"))
                .andReturn();
        byte[] content = result.getResponse().getContentAsByteArray();
        X509CertificateHolder certificate = new X509CertificateHolder(content);
        assertNotEquals(certificate.getIssuer(), certificate.getSubject());
    }

    @DisplayName("then the intermediate CA certificates can be downloaded in PEM format")
    @Test
    void testGetIntermediateAccessCertificatePEM() throws Exception {
        MvcResult result = mockMvc.perform(get("/v1/certs/intermediates/access2.pem"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/x-pem-file;charset=UTF-8"))
                .andReturn();
        X509CertificateHolder certificate = CertificateEncodingUtils.decodeFromPem(result.getResponse().getContentAsString(), X509CertificateHolder.class);
        assertNotEquals(certificate.getIssuer(), certificate.getSubject());
    }

    @DisplayName("then the intermediate CA certificates' CRL can be downloaded")
    @Test
    void testGetIntermediateAccessCertificateCRL() throws Exception {
        MvcResult result = mockMvc.perform(get("/v1/certs/intermediates/access2.crl"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pkix-crl"))
                .andReturn();
        byte[] content = result.getResponse().getContentAsByteArray();
        X509CRLHolder crl = new X509CRLHolder(content);
        assertTrue(crl.getRevokedCertificates().isEmpty());
    }

    @DisplayName("then internal certificate operations require an API key")
    @Test
    void testInternalCertificateOperationsRequireApiKey() throws Exception {
        mockMvc.perform(post("/v1/internal/issue/access2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/v1/internal/revoke/access2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @DisplayName("then internal certificate operations are hidden from OpenAPI")
    @Test
    void testInternalCertificateOperationsAreHiddenFromOpenApi() throws Exception {
        String apiDocs = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertFalse(apiDocs.contains("/v1/internal/issue/{intermediate}"));
        assertFalse(apiDocs.contains("/v1/internal/revoke/{intermediate}"));
        assertTrue(apiDocs.contains("/v1/certs/{root}.cer"));
    }

    @DisplayName("then RP access certificates can be signed")
    @Test
    void testSignRPAccessCertificate() throws Exception {
        String certificateRequest = """
                {
                  "orgno": "991825827",
                  "legal_name": "Digdir",
                  "trade_name": "Junit",
                  "csr": "-----BEGIN NEW CERTIFICATE REQUEST-----\\nMIIBbTCCARQCAQAwXzELMAkGA1UEBhMCbm8xDTALBgNVBAgTBFNvZ24xEjAQBgNV\\nBAcTCUxlaWthbmdlcjEPMA0GA1UEChMGRGlnZGlyMQ4wDAYDVQQLEwVFVURJVzEM\\nMAoGA1UEAxMDcnAyMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAELKyeEr6OlEgW\\nE0cRI3aCgzRnPu9IjoYCsPuV53/QwBe0pymYVafMPssBqiLEyuylH/AQ3Teltq66\\nL96/KVs1bqBTMFEGCSqGSIb3DQEJDjFEMEIwHQYDVR0OBBYEFFLDKogDLA5GDhgY\\noiRDkMpjeQDNMCEGA1UdEQQaMBiCFmp1bml0LnJwMS5pZHBvcnRlbi5kZXYwCgYI\\nKoZIzj0EAwMDRwAwRAIgVIhOFcOMK0KR9MvK3a76Hgma6susPfXDJ+HfZZe50N8C\\nIF5nyI5eYXYbBBQvdAZFJStX4YgEc+7j/QV3BlIGz2HE\\n-----END NEW CERTIFICATE REQUEST-----"
                }""";
        MvcResult result = mockMvc.perform(post("/v1/internal/issue/access2")
                        .header("X-API-KEY", "junit-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(certificateRequest))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/x-pem-file;charset=UTF-8"))
                .andReturn();
        String content = result.getResponse().getContentAsString();
        X509CertificateHolder certificateHolder = CertificateEncodingUtils.decodeFromPem(content, X509CertificateHolder.class);
        X509Certificate certificate = CertificateEncodingUtils.toX509Certificate(certificateHolder);
        certificate.verify(certificateAuthorities.findIntermediate("access2").getPublicKey());
    }

    @DisplayName("then eaa_provider certificates can be signed")
    @Test
    void testSignIssuerCertificate() throws Exception {
        String certificateRequest = """
                {
                  "orgno": "991825827",
                  "legal_name": "Digdir",
                  "trade_name": "Junit",
                  "csr": "-----BEGIN NEW CERTIFICATE REQUEST-----\\nMIIBbTCCARQCAQAwXzELMAkGA1UEBhMCbm8xDTALBgNVBAgTBFNvZ24xEjAQBgNV\\nBAcTCUxlaWthbmdlcjEPMA0GA1UEChMGRGlnZGlyMQ4wDAYDVQQLEwVFVURJVzEM\\nMAoGA1UEAxMDcnAyMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAELKyeEr6OlEgW\\nE0cRI3aCgzRnPu9IjoYCsPuV53/QwBe0pymYVafMPssBqiLEyuylH/AQ3Teltq66\\nL96/KVs1bqBTMFEGCSqGSIb3DQEJDjFEMEIwHQYDVR0OBBYEFFLDKogDLA5GDhgY\\noiRDkMpjeQDNMCEGA1UdEQQaMBiCFmp1bml0LnJwMS5pZHBvcnRlbi5kZXYwCgYI\\nKoZIzj0EAwMDRwAwRAIgVIhOFcOMK0KR9MvK3a76Hgma6susPfXDJ+HfZZe50N8C\\nIF5nyI5eYXYbBBQvdAZFJStX4YgEc+7j/QV3BlIGz2HE\\n-----END NEW CERTIFICATE REQUEST-----"
                }""";
        MvcResult result = mockMvc.perform(post("/v1/internal/issue/eaa_provider2")
                        .header("X-API-KEY", "junit-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(certificateRequest))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/x-pem-file;charset=UTF-8"))
                .andReturn();
        String content = result.getResponse().getContentAsString();
        X509CertificateHolder certificateHolder = CertificateEncodingUtils.decodeFromPem(content, X509CertificateHolder.class);
        X509Certificate certificate = CertificateEncodingUtils.toX509Certificate(certificateHolder);
        certificate.verify(certificateAuthorities.findIntermediate("eaa_provider2").getPublicKey());
    }

    @DisplayName("Should sign a certificate with the certificate profile given in the path")
    @Test
    void shouldSignCertificateWithCertificateProfileFromPath() throws Exception {
        MvcResult result = mockMvc.perform(post("/v1/internal/issue/{intermediate}/{profile}", "eudi_issuer2", "statuslist")
                        .header("X-API-KEY", "junit-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CERTIFICATE_REQUEST))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/x-pem-file;charset=UTF-8"))
                .andReturn();
        String content = result.getResponse().getContentAsString();
        X509CertificateHolder certificateHolder = CertificateEncodingUtils.decodeFromPem(content, X509CertificateHolder.class);
        X509Certificate certificate = CertificateEncodingUtils.toX509Certificate(certificateHolder);
        certificate.verify(certificateAuthorities.findIntermediate("eudi_issuer2").getPublicKey());
        assertEquals(List.of("1.3.6.1.5.7.3"), certificate.getExtendedKeyUsage());
    }

    @DisplayName("Should list configured profiles when the requested profile does not exist")
    @Test
    void shouldListConfiguredProfilesWhenRequestedProfileDoesNotExist() throws Exception {
        mockMvc.perform(post("/v1/internal/issue/{intermediate}/{profile}", "eudi_issuer2", "unknown")
                        .header("X-API-KEY", "junit-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CERTIFICATE_REQUEST))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(jsonPath("$.error_description").value(startsWith(
                        "Unknown certificate profile. Available profiles: [pid_issuer, pid_provider2, statuslist, wallet]")));
        assertEquals(0, certificateRepository.count());
    }

    @DisplayName("Should list configured profiles when a required profile is missing")
    @Test
    void shouldListConfiguredProfilesWhenRequiredProfileIsMissing() throws Exception {
        mockMvc.perform(post("/v1/internal/issue/{intermediate}", "eudi_issuer2")
                        .header("X-API-KEY", "junit-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CERTIFICATE_REQUEST))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(jsonPath("$.error_description").value(startsWith(
                        "Profile must be specified for intermediate CA: eudi_issuer2. Available profiles: [pid_issuer, pid_provider2, statuslist, wallet]")));
        assertEquals(0, certificateRepository.count());
    }

    @DisplayName("Should report an empty profile list when the intermediate has no profiles")
    @Test
    void shouldReportEmptyProfileListWhenIntermediateHasNoProfiles() throws Exception {
        mockMvc.perform(post("/v1/internal/issue/{intermediate}/{profile}", "eaa_provider2", "unknown")
                        .header("X-API-KEY", "junit-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CERTIFICATE_REQUEST))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(jsonPath("$.error_description").value(startsWith("Unknown certificate profile. Available profiles: []")));
        assertEquals(0, certificateRepository.count());
    }

    @DisplayName("Should omit profiles from unrelated issuance errors")
    @Test
    void shouldOmitProfilesFromUnrelatedIssuanceErrors() throws Exception {
        mockMvc.perform(post("/v1/internal/issue/eudi_issuer2/unknown")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CERTIFICATE_REQUEST))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error_description").value(not(containsString("Available profiles"))));
        mockMvc.perform(post("/v1/internal/issue/eudi_issuer2/unknown")
                        .header("X-API-KEY", "junit-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error_description").value(not(containsString("Available profiles"))));
    }

    @DisplayName("then access certificates are added to the CRL when revoked")
    @Test
    void testRevokeAccessCertificate() throws Exception {
        String certificateRequest = """
                {
                  "orgno": "991825827",
                  "legal_name": "Digdir",
                  "trade_name": "Junit",
                  "csr": "-----BEGIN NEW CERTIFICATE REQUEST-----\\nMIIBbTCCARQCAQAwXzELMAkGA1UEBhMCbm8xDTALBgNVBAgTBFNvZ24xEjAQBgNV\\nBAcTCUxlaWthbmdlcjEPMA0GA1UEChMGRGlnZGlyMQ4wDAYDVQQLEwVFVURJVzEM\\nMAoGA1UEAxMDcnAyMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAELKyeEr6OlEgW\\nE0cRI3aCgzRnPu9IjoYCsPuV53/QwBe0pymYVafMPssBqiLEyuylH/AQ3Teltq66\\nL96/KVs1bqBTMFEGCSqGSIb3DQEJDjFEMEIwHQYDVR0OBBYEFFLDKogDLA5GDhgY\\noiRDkMpjeQDNMCEGA1UdEQQaMBiCFmp1bml0LnJwMS5pZHBvcnRlbi5kZXYwCgYI\\nKoZIzj0EAwMDRwAwRAIgVIhOFcOMK0KR9MvK3a76Hgma6susPfXDJ+HfZZe50N8C\\nIF5nyI5eYXYbBBQvdAZFJStX4YgEc+7j/QV3BlIGz2HE\\n-----END NEW CERTIFICATE REQUEST-----"
                }""";
        MvcResult result = mockMvc.perform(post("/v1/internal/issue/access2")
                        .header("X-API-KEY", "junit-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(certificateRequest))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/x-pem-file;charset=UTF-8"))
                .andReturn();
        String content = result.getResponse().getContentAsString();
        X509CertificateHolder certificateHolder = CertificateEncodingUtils.decodeFromPem(content, X509CertificateHolder.class);
        X509Certificate issuedCertificate = CertificateEncodingUtils.toX509Certificate(certificateHolder);
        String certificateRevokeRequest = """
                {
                  "serial_number": "%s",
                  "reason": 9
                }""".formatted(issuedCertificate.getSerialNumber().toString(10));
        result = mockMvc.perform(put("/v1/internal/revoke/access2")
                        .header("X-API-KEY", "junit-api-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(certificateRevokeRequest))
                .andExpect(status().isNoContent())
                .andReturn();
        result = mockMvc.perform(get("/v1/certs/intermediates/access2.crl"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pkix-crl"))
                .andReturn();
        byte[] crlContent = result.getResponse().getContentAsByteArray();
        X509CRLHolder crl = new X509CRLHolder(crlContent);
        assertAll(
                () -> assertEquals(1, crl.getRevokedCertificates().size()),
                () -> assertNotNull(crl.getRevokedCertificate(issuedCertificate.getSerialNumber()))
        );
    }

}
