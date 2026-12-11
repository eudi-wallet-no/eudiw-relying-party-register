package no.eudiw.rp.register.api.v2;

import no.eudiw.rp.register.domain.Entitlement;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.integrations.certificateservice.CertificateServiceClient;
import no.eudiw.rp.register.repository.EntitlementRepository;
import no.eudiw.rp.register.repository.RelyingPartyInstanceRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyServiceRepository;
import no.eudiw.rp.register.testdata.TestDataGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("junit")
abstract class V2ApiIntegrationTestSupport {

    protected static final String API_KEY_HEADER = "X-API-KEY";
    protected static final String API_KEY = "junit-api-key";
    protected static final String RELYING_PARTY = """
        {"tradeName":"Updated party","isPSB":false,"country":"NO",
         "legalPerson":{"legalName":["Legal name"],"establishedByLaw":[]},
         "identifier":[{"type":"EUID","identifier":"NO-123"}],
         "policy":[{"type":"PrivacyPolicy","policyURI":"https://example.test/privacy"}],
         "email":["contact@example.test"]}
        """;
    protected static final String RELYING_PARTY_SERVICE = """
        {"serviceTradeName":"Test service","serviceIdentifier":"service-1",
         "supportURI":"https://example.test/support",
         "srvDescription":[{"lang":"en","content":"Test service"}],
         "isIntermediary":false}
        """;
    protected static final String RELYING_PARTY_INSTANCE = """
        {"relyingPartyEntitlements":[]}
        """;
    protected static final String PRIVACY_STATEMENT_TYPE = "http://data.europa.eu/eudi/policy/privacy-statement";
    protected static final String INTENDED_USE = """
        {"purpose":[{"lang":"en","content":"Verify identity"}],
         "privacyPolicy":[{"type":"http://data.europa.eu/eudi/policy/privacy-statement","policyURI":"https://example.test/privacy"}],
         "credentials":[{"format":"dc+sd-jwt","meta":{"vct_values":["urn:example:pid"]},
                         "claims":[{"path":["given_name"]}]}]}
        """;

    protected static final String MDOC_INTENDED_USE = """
        {"purpose":[{"lang":"en","content":"Verify identity"}],
         "privacyPolicy":[{"type":"http://data.europa.eu/eudi/policy/privacy-statement","policyURI":"https://example.test/privacy"}],
         "credentials":[{"format":"mso_mdoc","displayName":"Driving licence",
                         "meta":{"doctype":"org.iso.18013.5.1.mDL"},
                         "claims":[{"path":["org.iso.18013.5.1","given_name"]}]}]}
        """;

    @Autowired
    protected MockMvc mockMvc;
    @Autowired
    protected ObjectMapper objectMapper;
    @Autowired
    protected WalletRelyingPartyRepository relyingPartyRepository;
    @Autowired
    protected WalletRelyingPartyServiceRepository relyingPartyServiceRepository;
    @Autowired
    protected RelyingPartyInstanceRepository relyingPartyInstanceRepository;
    @Autowired
    protected EntitlementRepository entitlementRepository;
    @Autowired
    protected PlatformTransactionManager transactionManager;
    @Autowired
    protected JdbcTemplate jdbcTemplate;
    @Autowired
    protected EntityManagerFactory entityManagerFactory;
    @MockitoBean
    protected CertificateServiceClient certificateServiceClient;

    protected Entitlement testEntitlement;
    protected Entitlement secondTestEntitlement;

    @BeforeEach
    void clearRegistrations() {
        clearRegistrationData();
    }

    @AfterEach
    void removeTestEntitlements() {
        if (testEntitlement == null && secondTestEntitlement == null) {
            return;
        }

        clearRegistrationData();

        if (testEntitlement != null) {
            entitlementRepository.delete(testEntitlement);
        }

        if (secondTestEntitlement != null) {
            entitlementRepository.delete(secondTestEntitlement);
        }
    }

    protected void clearRegistrationData() {
        relyingPartyInstanceRepository.deleteAll();
        relyingPartyRepository.deleteAll();
    }

    protected void assertRejectedServiceEntitlementsChange(String body) throws Exception {
        Registration registration = createRegistration();
        testEntitlement = entitlementRepository.saveAndFlush(
            new Entitlement("urn:test:issuer", true, "Issuer"));

        request(patch(registration.relyingPartyServicePath() + "/entitlements"), body)
            .andExpect(status().isBadRequest());
    }

    protected void registerServiceEntitlements(Registration registration, String... entitlements) throws Exception {
        JsonNode service = read(get(registration.relyingPartyServicePath()));
        List<String> roles = new ArrayList<>();
        service.get("entitlements").forEach(role -> roles.add(role.asString()));
        roles.addAll(List.of(entitlements));
        ObjectNode body = (ObjectNode) objectMapper.readTree(RELYING_PARTY_SERVICE);
        body.set("entitlements", objectMapper.valueToTree(roles.stream().distinct().toList()));
        read(put(registration.relyingPartyServicePath()), body.toString());
    }

    protected void setServiceIssuerUrl(Registration registration, String entitlement, String credentialIssuerUrl) throws Exception {
        read(patch(registration.relyingPartyServicePath() + "/credential-issuer-urls"),
            "[{\"entitlement\":\"" + entitlement + "\",\"credentialIssuerUrl\":"
                + (credentialIssuerUrl == null ? "null" : "\"" + credentialIssuerUrl + "\"") + "}]");
    }

    protected void setOrgno(Registration registration, String orgno) {
        var relyingParty = relyingPartyRepository.findById(UUID.fromString(registration.relyingPartyId())).orElseThrow();
        relyingParty.setOrgno(orgno);
        relyingPartyRepository.saveAndFlush(relyingParty);
    }

    protected void revokeParty(String relyingPartyId) {
        var relyingParty = relyingPartyRepository.findById(UUID.fromString(relyingPartyId)).orElseThrow();
        relyingParty.revoke();
        relyingPartyRepository.saveAndFlush(relyingParty);
    }

    protected void suspendService(Registration registration) {
        jdbcTemplate.update(
            "UPDATE wallet_relying_party_service SET status = ?, suspended_at = ? WHERE id = ?",
            WalletRelyingPartyService.STATUS_SUSPENDED, LocalDate.now(ZoneOffset.UTC), registration.relyingPartyServiceId());
    }

    protected void clearIntendedUseRevocation(Registration registration, String intendedUseId) {
        jdbcTemplate.update(
            "UPDATE wallet_relying_party_service_intended_use SET revoked_at = NULL "
                + "WHERE id = ? AND wallet_relying_party_service_id = ?",
            intendedUseId, registration.relyingPartyServiceId());
    }

    protected Registration createRegistration() throws Exception {
        String relyingPartyId = read(post("/v2/relying-parties"), "{\"orgno\":\"" + TestDataGenerator.generateValidOrgno() + "\"}")
            .get("id").asString();
        String relyingPartyServiceId = read(post("/v2/relying-parties/" + relyingPartyId + "/services"), RELYING_PARTY_SERVICE)
            .get("id").asString();
        String relyingPartyInstanceId = read(post("/v2/services/" + relyingPartyServiceId + "/instances"), RELYING_PARTY_INSTANCE)
            .get("id").asString();
        return new Registration(relyingPartyId, relyingPartyServiceId, relyingPartyInstanceId);
    }

    protected ResultActions request(MockHttpServletRequestBuilder builder) throws Exception {
        return mockMvc.perform(builder.header(API_KEY_HEADER, API_KEY));
    }

    protected ResultActions request(MockHttpServletRequestBuilder builder, String content) throws Exception {
        return request(builder.contentType(MediaType.APPLICATION_JSON).content(content));
    }

    protected JsonNode read(MockHttpServletRequestBuilder builder) throws Exception {
        return read(request(builder));
    }

    protected JsonNode read(MockHttpServletRequestBuilder builder, String content) throws Exception {
        return read(request(builder, content));
    }

    protected JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }


    protected record Registration(String relyingPartyId, String relyingPartyServiceId, String relyingPartyInstanceId) {
        String relyingPartyPath() { return "/v2/relying-parties/" + relyingPartyId; }
        String informationPath() { return relyingPartyPath(); }
        String relyingPartyServicePath() { return "/v2/services/" + relyingPartyServiceId; }
        String relyingPartyInstancePath() { return "/v2/instances/" + relyingPartyInstanceId; }
        String intendedUsesPath() { return relyingPartyServicePath() + "/intended-uses"; }
        List<String> resourcePaths() { return List.of(relyingPartyPath(), relyingPartyServicePath(), relyingPartyInstancePath()); }
    }
}
