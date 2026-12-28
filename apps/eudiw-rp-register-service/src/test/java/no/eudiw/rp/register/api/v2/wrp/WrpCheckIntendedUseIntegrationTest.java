package no.eudiw.rp.register.api.v2.wrp;

import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import no.eudiw.rp.register.domain.Credential;
import no.eudiw.rp.register.domain.Identifier;
import no.eudiw.rp.register.domain.IntendedUse;
import no.eudiw.rp.register.domain.MultiLangString;
import no.eudiw.rp.register.domain.Policy;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.repository.IntendedUseRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyRepository;
import no.eudiw.rp.register.service.RelyingPartyService;
import no.eudiw.rp.register.testdata.EntityGenerator;
import no.eudiw.rp.register.testdata.TestDataGenerator;
import no.idporten.lib.keystore.KeyProvider;
import no.idporten.lib.keystore.KeystoreManager;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("junit")
class WrpCheckIntendedUseIntegrationTest {

    private static final String JWKS_URL = "https://registry.example.test/wrp/jwks";
    private static KeyPair signingKeyPair;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WalletRelyingPartyRepository walletRelyingPartyRepository;

    @Autowired
    private IntendedUseRepository intendedUseRepository;

    @Autowired
    private RelyingPartyService relyingPartyService;

    @MockitoBean
    private KeystoreManager keystoreManager;

    @BeforeAll
    static void generateSigningKey() throws Exception {
        KeyPairGenerator keyPairGenerator = KeyPairGenerator.getInstance("EC");
        keyPairGenerator.initialize(new ECGenParameterSpec("secp256r1"));
        signingKeyPair = keyPairGenerator.generateKeyPair();
    }

    @BeforeEach
    void clearRepositoryAndConfigureSigner() {
        walletRelyingPartyRepository.deleteAll();

        KeyProvider keyProvider = mock(KeyProvider.class);
        when(keyProvider.privateKey()).thenReturn(signingKeyPair.getPrivate());
        when(keyProvider.publicKey()).thenReturn(signingKeyPair.getPublic());
        when(keystoreManager.getKeyProvider("wrp-signing")).thenReturn(keyProvider);
    }

    @Test
    @DisplayName("Return signed true for currently valid intended use")
    void returnsSignedTrueForCurrentlyValidIntendedUse() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        storeIntendedUses(List.of(
            intendedUse("age-check", today.minusDays(1), null),
            intendedUse("future-revocation", today.minusDays(1), today.plusDays(1))
        ));

        assertEquals(Boolean.TRUE, signedResult("age-check").get("isRegistered"));
        assertEquals(Boolean.TRUE, signedResult("future-revocation").get("isRegistered"));
    }

    @Test
    @DisplayName("Return signed false for revoked or not yet valid intended use")
    void returnsSignedFalseForRevokedOrNotYetValidIntendedUse() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        storeIntendedUses(List.of(
            intendedUse("revoked-use", today.minusDays(2), today),
            intendedUse("future-use", today.plusDays(1), null)
        ));

        assertEquals(Boolean.FALSE, signedResult("revoked-use").get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult("future-use").get("isRegistered"));
    }

    @Test
    @DisplayName("Should revoke intended uses and preserve existing dates when a service is revoked")
    void shouldRevokeServiceIntendedUsesAndPreserveExistingDates() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate existingRevocationDate = today.minusDays(1);
        IntendedUse activeIntendedUse = intendedUse("active-service-use", today.minusDays(1), null);
        IntendedUse previouslyRevokedIntendedUse =
            intendedUse("revoked-service-use", today.minusDays(2), existingRevocationDate);
        WalletRelyingParty party = storeIntendedUses(
            List.of(activeIntendedUse, previouslyRevokedIntendedUse), List.of(), "test-service");
        var serviceId = party.getServices().getFirst().getId();

        relyingPartyService.revokeRelyingPartyService(serviceId);

        assertEquals(Boolean.FALSE, signedResult("active-service-use").get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult("revoked-service-use").get("isRegistered"));
        assertNotNull(intendedUseRepository.findById(activeIntendedUse.getId()).orElseThrow().getRevokedAt());
        assertEquals(
            existingRevocationDate.toString(),
            intendedUseRepository.findById(previouslyRevokedIntendedUse.getId()).orElseThrow().getRevokedAt());
    }

    @Test
    @DisplayName("Should revoke intended uses and preserve existing dates when a party is revoked")
    void shouldRevokePartyIntendedUsesAndPreserveExistingDates() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate existingRevocationDate = today.minusDays(1);
        IntendedUse activeIntendedUse = intendedUse("active-party-use", today.minusDays(1), null);
        IntendedUse previouslyRevokedIntendedUse =
            intendedUse("revoked-party-use", today.minusDays(2), existingRevocationDate);
        WalletRelyingParty party = storeIntendedUses(
            List.of(activeIntendedUse, previouslyRevokedIntendedUse), List.of(), "test-service");

        relyingPartyService.revokeRelyingParty(party.getId());

        assertEquals(Boolean.FALSE, signedResult("active-party-use").get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult("revoked-party-use").get("isRegistered"));
        assertNotNull(intendedUseRepository.findById(activeIntendedUse.getId()).orElseThrow().getRevokedAt());
        assertEquals(
            existingRevocationDate.toString(),
            intendedUseRepository.findById(previouslyRevokedIntendedUse.getId()).orElseThrow().getRevokedAt());
    }

    @Test
    @DisplayName("Return signed true when a valid replacement has the same identifier as revoked history")
    void validReplacementWinsOverRevokedHistoryWithTheSameIdentifier() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        storeIntendedUses(List.of(
            intendedUse("replacement-use", today.minusDays(2), today),
            intendedUse("replacement-use", today, null)
        ));

        assertEquals(Boolean.TRUE, signedResult("replacement-use").get("isRegistered"));
    }

    @Test
    @DisplayName("Return signed false when no exact intended use identifier matches")
    void returnsSignedFalseWhenNoExactIntendedUseIdentifierMatches() throws Exception {
        storeIntendedUses(List.of(intendedUse(
            "case-sensitive-use", LocalDate.now(ZoneOffset.UTC).minusDays(1), null)));

        for (String identifier : List.of("unknown-use", "CASE-SENSITIVE-USE")) {
            assertEquals(
                Boolean.FALSE,
                signedResult(Map.of("intendedUseIdentifier", identifier)).get("isRegistered"));
        }
    }

    @Test
    @DisplayName("Return not found only when the supplied WRP identifier is unknown")
    void returnsNotFoundOnlyWhenTheSuppliedWrpIdentifierIsUnknown() throws Exception {
        WalletRelyingParty party = storeIntendedUses(
            List.of(intendedUse("registered-use", LocalDate.now(ZoneOffset.UTC).minusDays(1), null)),
            List.of(),
            "test-service");

        mockMvc.perform(get("/wrp/check-intended-use")
                .param("identifier", "unknown-identifier")
                .param("intendedUseIdentifier", "registered-use"))
            .andExpect(status().isNotFound());

        assertEquals(Boolean.FALSE, signedResult(Map.of(
            "identifier", party.getOrgno(),
            "intendedUseIdentifier", "unknown-use"
        )).get("isRegistered"));
    }

    @Test
    @DisplayName("Filter valid intended uses by party and service identifiers")
    void filtersValidIntendedUsesByPartyAndServiceIdentifiers() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        WalletRelyingParty party = storeIntendedUses(
            List.of(
                intendedUse("scoped-use", today.minusDays(1), null),
                intendedUse("revoked-scoped-use", today.minusDays(2), today)
            ),
            List.of(new Identifier("urn:example:euid", "EXAMPLE-EUID-123")),
            "service-one");
        storeIntendedUses(
            List.of(intendedUse("other-use", today.minusDays(1), null)),
            List.of(new Identifier("urn:example:euid", "OTHER-EUID-456")),
            "other-service");

        assertEquals(Boolean.TRUE, signedResult(Map.of("identifier", party.getOrgno())).get("isRegistered"));
        assertEquals(
            Boolean.TRUE, signedResult(Map.of("identifier", "EXAMPLE-EUID-123")).get("isRegistered"));
        assertEquals(Boolean.TRUE, signedResult(Map.of("serviceIdentifier", "service-one")).get("isRegistered"));
        assertEquals(Boolean.TRUE, signedResult(Map.of(
            "identifier", "EXAMPLE-EUID-123",
            "serviceIdentifier", "service-one",
            "intendedUseIdentifier", "scoped-use"
        )).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of(
            "identifier", "EXAMPLE-EUID-123",
            "serviceIdentifier", "service-one",
            "intendedUseIdentifier", "revoked-scoped-use"
        )).get("isRegistered"));

        for (Map<String, String> filters : List.of(
            Map.of("serviceIdentifier", "SERVICE-ONE"),
            Map.of("identifier", "EXAMPLE-EUID-123", "serviceIdentifier", "other-service"),
            Map.of("serviceIdentifier", "service-one", "intendedUseIdentifier", "other-use"),
            Map.of(
                "identifier", "EXAMPLE-EUID-123",
                "serviceIdentifier", "other-service",
                "intendedUseIdentifier", "other-use")
        )) {
            assertEquals(Boolean.FALSE, signedResult(filters).get("isRegistered"));
        }
        for (String unknownIdentifier : List.of("NO-SUCH-ORG", "example-euid-123")) {
            mockMvc.perform(get("/wrp/check-intended-use")
                    .param("identifier", unknownIdentifier))
                .andExpect(status().isNotFound());
        }
    }

    @Test
    @DisplayName("Filter intended uses by credential format and claim path")
    void filtersIntendedUsesByCredentialFormatAndClaimPath() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        IntendedUse formatOnly = intendedUse("format-only", today.minusDays(1), null);
        formatOnly.setCredentials(List.of(credential("dc+sd-jwt", "urn:pid", "birthdate")));
        IntendedUse pathOnly = intendedUse("path-only", today.minusDays(1), null);
        pathOnly.setCredentials(List.of(credential("mso_mdoc", "org.iso.18013.5.1", "license")));
        IntendedUse sameUseDifferentCredentials =
            intendedUse("same-use-different-credentials", today.minusDays(1), null);
        sameUseDifferentCredentials.setCredentials(List.of(
            credential("dc+sd-jwt", "urn:pid", "birthdate"),
            credential("mso_mdoc", "org.iso.18013.5.1", "license")
        ));
        storeIntendedUses(List.of(formatOnly, pathOnly, sameUseDifferentCredentials));

        assertEquals(Boolean.TRUE, signedResult(Map.of(
            "credentialFormat", "dc+sd-jwt",
            "claimPath", "birthdate"
        )).get("isRegistered"));
        assertEquals(Boolean.TRUE, signedResult(Map.of(
            "credentialFormat", "dc+sd-jwt",
            "claimPath", "license",
            "intendedUseIdentifier", "same-use-different-credentials"
        )).get("isRegistered"));
        assertEquals(Boolean.TRUE, signedResult(Map.of("claimPath", "birthdate")).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of(
            "credentialFormat", "dc+sd-jwt",
            "claimPath", "license",
            "intendedUseIdentifier", "format-only"
        )).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of(
            "credentialFormat", "dc+sd-jwt",
            "claimPath", "license",
            "intendedUseIdentifier", "path-only"
        )).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of("credentialFormat", "DC+SD-JWT")).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of("claimPath", "Birthdate")).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of("claimPath", "birth")).get("isRegistered"));
    }

    @Test
    @DisplayName("Filter intended uses by credential meta and policy")
    void filtersIntendedUsesByCredentialMetaAndPolicy() throws Exception {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        String matchingPolicy = "https://example.test/privacy/matching";
        String wrpOnlyPolicy = "https://example.test/privacy/wrp-only";

        IntendedUse vctUse = intendedUse("vct-use", today.minusDays(1), null);
        vctUse.setCredentials(List.of(credentialWithMeta(
            Map.of("vct_values", List.of("urn:example:pid", "urn:example:mdl")))));
        IntendedUse doctypeUse = intendedUse("doctype-use", today.minusDays(1), null);
        doctypeUse.setCredentials(List.of(credentialWithMeta(
            Map.of("doctype", "org.iso.18013.5.1"))));
        IntendedUse matchingUse = intendedUse("matching-use", today.minusDays(1), null);
        matchingUse.setCredentials(List.of(credentialWithMeta(
            Map.of("vct_values", List.of("urn:example:pid")))));
        matchingUse.setPrivacyPolicy(List.of(new Policy("PrivacyStatement", matchingPolicy)));
        IntendedUse metadataOnlyUse = intendedUse("metadata-only-use", today.minusDays(1), null);
        metadataOnlyUse.setCredentials(List.of(credentialWithMeta(
            Map.of("vct_values", List.of("urn:example:pid")))));
        IntendedUse policyOnlyUse = intendedUse("policy-only-use", today.minusDays(1), null);
        policyOnlyUse.setCredentials(List.of(credentialWithMeta(
            Map.of("vct_values", List.of("urn:example:other")))));
        policyOnlyUse.setPrivacyPolicy(List.of(new Policy("PrivacyStatement", matchingPolicy)));

        WalletRelyingParty party = storeIntendedUses(
            List.of(vctUse, doctypeUse, matchingUse, metadataOnlyUse, policyOnlyUse),
            List.of(),
            "test-service");
        party.setPolicy(List.of(new Policy("DataProtection", wrpOnlyPolicy)));
        walletRelyingPartyRepository.saveAndFlush(party);

        assertEquals(Boolean.TRUE, signedResult(Map.of(
            "credentialMeta", "urn:example:pid",
            "intendedUseIdentifier", "vct-use"
        )).get("isRegistered"));
        assertEquals(Boolean.TRUE, signedResult(Map.of(
            "credentialMeta", "org.iso.18013.5.1",
            "intendedUseIdentifier", "doctype-use"
        )).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of(
            "credentialMeta", "URN:EXAMPLE:PID",
            "intendedUseIdentifier", "vct-use"
        )).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of(
            "credentialMeta", "urn:example:pi",
            "intendedUseIdentifier", "vct-use"
        )).get("isRegistered"));
        assertEquals(Boolean.TRUE, signedResult(Map.of(
            "policy", matchingPolicy,
            "intendedUseIdentifier", "matching-use"
        )).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of(
            "policy", "https://example.test/privacy/other",
            "intendedUseIdentifier", "matching-use"
        )).get("isRegistered"));
        assertEquals(Boolean.TRUE, signedResult(Map.of(
            "credentialMeta", "urn:example:pid",
            "policy", matchingPolicy,
            "intendedUseIdentifier", "matching-use"
        )).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of(
            "credentialMeta", "urn:example:pid",
            "policy", matchingPolicy,
            "intendedUseIdentifier", "metadata-only-use"
        )).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of(
            "credentialMeta", "urn:example:pid",
            "policy", matchingPolicy,
            "intendedUseIdentifier", "policy-only-use"
        )).get("isRegistered"));
        assertEquals(Boolean.FALSE, signedResult(Map.of(
            "identifier", party.getOrgno(),
            "policy", wrpOnlyPolicy
        )).get("isRegistered"));
    }

    @Test
    @DisplayName("Reject empty, blank, repeated and unsupported filters")
    void rejectsEmptyBlankRepeatedAndNotYetSupportedFilters() throws Exception {
        mockMvc.perform(get("/wrp/check-intended-use"))
            .andExpect(status().isBadRequest());
        for (String parameter : List.of(
            "identifier", "serviceIdentifier", "intendedUseIdentifier",
            "credentialFormat", "claimPath", "credentialMeta", "policy")) {
            mockMvc.perform(get("/wrp/check-intended-use").param(parameter, " "))
                .andExpect(status().isBadRequest());
            mockMvc.perform(get("/wrp/check-intended-use").param(parameter, "one", "two"))
                .andExpect(status().isBadRequest());
        }
        mockMvc.perform(get("/wrp/check-intended-use")
                .param("intendedUseIdentifier", "one", "two"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp/check-intended-use").param("unknownFilter", "value"))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Document the check route and supported filter")
    void documentsTheCheckRouteAndSupportedFilter() throws Exception {
        mockMvc.perform(get("/v3/api-docs/WRP"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("\"/wrp/check-intended-use\"")))
            .andExpect(content().string(containsString("\"name\":\"identifier\"")))
            .andExpect(content().string(containsString("\"name\":\"serviceIdentifier\"")))
            .andExpect(content().string(containsString("serviceIdentifier")))
            .andExpect(content().string(containsString("intendedUseIdentifier")))
            .andExpect(content().string(containsString("\"name\":\"credentialFormat\"")))
            .andExpect(content().string(containsString("\"name\":\"claimPath\"")))
            .andExpect(content().string(containsString(
                "Exact, case-sensitive match against any string element of a credential claim path")))
            .andExpect(content().string(containsString("\"name\":\"credentialMeta\"")))
            .andExpect(content().string(containsString("\"name\":\"policy\"")))
            .andExpect(content().string(containsString("policy matches only the")))
            .andExpect(content().string(containsString("no matching IntendedUse returns data.isRegistered=false")))
            .andExpect(content().string(containsString("The supplied WRP identifier does not exist")));
    }

    private Map<?, ?> signedResult(String identifier) throws Exception {
        return signedResult(Map.of("intendedUseIdentifier", identifier));
    }

    private Map<?, ?> signedResult(Map<String, String> filters) throws Exception {
        var request = get("/wrp/check-intended-use");
        filters.forEach((name, value) -> request.param(name, value));
        MvcResult result = mockMvc.perform(request)
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.parseMediaType("application/jwt")))
            .andExpect(header().string("x-jku-url", JWKS_URL))
            .andReturn();

        JWSObject jws = JWSObject.parse(result.getResponse().getContentAsString());
        assertEquals("JWT", jws.getHeader().getType().getType());
        assertEquals("wrp-test-key", jws.getHeader().getKeyID());
        assertTrue(jws.verify(new ECDSAVerifier((ECPublicKey) signingKeyPair.getPublic())));

        Map<String, Object> payload = jws.getPayload().toJSONObject();
        assertEquals("https://registry.example.test", payload.get("iss"));
        assertTrue(((Number) payload.get("iat")).longValue() > 0);
        assertFalse(payload.containsKey("pagination"));
        Map<?, ?> data = (Map<?, ?>) payload.get("data");
        assertFalse(data.containsKey("details"));
        return data;
    }

    private void storeIntendedUses(List<IntendedUse> intendedUses) {
        storeIntendedUses(intendedUses, List.of(), "test-service");
    }

    private WalletRelyingParty storeIntendedUses(
        List<IntendedUse> intendedUses,
        List<Identifier> identifiers,
        String serviceIdentifier
    ) {
        WalletRelyingParty party = EntityGenerator.generateWalletRelyingParty(1);
        party.setOrgno(TestDataGenerator.generateValidOrgno());
        party.setIdentifier(identifiers);
        var service = party.getServices().getFirst();
        service.setServiceIdentifier(serviceIdentifier);
        service.setIntendedUses(intendedUses);
        walletRelyingPartyRepository.saveAndFlush(party);
        return party;
    }

    private IntendedUse intendedUse(String identifier, LocalDate createdAt, LocalDate revokedAt) {
        return new IntendedUse(
            identifier,
            createdAt.toString(),
            revokedAt == null ? null : revokedAt.toString(),
            List.of(new MultiLangString("en", "Age verification")),
            List.of(new Policy("PrivacyStatement", "https://example.test/privacy"))
        );
    }

    private Credential credential(String format, String... claimPath) {
        return new Credential(
            format,
            Map.of("vct_values", List.of("urn:example:pid")),
            List.of(Map.of("path", Arrays.asList(claimPath)))
        );
    }

    private Credential credentialWithMeta(Map<String, Object> meta) {
        return new Credential("dc+sd-jwt", meta, List.of(Map.of("path", List.of("claim"))));
    }
}
