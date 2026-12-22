package no.eudiw.rp.register.api.v2.wrp;

import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import jakarta.persistence.EntityManagerFactory;
import no.eudiw.rp.register.domain.Credential;
import no.eudiw.rp.register.domain.Identifier;
import no.eudiw.rp.register.domain.IntendedUse;
import no.eudiw.rp.register.domain.LegalPerson;
import no.eudiw.rp.register.domain.MultiLangString;
import no.eudiw.rp.register.domain.Policy;
import no.eudiw.rp.register.domain.ProvidedAttestation;
import no.eudiw.rp.register.domain.ServiceReference;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyInstance;
import no.eudiw.rp.register.repository.WalletRelyingPartyRepository;
import no.eudiw.rp.register.testdata.EntityGenerator;
import no.eudiw.rp.register.testdata.TestDataGenerator;
import no.idporten.lib.keystore.KeyProvider;
import no.idporten.lib.keystore.KeystoreManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("junit")
class WrpByIdentifierIntegrationTest {

    private static final String JWKS_URL = "https://registry.example.test/wrp/jwks";
    private static KeyPair signingKeyPair;

    @Autowired
    private MockMvc mockMvc;

    @LocalServerPort
    private int port;

    @Autowired
    private WalletRelyingPartyRepository walletRelyingPartyRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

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
    @DisplayName("Find a party by organization number and additional identifier and return a signed response")
    void findsPartyByOrgnoAndAdditionalIdentifierAndReturnsSignedResponse() throws Exception {
        String orgno = TestDataGenerator.generateValidOrgno();
        String additionalIdentifier = "EXAMPLE-EUID-123";
        WalletRelyingParty walletRelyingParty = EntityGenerator.generateWalletRelyingParty(1);
        walletRelyingParty.setOrgno(orgno);
        walletRelyingParty.setIdentifier(List.of(new Identifier("urn:example:euid", additionalIdentifier)));
        walletRelyingParty.setPostalAddress(List.of("Private address"));
        WalletRelyingPartyService relyingPartyService = walletRelyingParty.getServices().getFirst();
        IntendedUse intendedUse = new IntendedUse(
            "intended-use-1",
            "2026-01-01",
            null,
            List.of(new MultiLangString("en", "Account opening")),
            List.of(new Policy("http://data.europa.eu/eudi/policy/privacy-statement", "https://example.test/privacy"))
        );
        intendedUse.setCredentials(List.of(new Credential(
            "mso_mdoc",
            Map.of("doctype", "org.iso.18013-5.1.mDL"),
            List.of(Map.of("path", List.of("org.iso.18013.5.1", "family_name")))
        )));
        relyingPartyService.setIntendedUses(List.of(intendedUse));
        walletRelyingPartyRepository.saveAndFlush(walletRelyingParty);

        assertSignedWrpResponse(orgno, walletRelyingParty, additionalIdentifier);
        assertSignedWrpResponse(additionalIdentifier, walletRelyingParty, additionalIdentifier);
    }

    @Test
    @DisplayName("Should include WRP and service lifecycle data in signed read responses")
    void shouldIncludeWrpAndServiceLifecycleDataInSignedReadResponses() throws Exception {
        WalletRelyingParty relyingParty = partyNamed("Lifecycle date party");
        WalletRelyingPartyService activeService = relyingParty.getServices().getFirst();
        WalletRelyingPartyService suspendedService =
            new WalletRelyingPartyService("Suspended service", relyingParty, List.of());
        WalletRelyingPartyService revokedService =
            new WalletRelyingPartyService("Revoked service", relyingParty, List.of());
        revokedService.revoke();
        relyingParty.setServices(List.of(activeService, suspendedService, revokedService));
        walletRelyingPartyRepository.saveAndFlush(relyingParty);
        LocalDate suspendedAt = LocalDate.now(ZoneOffset.UTC);
        suspendService(suspendedService, suspendedAt);
        LocalDate revokedAt = LocalDate.now(ZoneOffset.UTC);
        jdbcTemplate.update(
            "UPDATE wallet_relying_party SET revoked_at = ? WHERE id = ?",
            java.sql.Date.valueOf(revokedAt),
            relyingParty.getId()
        );

        JWSObject byIdentifier = JWSObject.parse(mockMvc.perform(
                get("/wrp/{identifier}", relyingParty.getOrgno()))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString());
        Map<?, ?> singleResult = (Map<?, ?>) byIdentifier.getPayload().toJSONObject().get("data");
        assertEquals(relyingParty.getCreatedAt().toString(), singleResult.get("createdAt"));
        assertEquals(revokedAt.toString(), singleResult.get("revokedAt"));
        assertServiceLifecycleFields(singleResult, activeService);
        assertSuspendedServiceLifecycleFields(singleResult, suspendedService, suspendedAt);
        assertServiceLifecycleFields(singleResult, revokedService);

        Map<?, ?> collectionResult = (Map<?, ?>) ((List<?>) getCollectionPage(
            null, null, Map.of("identifier", relyingParty.getOrgno()))
            .getPayload().toJSONObject().get("data")).getFirst();
        assertEquals(relyingParty.getCreatedAt().toString(), collectionResult.get("createdAt"));
        assertEquals(revokedAt.toString(), collectionResult.get("revokedAt"));
        assertServiceLifecycleFields(collectionResult, activeService);
        assertSuspendedServiceLifecycleFields(collectionResult, suspendedService, suspendedAt);
        assertServiceLifecycleFields(collectionResult, revokedService);
    }

    @Test
    @DisplayName("Return not found for unknown identifier")
    void returnsNotFoundForUnknownIdentifier() throws Exception {
        mockMvc.perform(get("/wrp/{identifier}", "unknown-identifier"))
            .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Return an empty signed collection when no parties are registered")
    void returnsAnEmptySignedCollectionWhenNoPartiesAreRegistered() throws Exception {
        JWSObject jws = getCollectionPage(null, null);
        Map<String, Object> payload = jws.getPayload().toJSONObject();

        assertEquals("https://registry.example.test", payload.get("iss"));
        assertTrue(((Number) payload.get("iat")).longValue() > 0);
        assertTrue(((List<?>) payload.get("data")).isEmpty());
        Map<?, ?> pagination = (Map<?, ?>) payload.get("pagination");
        assertFalse((Boolean) pagination.get("has_next_page"));
        assertFalse(pagination.containsKey("next_cursor"));
    }

    @Test
    @DisplayName("Paginate the collection using the default limit")
    void paginatesTheCollectionUsingTheDefaultLimit() throws Exception {
        List<WalletRelyingParty> parties = new ArrayList<>();
        for (int index = 0; index < 21; index++) {
            parties.add(partyNamed("Collection Party " + index));
        }
        walletRelyingPartyRepository.saveAllAndFlush(parties);

        JWSObject firstPage = getCollectionPage(null, null);
        Map<String, Object> firstPayload = firstPage.getPayload().toJSONObject();
        List<?> firstData = (List<?>) firstPayload.get("data");
        Map<?, ?> firstPagination = (Map<?, ?>) firstPayload.get("pagination");

        assertEquals(20, firstData.size());
        assertTrue((Boolean) firstPagination.get("has_next_page"));
        assertTrue(firstPagination.get("next_cursor") instanceof String);
        JWSObject secondPage = getCollectionPage(
            null, (String) firstPagination.get("next_cursor"));
        Map<String, Object> secondPayload = secondPage.getPayload().toJSONObject();
        List<?> secondData = (List<?>) secondPayload.get("data");
        Map<?, ?> secondPagination = (Map<?, ?>) secondPayload.get("pagination");

        assertEquals(1, secondData.size());
        assertFalse((Boolean) secondPagination.get("has_next_page"));
        assertFalse(secondPagination.containsKey("next_cursor"));
        Set<String> tradeNames = new HashSet<>();
        firstData.forEach(item -> tradeNames.add((String) ((Map<?, ?>) item).get("tradeName")));
        secondData.forEach(item -> tradeNames.add((String) ((Map<?, ?>) item).get("tradeName")));
        assertEquals(21, tradeNames.size());
    }

    @Test
    @DisplayName("Honor an explicit page limit")
    void honorsAnExplicitPageLimit() throws Exception {
        walletRelyingPartyRepository.saveAllAndFlush(List.of(
            partyNamed("Page One"),
            partyNamed("Page Two"),
            partyNamed("Page Three")
        ));

        JWSObject firstPage = getCollectionPage(2, null);
        Map<?, ?> firstPagination = (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertEquals(2, ((List<?>) firstPage.getPayload().toJSONObject().get("data")).size());
        assertTrue((Boolean) firstPagination.get("has_next_page"));

        JWSObject secondPage = getCollectionPage(null, (String) firstPagination.get("next_cursor"));
        Map<?, ?> secondPagination = (Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination");
        assertEquals(1, ((List<?>) secondPage.getPayload().toJSONObject().get("data")).size());
        assertFalse((Boolean) secondPagination.get("has_next_page"));
    }

    @Test
    @DisplayName("Reject invalid pagination and unsupported filters")
    void rejectsInvalidPaginationAndUnsupportedFilters() throws Exception {
        mockMvc.perform(get("/wrp").param("limit", "0"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("limit", "101"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("limit", "10", "20"))
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("limit must be specified at most once")));
        mockMvc.perform(get("/wrp").param("cursor", "not-a-cursor"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("identifier", "first", "second"))
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("identifier must be specified at most once")));
        mockMvc.perform(get("/wrp").param("identifier", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("legalName", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("legalname", "Legal Alpha"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("serviceIdentifier", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("serviceidentifier", "service-one"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("tradeName", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("tradename", "A trade name"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("policy", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("intendedUseIdentifier", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("claimPath", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("credentialMeta", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("credentialFormat", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("entitlement", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("providedAttestation", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("usesIntermediary", " "))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("isIntermediary", "TRUE"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("isIntermediary", "not-a-boolean"))
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("isIntermediary must be true or false")));
        mockMvc.perform(get("/wrp").param("isIntermediary", "true", "not-a-boolean"))
            .andExpect(status().isBadRequest())
            .andExpect(content().string(containsString("isIntermediary must be specified at most once")));
        mockMvc.perform(get("/wrp").param("isintermediary", "true"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("providedattestation", "https://schemas.example/payment"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("usesintermediary", "intermediary-service"))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/wrp").param("unsupported", "value"))
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Filter collection by identifier and legal name before cursor pagination")
    void filtersCollectionByIdentifierAndLegalNameBeforeCursorPagination() throws Exception {
        WalletRelyingParty first = partyWithSearchData(
            "Filter Match A", "urn:example:shared", "Legal Alpha");
        WalletRelyingParty second = partyWithSearchData(
            "Filter Match B", "urn:example:shared", "Legal Beta");
        WalletRelyingParty third = partyWithSearchData(
            "Filter Match C", "urn:example:other", "Legal Alpha");
        walletRelyingPartyRepository.saveAllAndFlush(List.of(first, second, third));

        assertEquals(
            List.of("Filter Match A"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "identifier", first.getOrgno()
            )))
        );
        assertEquals(
            Set.of("Filter Match A", "Filter Match B"),
            Set.copyOf(collectionTradeNames(getCollectionPage(null, null, Map.of(
                "identifier", "urn:example:shared"
            ))))
        );
        assertEquals(
            Set.of("Filter Match A", "Filter Match C"),
            Set.copyOf(collectionTradeNames(getCollectionPage(null, null, Map.of(
                "legalName", "Legal Alpha"
            ))))
        );
        assertEquals(
            List.of("Filter Match A"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "identifier", "urn:example:shared",
                "legalName", "Legal Alpha"
            )))
        );
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of(
            "identifier", "urn:example:shared",
            "legalName", "Legal Gamma"
        ))).isEmpty());
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of(
            "identifier", "urn:example:sha"
        ))).isEmpty());

        JWSObject firstPage = getCollectionPage(
            1, null, Map.of("identifier", "urn:example:shared"));
        Map<?, ?> firstPagination =
            (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) firstPagination.get("has_next_page"));

        JWSObject secondPage = getCollectionPage(
            1,
            (String) firstPagination.get("next_cursor"),
            Map.of("identifier", "urn:example:shared")
        );
        Map<?, ?> secondPagination =
            (Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination");
        assertFalse((Boolean) secondPagination.get("has_next_page"));
        Set<String> pagedNames = new HashSet<>(collectionTradeNames(firstPage));
        pagedNames.addAll(collectionTradeNames(secondPage));
        assertEquals(Set.of("Filter Match A", "Filter Match B"), pagedNames);
    }

    @Test
    @DisplayName("Filter collection by service identifier and trade name before cursor pagination")
    void filtersCollectionByServiceIdentifierAndTradeNameBeforeCursorPagination() throws Exception {
        WalletRelyingParty wrpNameMatch =
            partyWithSearchData("Shared Trade Name", "urn:example:shared", "Legal Alpha");
        WalletRelyingPartyService matchingService = wrpNameMatch.getServices().getFirst();
        matchingService.setServiceIdentifier("service-one");
        matchingService.setServiceTradeName("Shared Trade Name");
        WalletRelyingPartyService secondMatchingService =
            new WalletRelyingPartyService("Shared Trade Name", wrpNameMatch, List.of());
        secondMatchingService.setServiceIdentifier("service-one-secondary");
        wrpNameMatch.setServices(List.of(matchingService, secondMatchingService));

        WalletRelyingParty serviceNameMatch =
            partyWithSearchData("Other WRP", "urn:example:other", "Legal Alpha");
        WalletRelyingPartyService otherService = serviceNameMatch.getServices().getFirst();
        otherService.setServiceIdentifier("service-two");
        otherService.setServiceTradeName("Shared Trade Name");

        WalletRelyingParty inactiveServiceMatch =
            partyWithSearchData("Inactive Service WRP", "urn:example:inactive", "Legal Beta");
        WalletRelyingPartyService inactiveService = inactiveServiceMatch.getServices().getFirst();
        inactiveService.setServiceIdentifier("inactive-service");
        inactiveService.setServiceTradeName("Shared Trade Name");

        WalletRelyingParty wrpOnlyMatch =
            partyWithSearchData("WRP-only Trade Name", "urn:example:wrp-only", "Legal Gamma");
        walletRelyingPartyRepository.saveAllAndFlush(List.of(
            wrpNameMatch, serviceNameMatch, inactiveServiceMatch, wrpOnlyMatch));
        suspendService(inactiveService);

        assertEquals(
            List.of("Shared Trade Name"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "serviceIdentifier", "service-one"
            )))
        );
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of(
            "serviceIdentifier", "service-one-extra"
        ))).isEmpty());
        assertEquals(
            List.of("Inactive Service WRP"),
            collectionTradeNames(getCollectionPage(null, null, Map.of("serviceIdentifier", "inactive-service")))
        );
        assertEquals(
            List.of("WRP-only Trade Name"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "tradeName", "WRP-only Trade Name"
            )))
        );
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of(
            "tradeName", "WRP-only"
        ))).isEmpty());
        assertEquals(
            List.of("Other WRP"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "identifier", "urn:example:other",
                "legalName", "Legal Alpha",
                "serviceIdentifier", "service-two",
                "tradeName", "Shared Trade Name"
            )))
        );

        JWSObject firstPage = getCollectionPage(
            2, null, Map.of("tradeName", "Shared Trade Name"));
        Map<?, ?> firstPagination =
            (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) firstPagination.get("has_next_page"));
        JWSObject secondPage = getCollectionPage(
            2,
            (String) firstPagination.get("next_cursor"),
            Map.of("tradeName", "Shared Trade Name")
        );
        Map<?, ?> secondPagination =
            (Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination");
        assertFalse((Boolean) secondPagination.get("has_next_page"));
        List<String> pagedNames = new ArrayList<>(collectionTradeNames(firstPage));
        pagedNames.addAll(collectionTradeNames(secondPage));
        assertEquals(
            Set.of("Shared Trade Name", "Other WRP", "Inactive Service WRP"),
            Set.copyOf(pagedNames)
        );
    }

    @Test
    @DisplayName("Isolate service identifier matches without changing other reads")
    void isolatesServiceIdentifierMatchesWithoutChangingOtherReads() throws Exception {
        WalletRelyingParty first = partyWithSearchData("Isolation A", "urn:example:isolation-a", "Isolation Alpha");
        WalletRelyingPartyService matchingService = first.getServices().getFirst();
        matchingService.setServiceIdentifier("isolated-service");
        WalletRelyingPartyService otherService = new WalletRelyingPartyService("Other service", first, List.of());
        otherService.setServiceIdentifier("other-service");
        otherService.setServiceTradeName("Other service trade name");
        first.setServices(List.of(matchingService, otherService));

        WalletRelyingParty second = partyWithSearchData("Isolation B", "urn:example:isolation-b", "Isolation Beta");
        second.getServices().getFirst().setServiceIdentifier("isolated-service");
        WalletRelyingParty inactive = partyNamed("Inactive isolated service");
        inactive.getServices().getFirst().setServiceIdentifier("isolated-service");
        walletRelyingPartyRepository.saveAllAndFlush(List.of(first, second, inactive));
        suspendService(inactive.getServices().getFirst());

        JWSObject firstPage = getCollectionPage(2, null, Map.of("serviceIdentifier", "isolated-service"));
        Map<?, ?> pagination = (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) pagination.get("has_next_page"));
        JWSObject secondPage = getCollectionPage(
            2, (String) pagination.get("next_cursor"), Map.of("serviceIdentifier", "isolated-service"));
        assertFalse((Boolean) ((Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination"))
            .get("has_next_page"));
        Set<String> names = new HashSet<>();
        for (JWSObject page : List.of(firstPage, secondPage)) {
            List<?> data = (List<?>) page.getPayload().toJSONObject().get("data");
            for (Object item : data) {
                Map<?, ?> party = (Map<?, ?>) item;
                names.add((String) party.get("tradeName"));
                List<?> services = (List<?>) party.get("services");
                assertEquals(1, services.size());
                assertEquals("isolated-service", ((Map<?, ?>) services.getFirst()).get("serviceIdentifier"));
            }
        }
        assertEquals(Set.of("Isolation A", "Isolation B", "Inactive isolated service"), names);

        JWSObject combined = getCollectionPage(null, null, Map.of(
            "serviceIdentifier", "isolated-service",
            "tradeName", "Other service trade name"
        ));
        assertEquals(List.of("Isolation A"), collectionTradeNames(combined));
        Map<?, ?> combinedParty = (Map<?, ?>) ((List<?>) combined.getPayload().toJSONObject().get("data"))
            .getFirst();
        List<?> isolatedServices = (List<?>) combinedParty.get("services");
        assertEquals(1, isolatedServices.size());
        assertEquals("isolated-service", ((Map<?, ?>) isolatedServices.getFirst()).get("serviceIdentifier"));
        for (String identifier : List.of("ISOLATED-SERVICE", "isolated-service ", "missing-service")) {
            assertTrue(collectionTradeNames(getCollectionPage(
                null, null, Map.of("serviceIdentifier", identifier))).isEmpty(), identifier);
        }

        JWSObject unisolated = getCollectionPage(null, null, Map.of("identifier", first.getOrgno()));
        Map<?, ?> unisolatedParty = (Map<?, ?>) ((List<?>) unisolated.getPayload().toJSONObject().get("data"))
            .getFirst();
        assertEquals(2, ((List<?>) unisolatedParty.get("services")).size());
        JWSObject byIdentifier = JWSObject.parse(mockMvc.perform(get("/wrp/{identifier}", first.getOrgno()))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        assertTrue(byIdentifier.verify(new ECDSAVerifier((ECPublicKey) signingKeyPair.getPublic())));
        Map<?, ?> byIdentifierParty = (Map<?, ?>) byIdentifier.getPayload().toJSONObject().get("data");
        assertEquals(2, ((List<?>) byIdentifierParty.get("services")).size());
        JWSObject inactiveByIdentifier = JWSObject.parse(mockMvc.perform(
            get("/wrp/{identifier}", inactive.getOrgno()))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        Map<?, ?> inactiveByIdentifierParty =
            (Map<?, ?>) inactiveByIdentifier.getPayload().toJSONObject().get("data");
        assertEquals(1, ((List<?>) inactiveByIdentifierParty.get("services")).size());
    }

    @Test
    @DisplayName("Return signed WRP isolated to the requested service")
    void returnsSignedWrpIsolatedToTheRequestedService() throws Exception {
        WalletRelyingParty party = partyNamed("Service route party");
        WalletRelyingPartyService matchingService = party.getServices().getFirst();
        matchingService.setServiceIdentifier("service-one");
        matchingService.setServiceTradeName("Requested service");
        WalletRelyingPartyService otherService =
            new WalletRelyingPartyService("Other service", party, List.of());
        otherService.setServiceIdentifier("service-two");
        party.setServices(List.of(matchingService, otherService));
        walletRelyingPartyRepository.saveAndFlush(party);
        suspendService(matchingService);

        String token = mockMvc.perform(get(
                "/wrp/{identifier}/services/{serviceIdentifier}", party.getOrgno(), "service-one"))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.parseMediaType("application/jwt")))
            .andExpect(header().string("x-jku-url", JWKS_URL))
            .andReturn()
            .getResponse()
            .getContentAsString();

        JWSObject jws = JWSObject.parse(token);
        assertTrue(jws.verify(new ECDSAVerifier((ECPublicKey) signingKeyPair.getPublic())));
        Map<String, Object> payload = jws.getPayload().toJSONObject();
        Map<?, ?> data = (Map<?, ?>) payload.get("data");
        assertEquals("Service route party", data.get("tradeName"));
        assertFalse(payload.containsKey("pagination"));
        List<?> services = (List<?>) data.get("services");
        assertEquals(1, services.size());
        Map<?, ?> service = (Map<?, ?>) services.getFirst();
        assertEquals("service-one", service.get("serviceIdentifier"));
        assertEquals("Requested service", service.get("serviceTradeName"));
    }

    @Test
    @DisplayName("Return not found when party or service does not match")
    void returnsNotFoundWhenPartyOrServiceDoesNotMatch() throws Exception {
        WalletRelyingParty party = partyNamed("Known service route party");
        party.getServices().getFirst().setServiceIdentifier("known-service");
        walletRelyingPartyRepository.saveAndFlush(party);

        for (String[] path : List.of(
            new String[] {"unknown-party", "known-service"},
            new String[] {party.getOrgno(), "unknown-service"},
            new String[] {party.getOrgno(), "KNOWN-SERVICE"}
        )) {
            mockMvc.perform(get(
                    "/wrp/{identifier}/services/{serviceIdentifier}", path[0], path[1]))
                .andExpect(status().isNotFound());
        }
    }

    @Test
    @DisplayName("Document not found responses for single resource routes")
    void documentsNotFoundResponsesForSingleResourceRoutes() throws Exception {
        mockMvc.perform(get("/v3/api-docs/WRP"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("The Wallet Relying Party does not exist")))
            .andExpect(content().string(containsString("The Wallet Relying Party or service does not exist")));
    }

    @Test
    @DisplayName("Return an explicit server error for duplicate service identifiers")
    void returnsAnExplicitServerErrorForDuplicateServiceIdentifiers() throws Exception {
        WalletRelyingParty party = partyNamed("Duplicate service route party");
        party.getServices().getFirst().setServiceIdentifier("duplicate-service");
        WalletRelyingPartyService duplicate =
            new WalletRelyingPartyService("Duplicate service", party, List.of());
        duplicate.setServiceIdentifier("duplicate-service");
        party.setServices(List.of(party.getServices().getFirst(), duplicate));
        walletRelyingPartyRepository.saveAndFlush(party);

        mockMvc.perform(get(
                "/wrp/{identifier}/services/{serviceIdentifier}", party.getOrgno(), "duplicate-service"))
            .andExpect(status().isInternalServerError());
    }

    @Test
    @DisplayName("Filter collection by exact policy URI at WRP service and intended use levels")
    void filtersCollectionByExactPolicyUriAtWrpServiceAndIntendedUseLevels() throws Exception {
        String wrpPolicyUri = "https://example.test/policies/wrp";
        String intendedUsePolicyUri = "https://example.test/policies/intended-use";
        WalletRelyingParty wrpPolicyMatch =
            partyWithSearchData("WRP policy match", "urn:example:wrp-policy", "Policy Alpha");
        wrpPolicyMatch.setPolicy(List.of(new Policy("PrivacyStatement", wrpPolicyUri)));
        WalletRelyingParty secondWrpPolicyMatch =
            partyWithSearchData("Second WRP policy match", "urn:example:wrp-policy-second", "Policy Alpha");
        secondWrpPolicyMatch.setPolicy(List.of(new Policy("PrivacyStatement", wrpPolicyUri)));

        WalletRelyingParty servicePolicyMatch =
            partyWithSearchData("Service policy match", "urn:example:service-policy", "Policy Alpha");
        servicePolicyMatch.getServices().getFirst().setIssuerPolicies(
            List.of(new Policy("TermsAndConditions", wrpPolicyUri)));

        WalletRelyingParty intendedUsePolicyMatch =
            partyWithSearchData("Intended use policy match", "urn:example:intended-policy", "Policy Beta");
        WalletRelyingPartyService service = intendedUsePolicyMatch.getServices().getFirst();
        service.setIntendedUses(List.of(new IntendedUse(
            "policy-intended-use",
            "2026-01-01",
            null,
            List.of(new MultiLangString("en", "Purpose")),
            List.of(new Policy("PrivacyStatement", intendedUsePolicyUri))
        )));

        WalletRelyingParty partialPolicyMatch =
            partyWithSearchData("Partial policy mismatch", "urn:example:partial-policy", "Policy Beta");
        partialPolicyMatch.setPolicy(List.of(new Policy("PrivacyStatement", wrpPolicyUri + "/extended")));
        partialPolicyMatch.getServices().getFirst().setIssuerPolicies(
            List.of(new Policy("TermsAndConditions", wrpPolicyUri + "/extended")));
        walletRelyingPartyRepository.saveAllAndFlush(
            List.of(
                wrpPolicyMatch,
                secondWrpPolicyMatch,
                servicePolicyMatch,
                intendedUsePolicyMatch,
                partialPolicyMatch
            ));

        JWSObject firstPolicyPage = getCollectionPage(1, null, Map.of("policy", wrpPolicyUri));
        Map<?, ?> pagination =
            (Map<?, ?>) firstPolicyPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) pagination.get("has_next_page"));
        JWSObject secondPolicyPage = getCollectionPage(
            1, (String) pagination.get("next_cursor"), Map.of("policy", wrpPolicyUri));
        Map<?, ?> secondPagination =
            (Map<?, ?>) secondPolicyPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) secondPagination.get("has_next_page"));
        JWSObject thirdPolicyPage = getCollectionPage(
            1, (String) secondPagination.get("next_cursor"), Map.of("policy", wrpPolicyUri));
        Map<?, ?> thirdPagination =
            (Map<?, ?>) thirdPolicyPage.getPayload().toJSONObject().get("pagination");
        assertFalse((Boolean) thirdPagination.get("has_next_page"));
        List<String> policyMatches = new ArrayList<>(collectionTradeNames(firstPolicyPage));
        policyMatches.addAll(collectionTradeNames(secondPolicyPage));
        policyMatches.addAll(collectionTradeNames(thirdPolicyPage));
        assertEquals(
            Set.of("WRP policy match", "Second WRP policy match", "Service policy match"),
            Set.copyOf(policyMatches)
        );
        assertEquals(
            List.of("Intended use policy match"),
            collectionTradeNames(getCollectionPage(null, null, Map.of("policy", intendedUsePolicyUri)))
        );
        assertTrue(collectionTradeNames(getCollectionPage(
            null, null, Map.of("policy", "https://example.test/policies"))).isEmpty());
        assertEquals(
            List.of("Intended use policy match"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "policy", intendedUsePolicyUri,
                "legalName", "Policy Beta"
            )))
        );
    }

    @Test
    @DisplayName("Filter collection by intended use identifier before cursor pagination")
    void filtersCollectionByIntendedUseIdentifierBeforeCursorPagination() throws Exception {
        String intendedUseIdentifier = "intended-use-match";
        WalletRelyingParty firstMatch =
            partyWithSearchData("Intended use match A", "urn:example:intended-use-a", "Intended Use Alpha");
        firstMatch.getServices().getFirst().setIntendedUses(List.of(new IntendedUse(
            intendedUseIdentifier,
            "2026-01-01",
            "2026-06-01",
            List.of(new MultiLangString("en", "Purpose A")),
            List.of(new Policy("PrivacyStatement", "https://example.test/privacy-a"))
        )));
        firstMatch.setServices(List.of(
            firstMatch.getServices().getFirst(),
            new WalletRelyingPartyService("Other active service", firstMatch, List.of())
        ));

        WalletRelyingParty secondMatch =
            partyWithSearchData("Intended use match B", "urn:example:intended-use-b", "Intended Use Beta");
        secondMatch.getServices().getFirst().setIntendedUses(List.of(new IntendedUse(
            intendedUseIdentifier,
            "2026-01-01",
            null,
            List.of(new MultiLangString("en", "Purpose B")),
            List.of(new Policy("PrivacyStatement", "https://example.test/privacy-b"))
        )));

        WalletRelyingParty differentIdentifier =
            partyWithSearchData("Different intended use", "urn:example:intended-use-other", "Intended Use Beta");
        differentIdentifier.getServices().getFirst().setIntendedUses(List.of(new IntendedUse(
            intendedUseIdentifier + "-other",
            "2026-01-01",
            null,
            List.of(new MultiLangString("en", "Other purpose")),
            List.of(new Policy("PrivacyStatement", "https://example.test/privacy-other"))
        )));

        WalletRelyingParty inactiveServiceMatch =
            partyWithSearchData("Inactive intended use service", "urn:example:intended-use-inactive", "Other");
        WalletRelyingPartyService inactiveService = inactiveServiceMatch.getServices().getFirst();
        inactiveService.setIntendedUses(List.of(new IntendedUse(
            intendedUseIdentifier,
            "2026-01-01",
            null,
            List.of(new MultiLangString("en", "Inactive purpose")),
            List.of(new Policy("PrivacyStatement", "https://example.test/privacy-inactive"))
        )));
        walletRelyingPartyRepository.saveAllAndFlush(
            List.of(firstMatch, secondMatch, differentIdentifier, inactiveServiceMatch));
        suspendService(inactiveService);

        JWSObject firstPage = getCollectionPage(2, null, Map.of("intendedUseIdentifier", intendedUseIdentifier));
        Map<?, ?> firstPagination = (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) firstPagination.get("has_next_page"));
        JWSObject secondPage = getCollectionPage(
            2, (String) firstPagination.get("next_cursor"), Map.of("intendedUseIdentifier", intendedUseIdentifier));
        Map<?, ?> secondPagination = (Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination");
        assertFalse((Boolean) secondPagination.get("has_next_page"));
        List<String> matchingNames = new ArrayList<>(collectionTradeNames(firstPage));
        matchingNames.addAll(collectionTradeNames(secondPage));
        assertEquals(
            Set.of("Intended use match A", "Intended use match B", "Inactive intended use service"),
            Set.copyOf(matchingNames)
        );

        Map<?, ?> combinedFilterMatch = (Map<?, ?>) ((List<?>) getCollectionPage(null, null, Map.of(
            "intendedUseIdentifier", intendedUseIdentifier,
            "legalName", "Intended Use Alpha"
        )).getPayload().toJSONObject().get("data")).getFirst();
        assertEquals("Intended use match A", combinedFilterMatch.get("tradeName"));
        assertEquals(2, ((List<?>) combinedFilterMatch.get("services")).size());
        assertTrue(collectionTradeNames(getCollectionPage(
            null, null, Map.of("intendedUseIdentifier", "no-such-intended-use"))).isEmpty());
        assertTrue(collectionTradeNames(getCollectionPage(
            null, null, Map.of("intendedUseIdentifier", "INTENDED-USE-MATCH"))).isEmpty());
    }

    @Test
    @DisplayName("Filter collection by exact claim path element before cursor pagination")
    void filtersCollectionByExactClaimPathElementBeforeCursorPagination() throws Exception {
        WalletRelyingParty pidMatch =
            partyWithSearchData("Claim path PID match", "urn:example:claim-path-pid", "Claim Path Alpha");
        IntendedUse revokedIntendedUse = new IntendedUse(
            "claim-path-revoked",
            "2026-01-01",
            "2026-02-01",
            List.of(new MultiLangString("en", "Purpose")),
            List.of(new Policy("PrivacyStatement", "https://example.test/privacy"))
        );
        revokedIntendedUse.setCredentials(List.of(new Credential(
            "mso_mdoc",
            Map.of("doctype", "org.iso.18013-5.1.mDL"),
            List.of(
                claimPath("eudi.pid.no", "birthdate"),
                claimPath("another.namespace", "birthdate")
            )
        )));
        pidMatch.getServices().getFirst().setIntendedUses(List.of(revokedIntendedUse));
        pidMatch.setServices(List.of(
            pidMatch.getServices().getFirst(),
            new WalletRelyingPartyService("Additional active service", pidMatch, List.of())
        ));

        WalletRelyingParty drivingLicenceMatch =
            partyWithSearchData("Claim path driving licence match", "urn:example:claim-path-dl", "Claim Path Beta");
        IntendedUse drivingLicenceIntendedUse = intendedUseWithClaims(
            "claim-path-driving-licence",
            List.of(claimPath("drivinglicence.no", "birthdate"))
        );
        drivingLicenceMatch.getServices().getFirst().setIntendedUses(List.of(drivingLicenceIntendedUse));

        WalletRelyingParty substringOnly =
            partyWithSearchData("Claim path substring only", "urn:example:claim-path-substring", "Other");
        substringOnly.getServices().getFirst().setIntendedUses(List.of(intendedUseWithClaims(
            "claim-path-substring",
            List.of(claimPath("birthdateVerified"), claimPath(null, 2))
        )));

        WalletRelyingParty caseOnly =
            partyWithSearchData("Claim path case only", "urn:example:claim-path-case", "Other");
        caseOnly.getServices().getFirst().setIntendedUses(List.of(intendedUseWithClaims(
            "claim-path-case",
            List.of(claimPath("Birthdate"))
        )));

        WalletRelyingParty wildcardCharacters =
            partyWithSearchData("Claim path literal wildcard", "urn:example:claim-path-wildcard", "Other");
        wildcardCharacters.getServices().getFirst().setIntendedUses(List.of(intendedUseWithClaims(
            "claim-path-wildcard",
            List.of(claimPath("IBAN_100%"))
        )));

        WalletRelyingParty inactiveServiceMatch =
            partyWithSearchData("Claim path inactive service", "urn:example:claim-path-inactive", "Other");
        WalletRelyingPartyService inactiveService = inactiveServiceMatch.getServices().getFirst();
        inactiveService.setIntendedUses(List.of(intendedUseWithClaims(
            "claim-path-inactive",
            List.of(claimPath("birthdate"))
        )));

        walletRelyingPartyRepository.saveAllAndFlush(List.of(
            pidMatch, drivingLicenceMatch, substringOnly, caseOnly, wildcardCharacters, inactiveServiceMatch
        ));
        suspendService(inactiveService);

        JWSObject firstPage = getCollectionPage(2, null, Map.of("claimPath", "birthdate"));
        Map<?, ?> firstPagination = (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) firstPagination.get("has_next_page"));
        JWSObject secondPage = getCollectionPage(
            2, (String) firstPagination.get("next_cursor"), Map.of("claimPath", "birthdate"));
        Map<?, ?> secondPagination = (Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination");
        assertFalse((Boolean) secondPagination.get("has_next_page"));
        List<String> matchingNames = new ArrayList<>(collectionTradeNames(firstPage));
        matchingNames.addAll(collectionTradeNames(secondPage));
        assertEquals(
            Set.of(
                "Claim path PID match",
                "Claim path driving licence match",
                "Claim path inactive service"
            ),
            Set.copyOf(matchingNames)
        );

        Map<?, ?> combinedFilterMatch = (Map<?, ?>) ((List<?>) getCollectionPage(null, null, Map.of(
            "claimPath", "birthdate",
            "legalName", "Claim Path Alpha"
        )).getPayload().toJSONObject().get("data")).getFirst();
        assertEquals("Claim path PID match", combinedFilterMatch.get("tradeName"));
        assertEquals(2, ((List<?>) combinedFilterMatch.get("services")).size());
        assertEquals(
            List.of("Claim path substring only"),
            collectionTradeNames(getCollectionPage(null, null, Map.of("claimPath", "birthdateVerified")))
        );
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of("claimPath", "birth"))).isEmpty());
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of("claimPath", "2"))).isEmpty());
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of("claimPath", "null"))).isEmpty());
        assertEquals(
            List.of("Claim path case only"),
            collectionTradeNames(getCollectionPage(null, null, Map.of("claimPath", "Birthdate")))
        );
        assertTrue(collectionTradeNames(getCollectionPage(
            null, null, Map.of("claimPath", "IBAN_100%"))).contains("Claim path literal wildcard"));
        assertTrue(collectionTradeNames(getCollectionPage(
            null, null, Map.of("claimPath", "IBAN"))).isEmpty());
    }

    @Test
    @DisplayName("Filter collection by exact credential meta value before cursor pagination")
    void filtersCollectionByExactCredentialMetaValueBeforeCursorPagination() throws Exception {
        String vctValue = "urn:example:pid";
        WalletRelyingParty firstVctMatch =
            partyWithSearchData("Credential meta VCT match A", "urn:example:meta-vct-a", "Credential Meta Alpha");
        firstVctMatch.getServices().getFirst().setIntendedUses(List.of(intendedUseWithCredentials(
            "credential-meta-revoked",
            "2026-02-01",
            List.of(
                credentialWithMeta(Map.of("vct_values", List.of(vctValue, "urn:example:other-vct"))),
                credentialWithMeta(Map.of("vct_values", List.of(vctValue)))
            )
        )));

        WalletRelyingParty secondVctMatch =
            partyWithSearchData("Credential meta VCT match B", "urn:example:meta-vct-b", "Credential Meta Beta");
        secondVctMatch.getServices().getFirst().setIntendedUses(List.of(intendedUseWithCredentials(
            "credential-meta-vct",
            null,
            List.of(credentialWithMeta(Map.of("vct_values", List.of(vctValue))))
        )));

        WalletRelyingParty doctypeMatch =
            partyWithSearchData("Credential meta doctype match", "urn:example:meta-doctype", "Credential Meta Gamma");
        doctypeMatch.getServices().getFirst().setIntendedUses(List.of(intendedUseWithCredentials(
            "credential-meta-doctype",
            null,
            List.of(credentialWithMeta(Map.of("doctype", "org.iso.18013-5.1.mDL")))
        )));

        WalletRelyingParty substringOnly =
            partyWithSearchData("Credential meta substring only", "urn:example:meta-substring", "Other");
        substringOnly.getServices().getFirst().setIntendedUses(List.of(intendedUseWithCredentials(
            "credential-meta-substring",
            null,
            List.of(credentialWithMeta(Map.of("vct_values", List.of(vctValue + "-extended"))))
        )));

        WalletRelyingParty caseOnly =
            partyWithSearchData("Credential meta case only", "urn:example:meta-case", "Other");
        caseOnly.getServices().getFirst().setIntendedUses(List.of(intendedUseWithCredentials(
            "credential-meta-case",
            null,
            List.of(credentialWithMeta(Map.of("vct_values", List.of("URN:EXAMPLE:PID"))))
        )));

        WalletRelyingParty wildcardCharacters =
            partyWithSearchData("Credential meta literal wildcard", "urn:example:meta-wildcard", "Other");
        wildcardCharacters.getServices().getFirst().setIntendedUses(List.of(intendedUseWithCredentials(
            "credential-meta-wildcard",
            null,
            List.of(credentialWithMeta(Map.of("vct_values", List.of("urn:example:pid_100%"))))
        )));

        WalletRelyingParty inactiveServiceMatch =
            partyWithSearchData("Credential meta inactive service", "urn:example:meta-inactive", "Other");
        WalletRelyingPartyService inactiveService = inactiveServiceMatch.getServices().getFirst();
        inactiveService.setIntendedUses(List.of(intendedUseWithCredentials(
            "credential-meta-inactive",
            null,
            List.of(credentialWithMeta(Map.of("vct_values", List.of(vctValue))))
        )));

        walletRelyingPartyRepository.saveAllAndFlush(List.of(
            firstVctMatch, secondVctMatch, doctypeMatch, substringOnly, caseOnly, wildcardCharacters,
            inactiveServiceMatch
        ));
        suspendService(inactiveService);

        JWSObject firstPage = getCollectionPage(2, null, Map.of("credentialMeta", vctValue));
        Map<?, ?> firstPagination = (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) firstPagination.get("has_next_page"));
        JWSObject secondPage = getCollectionPage(
            2, (String) firstPagination.get("next_cursor"), Map.of("credentialMeta", vctValue));
        Map<?, ?> secondPagination = (Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination");
        assertFalse((Boolean) secondPagination.get("has_next_page"));
        List<String> matchingNames = new ArrayList<>(collectionTradeNames(firstPage));
        matchingNames.addAll(collectionTradeNames(secondPage));
        assertEquals(
            Set.of(
                "Credential meta VCT match A",
                "Credential meta VCT match B",
                "Credential meta inactive service"
            ),
            Set.copyOf(matchingNames)
        );

        assertEquals(
            List.of("Credential meta doctype match"),
            collectionTradeNames(getCollectionPage(
                null, null, Map.of("credentialMeta", "org.iso.18013-5.1.mDL")))
        );
        assertEquals(
            List.of("Credential meta literal wildcard"),
            collectionTradeNames(getCollectionPage(
                null, null, Map.of("credentialMeta", "urn:example:pid_100%")))
        );
        assertTrue(collectionTradeNames(getCollectionPage(
            null, null, Map.of("credentialMeta", "urn:example:pi"))).isEmpty());
        assertTrue(collectionTradeNames(getCollectionPage(
            null, null, Map.of("credentialMeta", "urn:example:pidX100Z"))).isEmpty());
        assertEquals(
            List.of("Credential meta case only"),
            collectionTradeNames(getCollectionPage(
                null, null, Map.of("credentialMeta", "URN:EXAMPLE:PID")))
        );

        Map<?, ?> combinedFilterMatch = (Map<?, ?>) ((List<?>) getCollectionPage(null, null, Map.of(
            "credentialMeta", vctValue,
            "legalName", "Credential Meta Alpha"
        )).getPayload().toJSONObject().get("data")).getFirst();
        assertEquals("Credential meta VCT match A", combinedFilterMatch.get("tradeName"));
    }

    @Test
    @DisplayName("Filter collection by exact credential format before cursor pagination")
    void filtersCollectionByExactCredentialFormatBeforeCursorPagination() throws Exception {
        WalletRelyingParty firstMatch = partyWithCredentialFormats("Format match A", "dc+sd-jwt", "dc+sd-jwt");
        IntendedUse revokedIntendedUse = firstMatch.getServices().getFirst().getIntendedUses().getFirst();
        revokedIntendedUse.setRevokedAt("2026-02-01");
        List<Credential> credentials = new ArrayList<>(revokedIntendedUse.getCredentials());
        credentials.add(new Credential(
            "mso_mdoc",
            Map.of("doctype", "org.example.mDL"),
            List.of(claimPath("driving_privileges"))
        ));
        revokedIntendedUse.setCredentials(credentials);
        firstMatch.setServices(List.of(
            firstMatch.getServices().getFirst(),
            new WalletRelyingPartyService("Additional active service", firstMatch, List.of())
        ));
        WalletRelyingParty secondMatch = partyWithCredentialFormats("Format match B", "dc+sd-jwt");
        WalletRelyingParty inactiveServiceMatch =
            partyWithCredentialFormats("Format inactive service", "dc+sd-jwt");
        walletRelyingPartyRepository.saveAllAndFlush(List.of(
            firstMatch,
            secondMatch,
            inactiveServiceMatch,
            partyWithCredentialFormats("Format case variant", "DC+SD-JWT"),
            partyWithCredentialFormats("Format suffix", "dc+sd-jwt-extra"),
            partyWithCredentialFormats("Format trailing space", "dc+sd-jwt "),
            partyWithCredentialFormats("Format wildcard literal", "custom_100%")
        ));
        suspendService(inactiveServiceMatch.getServices().getFirst());

        JWSObject firstPage = getCollectionPage(2, null, Map.of("credentialFormat", "dc+sd-jwt"));
        Map<?, ?> firstPagination = (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) firstPagination.get("has_next_page"));
        JWSObject secondPage = getCollectionPage(
            2, (String) firstPagination.get("next_cursor"), Map.of("credentialFormat", "dc+sd-jwt"));
        assertFalse((Boolean) ((Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination"))
            .get("has_next_page"));
        List<String> matchingNames = new ArrayList<>(collectionTradeNames(firstPage));
        matchingNames.addAll(collectionTradeNames(secondPage));
        assertEquals(3, matchingNames.size());
        assertEquals(
            Set.of("Format match A", "Format match B", "Format inactive service"),
            Set.copyOf(matchingNames)
        );
        assertEquals(
            List.of("Format match A"),
            collectionTradeNames(getCollectionPage(null, null, Map.of("credentialFormat", "mso_mdoc")))
        );
        assertEquals(
            List.of("Format case variant"),
            collectionTradeNames(getCollectionPage(null, null, Map.of("credentialFormat", "DC+SD-JWT")))
        );
        assertEquals(
            List.of("Format wildcard literal"),
            collectionTradeNames(getCollectionPage(null, null, Map.of("credentialFormat", "custom_100%")))
        );
        for (String nonMatch : List.of("dc+sd", "unknown-format", "customX100Z", "custom%", "dc+sd-jwt  ")) {
            assertTrue(collectionTradeNames(getCollectionPage(
                null, null, Map.of("credentialFormat", nonMatch))).isEmpty(), nonMatch);
        }

        JWSObject combinedPage = getCollectionPage(null, null, Map.of(
            "credentialFormat", "dc+sd-jwt",
            "credentialMeta", "org.example.mDL",
            "claimPath", "driving_privileges",
            "legalName", "Format match A"
        ));
        assertEquals(List.of("Format match A"), collectionTradeNames(combinedPage));
        Map<?, ?> combinedMatch = (Map<?, ?>) ((List<?>) combinedPage.getPayload().toJSONObject().get("data"))
            .getFirst();
        assertEquals(2, ((List<?>) combinedMatch.get("services")).size());
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of(
            "credentialFormat", "mso_mdoc",
            "legalName", "Format match B"
        ))).isEmpty());
    }

    @Test
    @DisplayName("Decode credential format query over HTTP exactly once")
    void decodesCredentialFormatQueryOverHttpExactlyOnce() throws Exception {
        walletRelyingPartyRepository.saveAllAndFlush(List.of(
            partyWithCredentialFormats("Encoded plus", "dc+sd-jwt"),
            partyWithCredentialFormats("Decoded space", "dc sd-jwt")
        ));
        try (HttpClient client = HttpClient.newHttpClient()) {
            Map<String, List<String>> expectedNamesByEncodedValue = Map.of(
                "dc%2Bsd-jwt", List.of("Encoded plus"),
                "dc+sd-jwt", List.of("Decoded space"),
                "dc%252Bsd-jwt", List.of()
            );
            for (var entry : expectedNamesByEncodedValue.entrySet()) {
                HttpRequest request = HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/wrp?credentialFormat=" + entry.getKey()))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode());
                assertEquals("application/jwt", response.headers().firstValue("Content-Type").orElseThrow());
                assertEquals(JWKS_URL, response.headers().firstValue("x-jku-url").orElseThrow());
                JWSObject jws = JWSObject.parse(response.body());
                assertTrue(jws.verify(new ECDSAVerifier((ECPublicKey) signingKeyPair.getPublic())));
                assertEquals(entry.getValue(), collectionTradeNames(jws), entry.getKey());
            }
        }
    }

    @Test
    @DisplayName("Filter the collection by exact entitlement and sub-entitlement before cursor pagination")
    void filtersCollectionByExactEntitlementAndSubEntitlementBeforeCursorPagination() throws Exception {
        String entitlement = "https://example.test/entitlements/provider";
        WalletRelyingParty multipleEntitlementMatches =
            partyWithSearchData("Entitlement match A", "urn:example:entitlement-a", "Entitlement Alpha");
        WalletRelyingPartyService firstService = multipleEntitlementMatches.getServices().getFirst();
        firstService.setRelyingPartyInstances(List.of());
        firstService.setEntitlements(List.of(entitlement));
        firstService.setRelyingPartyInstances(List.of(
            instanceWithEntitlements(entitlement),
            instanceWithEntitlements(entitlement)
        ));
        WalletRelyingPartyService subEntitlementService =
            new WalletRelyingPartyService("Matching sub-entitlement service", multipleEntitlementMatches, List.of());
        subEntitlementService.setSubEntitlements(List.of(entitlement));
        WalletRelyingPartyService otherActiveService =
            new WalletRelyingPartyService("Other active service", multipleEntitlementMatches, List.of());
        multipleEntitlementMatches.setServices(List.of(firstService, subEntitlementService, otherActiveService));

        WalletRelyingParty subEntitlementMatch =
            partyWithSearchData("Entitlement match B", "urn:example:entitlement-b", "Entitlement Beta");
        subEntitlementMatch.getServices().getFirst().setSubEntitlements(List.of(entitlement));

        WalletRelyingParty secondInstanceMatch =
            partyWithSearchData("Entitlement match C", "urn:example:entitlement-c", "Entitlement Gamma");
        secondInstanceMatch.getServices().getFirst().setRelyingPartyInstances(List.of());
        secondInstanceMatch.getServices().getFirst().setEntitlements(List.of(entitlement));
        secondInstanceMatch.getServices().getFirst().setRelyingPartyInstances(
            List.of(instanceWithEntitlements(entitlement)));

        WalletRelyingParty partialMatch =
            partyWithSearchData("Entitlement partial match", "urn:example:entitlement-partial", "Other Legal Name");
        partialMatch.getServices().getFirst().setSubEntitlements(List.of(entitlement + "/extended"));

        WalletRelyingParty inactiveInstanceMatch =
            partyWithSearchData("Inactive instance entitlement", "urn:example:entitlement-inactive-instance", "Other");
        RelyingPartyInstance inactiveInstance = instanceWithEntitlements(entitlement);
        inactiveInstance.revoke();
        inactiveInstanceMatch.getServices().getFirst().setRelyingPartyInstances(List.of());
        inactiveInstanceMatch.getServices().getFirst().setEntitlements(List.of(entitlement));
        inactiveInstanceMatch.getServices().getFirst().setRelyingPartyInstances(List.of(inactiveInstance));

        WalletRelyingParty inactiveServiceMatch =
            partyWithSearchData("Inactive service entitlement", "urn:example:entitlement-inactive-service", "Other");
        WalletRelyingPartyService inactiveService = inactiveServiceMatch.getServices().getFirst();
        inactiveService.setSubEntitlements(List.of(entitlement));

        walletRelyingPartyRepository.saveAllAndFlush(List.of(
            multipleEntitlementMatches,
            subEntitlementMatch,
            secondInstanceMatch,
            partialMatch,
            inactiveInstanceMatch,
            inactiveServiceMatch
        ));
        suspendService(inactiveService);

        JWSObject firstPage = getCollectionPage(2, null, Map.of("entitlement", entitlement));
        Map<?, ?> firstPagination = (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) firstPagination.get("has_next_page"));
        JWSObject secondPage = getCollectionPage(
            2, (String) firstPagination.get("next_cursor"), Map.of("entitlement", entitlement));
        Map<?, ?> secondPagination = (Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) secondPagination.get("has_next_page"));
        JWSObject thirdPage = getCollectionPage(
            2, (String) secondPagination.get("next_cursor"), Map.of("entitlement", entitlement));
        Map<?, ?> thirdPagination = (Map<?, ?>) thirdPage.getPayload().toJSONObject().get("pagination");
        assertFalse((Boolean) thirdPagination.get("has_next_page"));

        List<String> matchingTradeNames = new ArrayList<>(collectionTradeNames(firstPage));
        matchingTradeNames.addAll(collectionTradeNames(secondPage));
        matchingTradeNames.addAll(collectionTradeNames(thirdPage));
        assertEquals(
            Set.of(
                "Entitlement match A",
                "Entitlement match B",
                "Entitlement match C",
                "Inactive instance entitlement",
                "Inactive service entitlement"
            ),
            Set.copyOf(matchingTradeNames)
        );
        assertEquals(
            List.of("Entitlement match B"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "entitlement", entitlement,
                "identifier", subEntitlementMatch.getOrgno()
            )))
        );
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of(
            "entitlement", "https://example.test/entitlements/Provider",
            "identifier", subEntitlementMatch.getOrgno()
        ))).isEmpty());
        JWSObject matchingWrpPage = getCollectionPage(null, null, Map.of(
            "entitlement", entitlement,
            "legalName", "Entitlement Alpha"
        ));
        assertEquals(
            List.of("Entitlement match A"),
            collectionTradeNames(matchingWrpPage)
        );

        Map<?, ?> matchingWrp = (Map<?, ?>) ((List<?>) matchingWrpPage.getPayload().toJSONObject().get("data"))
            .getFirst();
        assertEquals(3, ((List<?>) matchingWrp.get("services")).size());
        Map<?, ?> inactiveInstanceWrp = (Map<?, ?>) ((List<?>) getCollectionPage(null, null, Map.of(
            "entitlement", entitlement,
            "identifier", inactiveInstanceMatch.getOrgno()
        )).getPayload().toJSONObject().get("data")).getFirst();
        Map<?, ?> inactiveInstanceService = (Map<?, ?>) ((List<?>) inactiveInstanceWrp.get("services")).getFirst();
        assertEquals(List.of(entitlement), inactiveInstanceService.get("entitlements"));
    }

    @Test
    @DisplayName("Match instance entitlements with case-sensitive URI comparison")
    void matchesInstanceEntitlementsWithCaseSensitiveUriComparison() throws Exception {
        String storedEntitlement = "https://example.test/entitlements/Provider";
        WalletRelyingParty relyingParty =
            partyWithSearchData("Case-sensitive entitlement", "urn:example:case-sensitive", "Case Sensitive");
        relyingParty.getServices().getFirst().setRelyingPartyInstances(List.of());
        relyingParty.getServices().getFirst().setEntitlements(List.of(storedEntitlement));
        relyingParty.getServices().getFirst().setRelyingPartyInstances(
            List.of(instanceWithEntitlements(storedEntitlement)));
        walletRelyingPartyRepository.saveAndFlush(relyingParty);

        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of(
            "entitlement", "https://example.test/entitlements/provider"
        ))).isEmpty());
        assertEquals(
            List.of("Case-sensitive entitlement"),
            collectionTradeNames(getCollectionPage(null, null, Map.of("entitlement", storedEntitlement)))
        );
    }

    @Test
    @DisplayName("Should include references to intermediaries and served services in signed relying party data")
    void shouldIncludeQualifiedServiceReferencesInBothRelationshipListsInSignedRelyingPartyData() throws Exception {
        ServiceReference reference = new ServiceReference(
            List.of(new Identifier("EUID", "NO-123"), new Identifier("urn:example:identifier", "party-1")),
            "referenced-service", "https://other-registry.example/wrp");
        WalletRelyingParty party = partyWithSearchData("Referenced services", "urn:example:references", "References");
        WalletRelyingPartyService clientService = party.getServices().getFirst();
        clientService.setIntermediaryConfiguration(false, List.of(reference), List.of());
        WalletRelyingPartyService intermediaryService = new WalletRelyingPartyService("Intermediary", party, List.of());
        intermediaryService.setIntermediaryConfiguration(true, List.of(), List.of(reference));
        party.setServices(List.of(clientService, intermediaryService));
        walletRelyingPartyRepository.saveAndFlush(party);

        Map<?, ?> signedParty = (Map<?, ?>) ((List<?>) getCollectionPage(null, null).getPayload()
            .toJSONObject().get("data")).getFirst();
        List<?> services = (List<?>) signedParty.get("services");
        Map<String, Object> expectedReference = Map.of(
            "identifier", List.of(Map.of("type", "EUID", "identifier", "NO-123"),
                Map.of("type", "urn:example:identifier", "identifier", "party-1")),
            "serviceIdentifier", "referenced-service",
            "registryURI", "https://other-registry.example/wrp");

        assertEquals(2, services.size());
        for (Object value : services) {
            Map<?, ?> service = (Map<?, ?>) value;
            String field = Boolean.TRUE.equals(service.get("isIntermediary")) ? "servedWRPServices" : "usesIntermediaries";
            assertEquals(List.of(expectedReference), service.get(field));
        }
    }

    @Test
    @DisplayName("Filter collection by exact intermediary service identifier before cursor pagination")
    void filtersCollectionByExactIntermediaryServiceIdentifierBeforeCursorPagination() throws Exception {
        String intermediaryServiceIdentifier = "https://registry.example/wrp/services/Provider";
        ServiceReference intermediaryReference = new ServiceReference(
            List.of(new Identifier("urn:example:identifier", "party-1")),
            intermediaryServiceIdentifier, "https://registry.example/wrp");

        WalletRelyingParty firstMatch =
            partyWithSearchData("Intermediary match A", "urn:example:intermediary-a", "Intermediary Alpha");
        WalletRelyingPartyService firstService = firstMatch.getServices().getFirst();
        firstService.setIntermediaryConfiguration(false, List.of(intermediaryReference), List.of());
        WalletRelyingPartyService secondMatchingService =
            new WalletRelyingPartyService("Second matching service", firstMatch, List.of());
        secondMatchingService.setIntermediaryConfiguration(false, List.of(intermediaryReference), List.of());
        WalletRelyingPartyService otherActiveService =
            new WalletRelyingPartyService("Other active service", firstMatch, List.of());
        firstMatch.setServices(List.of(firstService, secondMatchingService, otherActiveService));

        WalletRelyingParty secondMatch =
            partyWithSearchData("Intermediary match B", "urn:example:intermediary-b", "Intermediary Beta");
        secondMatch.getServices().getFirst().setIntermediaryConfiguration(
            false, List.of(new ServiceReference(
                List.of(new Identifier("urn:example:identifier", "other-party")),
                intermediaryServiceIdentifier, "https://other-registry.example/wrp")), List.of());

        WalletRelyingParty differentReference =
            partyWithSearchData("Different intermediary", "urn:example:intermediary-other", "Other");
        differentReference.getServices().getFirst().setIntermediaryConfiguration(
            false,
            List.of(new ServiceReference(
                List.of(new Identifier("urn:example:identifier", "party-1")),
                "https://registry.example/wrp/services/Other", "https://registry.example/wrp")),
            List.of());

        WalletRelyingParty caseMismatch =
            partyWithSearchData("Case-different intermediary", "urn:example:intermediary-case", "Other");
        caseMismatch.getServices().getFirst().setIntermediaryConfiguration(
            false,
            List.of(new ServiceReference(
                List.of(new Identifier("urn:example:identifier", "party-1")),
                "https://registry.example/wrp/services/provider", "https://registry.example/wrp")),
            List.of());

        WalletRelyingParty inactiveServiceMatch =
            partyWithSearchData("Inactive intermediary service", "urn:example:intermediary-inactive", "Other");
        WalletRelyingPartyService inactiveService = inactiveServiceMatch.getServices().getFirst();
        inactiveService.setIntermediaryConfiguration(false, List.of(intermediaryReference), List.of());

        walletRelyingPartyRepository.saveAllAndFlush(List.of(
            firstMatch, secondMatch, differentReference, caseMismatch, inactiveServiceMatch
        ));
        suspendService(inactiveService);

        JWSObject firstPage = getCollectionPage(
            2, null, Map.of("usesIntermediary", intermediaryServiceIdentifier));
        Map<?, ?> firstPagination = (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) firstPagination.get("has_next_page"));
        JWSObject secondPage = getCollectionPage(
            2,
            (String) firstPagination.get("next_cursor"),
            Map.of("usesIntermediary", intermediaryServiceIdentifier));
        Map<?, ?> secondPagination = (Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination");
        assertFalse((Boolean) secondPagination.get("has_next_page"));
        Set<String> pagedNames = new HashSet<>(collectionTradeNames(firstPage));
        pagedNames.addAll(collectionTradeNames(secondPage));
        assertEquals(
            Set.of("Intermediary match A", "Intermediary match B", "Inactive intermediary service"),
            pagedNames
        );
        assertEquals(
            List.of("Intermediary match A"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "usesIntermediary", intermediaryServiceIdentifier,
                "legalName", "Intermediary Alpha"
            )))
        );

        Map<?, ?> matchingWrp = (Map<?, ?>) ((List<?>) getCollectionPage(null, null, Map.of(
            "usesIntermediary", intermediaryServiceIdentifier,
            "legalName", "Intermediary Alpha"
        )).getPayload().toJSONObject().get("data")).getFirst();
        assertEquals(3, ((List<?>) matchingWrp.get("services")).size());
    }

    @Test
    @DisplayName("Filter collection by intermediary flag before cursor pagination")
    void filtersCollectionByIntermediaryFlagBeforeCursorPagination() throws Exception {
        WalletRelyingParty firstIntermediary =
            partyWithSearchData("Intermediary true A", "urn:example:intermediary-true-a", "Intermediary Alpha");
        WalletRelyingPartyService firstIntermediaryService = firstIntermediary.getServices().getFirst();
        firstIntermediaryService.setIntermediaryConfiguration(true, List.of(), List.of());
        WalletRelyingPartyService secondIntermediaryService =
            new WalletRelyingPartyService("Second intermediary service", firstIntermediary, List.of());
        secondIntermediaryService.setIntermediaryConfiguration(true, List.of(), List.of());
        firstIntermediary.setServices(List.of(firstIntermediaryService, secondIntermediaryService));

        WalletRelyingParty secondIntermediary =
            partyWithSearchData("Intermediary true B", "urn:example:intermediary-true-b", "Intermediary Beta");
        secondIntermediary.getServices().getFirst().setIntermediaryConfiguration(true, List.of(), List.of());

        WalletRelyingParty firstNonIntermediary =
            partyWithSearchData("Intermediary false A", "urn:example:intermediary-false-a", "Regular Alpha");
        WalletRelyingParty secondNonIntermediary =
            partyWithSearchData("Intermediary false B", "urn:example:intermediary-false-b", "Regular Beta");

        WalletRelyingParty inactiveIntermediary =
            partyWithSearchData("Inactive intermediary", "urn:example:intermediary-inactive", "Inactive");
        WalletRelyingPartyService inactiveService = inactiveIntermediary.getServices().getFirst();
        inactiveService.setIntermediaryConfiguration(true, List.of(), List.of());
        WalletRelyingPartyService activeNonIntermediaryService =
            new WalletRelyingPartyService("Active regular service", inactiveIntermediary, List.of());
        inactiveIntermediary.setServices(List.of(inactiveService, activeNonIntermediaryService));

        walletRelyingPartyRepository.saveAllAndFlush(List.of(
            firstIntermediary,
            secondIntermediary,
            firstNonIntermediary,
            secondNonIntermediary,
            inactiveIntermediary
        ));
        suspendService(inactiveService);

        JWSObject firstPage = getCollectionPage(2, null, Map.of("isIntermediary", "true"));
        Map<?, ?> firstPagination = (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) firstPagination.get("has_next_page"));
        JWSObject secondPage = getCollectionPage(
            2, (String) firstPagination.get("next_cursor"), Map.of("isIntermediary", "true"));
        Map<?, ?> secondPagination = (Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination");
        assertFalse((Boolean) secondPagination.get("has_next_page"));
        Set<String> intermediaryNames = new HashSet<>(collectionTradeNames(firstPage));
        intermediaryNames.addAll(collectionTradeNames(secondPage));
        assertEquals(
            Set.of("Intermediary true A", "Intermediary true B", "Inactive intermediary"),
            intermediaryNames
        );
        assertEquals(
            Set.of("Intermediary false A", "Intermediary false B", "Inactive intermediary"),
            Set.copyOf(collectionTradeNames(getCollectionPage(null, null, Map.of("isIntermediary", "false"))))
        );
        assertEquals(
            List.of("Intermediary true A"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "isIntermediary", "true",
                "legalName", "Intermediary Alpha"
            )))
        );

        Map<?, ?> matchingWrp = (Map<?, ?>) ((List<?>) getCollectionPage(null, null, Map.of(
            "isIntermediary", "true",
            "legalName", "Intermediary Alpha"
        )).getPayload().toJSONObject().get("data")).getFirst();
        assertEquals(2, ((List<?>) matchingWrp.get("services")).size());
    }

    @Test
    @DisplayName("Match both intermediary flags for mixed services")
    void matchesBothIntermediaryFlagsForMixedServices() throws Exception {
        WalletRelyingParty party =
            partyWithSearchData("Mixed services", "urn:example:mixed-services", "Mixed Services");
        WalletRelyingPartyService intermediary = party.getServices().getFirst();
        intermediary.setIntermediaryConfiguration(true, List.of(), List.of());
        WalletRelyingPartyService regular =
            new WalletRelyingPartyService("Regular service", party, List.of());
        regular.setIntermediaryConfiguration(false, List.of(), List.of());
        party.setServices(List.of(intermediary, regular));
        walletRelyingPartyRepository.saveAndFlush(party);

        for (String flag : List.of("true", "false")) {
            JWSObject page = getCollectionPage(null, null, Map.of("isIntermediary", flag));
            assertEquals(List.of("Mixed services"), collectionTradeNames(page));
            Map<?, ?> matchingWrp =
                (Map<?, ?>) ((List<?>) page.getPayload().toJSONObject().get("data")).getFirst();
            assertEquals(2, ((List<?>) matchingWrp.get("services")).size());
        }
    }

    @Test
    @DisplayName("Filter collection by exact provided attestation type before cursor pagination")
    void filtersCollectionByExactProvidedAttestationTypeBeforeCursorPagination() throws Exception {
        String attestationType = "https://schemas.example/attestations/payment";
        WalletRelyingParty firstMatch =
            partyWithSearchData("Provided attestation match A", "urn:example:attestation-a", "Attestation Alpha");
        WalletRelyingPartyService firstService = firstMatch.getServices().getFirst();
        firstService.setProvidesAttestations(List.of(
            new ProvidedAttestation("dc+sd-jwt", attestationType),
            new ProvidedAttestation("mso_mdoc", attestationType)
        ));
        WalletRelyingPartyService secondMatchingService =
            new WalletRelyingPartyService("Second matching service", firstMatch, List.of());
        secondMatchingService.setProvidesAttestations(List.of(
            new ProvidedAttestation("dc+sd-jwt", attestationType)
        ));
        WalletRelyingPartyService otherActiveService =
            new WalletRelyingPartyService("Other active service", firstMatch, List.of());
        firstMatch.setServices(List.of(firstService, secondMatchingService, otherActiveService));

        WalletRelyingParty secondMatch =
            partyWithSearchData("Provided attestation match B", "urn:example:attestation-b", "Attestation Beta");
        secondMatch.getServices().getFirst().setProvidesAttestations(List.of(
            new ProvidedAttestation("dc+sd-jwt", attestationType)
        ));

        WalletRelyingParty partialMatch =
            partyWithSearchData("Provided attestation partial", "urn:example:attestation-partial", "Other");
        partialMatch.getServices().getFirst().setProvidesAttestations(List.of(
            new ProvidedAttestation("dc+sd-jwt", attestationType + "/extended")
        ));

        WalletRelyingParty caseMismatch =
            partyWithSearchData("Provided attestation case mismatch", "urn:example:attestation-case", "Other");
        caseMismatch.getServices().getFirst().setProvidesAttestations(List.of(
            new ProvidedAttestation("dc+sd-jwt", "https://schemas.example/attestations/Payment")
        ));

        WalletRelyingParty inactiveServiceMatch =
            partyWithSearchData(
                "Inactive provided attestation service", "urn:example:attestation-inactive", "Other");
        WalletRelyingPartyService inactiveService = inactiveServiceMatch.getServices().getFirst();
        inactiveService.setProvidesAttestations(List.of(
            new ProvidedAttestation("dc+sd-jwt", attestationType)
        ));

        walletRelyingPartyRepository.saveAllAndFlush(List.of(
            firstMatch, secondMatch, partialMatch, caseMismatch, inactiveServiceMatch
        ));
        suspendService(inactiveService);

        assertEquals(
            Set.of(
                "Provided attestation match A",
                "Provided attestation match B",
                "Inactive provided attestation service"
            ),
            Set.copyOf(collectionTradeNames(getCollectionPage(null, null, Map.of(
                "providedAttestation", attestationType
            ))))
        );
        JWSObject firstPage = getCollectionPage(2, null, Map.of("providedAttestation", attestationType));
        Map<?, ?> firstPagination = (Map<?, ?>) firstPage.getPayload().toJSONObject().get("pagination");
        assertTrue((Boolean) firstPagination.get("has_next_page"));
        JWSObject secondPage = getCollectionPage(
            2, (String) firstPagination.get("next_cursor"), Map.of("providedAttestation", attestationType));
        Map<?, ?> secondPagination = (Map<?, ?>) secondPage.getPayload().toJSONObject().get("pagination");
        assertFalse((Boolean) secondPagination.get("has_next_page"));
        assertFalse(secondPagination.containsKey("next_cursor"));
        Set<String> pagedNames = new HashSet<>(collectionTradeNames(firstPage));
        pagedNames.addAll(collectionTradeNames(secondPage));
        assertEquals(
            Set.of(
                "Provided attestation match A",
                "Provided attestation match B",
                "Inactive provided attestation service"
            ),
            pagedNames
        );
        assertEquals(
            List.of("Provided attestation match A"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "providedAttestation", attestationType,
                "legalName", "Attestation Alpha"
            )))
        );
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of(
            "providedAttestation", attestationType + "/pay"
        ))).isEmpty());
        assertEquals(
            List.of("Provided attestation case mismatch"),
            collectionTradeNames(getCollectionPage(null, null, Map.of(
                "providedAttestation", "https://schemas.example/attestations/Payment"
            )))
        );
        assertTrue(collectionTradeNames(getCollectionPage(null, null, Map.of(
            "providedAttestation", "dc+sd-jwt"
        ))).isEmpty());

        Map<?, ?> matchingWrp = (Map<?, ?>) ((List<?>) getCollectionPage(null, null, Map.of(
            "providedAttestation", attestationType,
            "legalName", "Attestation Alpha"
        )).getPayload().toJSONObject().get("data")).getFirst();
        assertEquals(3, ((List<?>) matchingWrp.get("services")).size());
    }

    @Test
    @DisplayName("Batch fetch nested associations for a collection page")
    void batchFetchesNestedAssociationsForCollectionPage() throws Exception {
        List<WalletRelyingParty> parties = new ArrayList<>();
        for (int index = 0; index < 25; index++) {
            WalletRelyingParty party = partyNamed("Batch Party " + index);
            WalletRelyingPartyService service = party.getServices().getFirst();
            IntendedUse intendedUse = new IntendedUse(
                "intended-use-" + index,
                "2026-01-01",
                null,
                List.of(new MultiLangString("en", "Purpose")),
                List.of(new Policy("PrivacyStatement", "https://example.test/privacy"))
            );
            intendedUse.setCredentials(List.of(new Credential(
                "mso_mdoc",
                Map.of("doctype", "org.iso.18013-5.1.mDL"),
                List.of(Map.of("path", List.of("family_name")))
            )));
            service.setIntendedUses(List.of(intendedUse));
            parties.add(party);
        }
        walletRelyingPartyRepository.saveAllAndFlush(parties);

        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean statisticsWereEnabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        long statementCount;
        try {
            mockMvc.perform(get("/wrp").param("limit", "25"))
                .andExpect(status().isOk());
            statementCount = statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(statisticsWereEnabled);
        }

        assertTrue(statementCount > 0, "Expected Hibernate to measure SQL statements");
        assertTrue(
            statementCount <= 10,
            "Expected batched association loading, but collection mapping used "
                + statementCount + " SQL statements for " + parties.size() + " parties"
        );
    }

    @Test
    @DisplayName("Should return all service roles without an instance selection")
    void shouldReturnAllServiceRolesWithoutAnInstanceSelection() throws Exception {
        String orgno = TestDataGenerator.generateValidOrgno();
        WalletRelyingParty relyingParty = new WalletRelyingParty("Party", orgno, true, List.of());
        RelyingPartyInstance firstActiveInstance = new RelyingPartyInstance(List.of(
            new RelyingPartyEntitlement("urn:example:shared"),
            new RelyingPartyEntitlement("urn:example:first")
        ), List.of());
        WalletRelyingPartyService service = new WalletRelyingPartyService("Service", relyingParty, List.of(firstActiveInstance));
        relyingParty.getServices().add(service);
        service.setEntitlements(List.of("urn:example:shared", "urn:example:first", "urn:example:second",
            "urn:example:inactive-only", "urn:example:unselected"));

        RelyingPartyInstance secondActiveInstance = instanceWithEntitlements(
            "urn:example:shared", "urn:example:second");
        RelyingPartyInstance inactiveInstance = instanceWithEntitlements("urn:example:inactive-only");
        inactiveInstance.revoke();
        service.setRelyingPartyInstances(List.of(
            firstActiveInstance, secondActiveInstance, inactiveInstance));
        walletRelyingPartyRepository.saveAndFlush(relyingParty);

        String token = mockMvc.perform(get("/wrp/{identifier}", orgno))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
        Map<?, ?> data = (Map<?, ?>) JWSObject.parse(token).getPayload().toJSONObject().get("data");
        Map<?, ?> serviceData = (Map<?, ?>) ((List<?>) data.get("services")).getFirst();

        assertEquals(
            Set.of("urn:example:shared", "urn:example:first", "urn:example:second", "urn:example:inactive-only",
                "urn:example:unselected"),
            Set.copyOf((List<?>) serviceData.get("entitlements"))
        );
        assertEquals(List.of("Party"), collectionTradeNames(
            getCollectionPage(10, null, Map.of("entitlement", "urn:example:unselected"))));
    }

    @Test
    @DisplayName("Require API key for future write methods under WRP")
    void requiresApiKeyForFutureWriteMethodsUnderWrp() throws Exception {
        mockMvc.perform(put("/wrp"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Publish public key that verifies signed WRP response")
    void publishesPublicKeyThatVerifiesSignedWrpResponse() throws Exception {
        String orgno = TestDataGenerator.generateValidOrgno();
        WalletRelyingParty relyingParty = EntityGenerator.generateWalletRelyingParty(1);
        relyingParty.setOrgno(orgno);
        walletRelyingPartyRepository.saveAndFlush(relyingParty);

        String token = mockMvc.perform(get("/wrp/{identifier}", orgno))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
        JWSObject jws = JWSObject.parse(token);

        String jwksJson = mockMvc.perform(get("/wrp/jwks"))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.parseMediaType("application/jwk-set+json")))
            .andReturn()
            .getResponse()
            .getContentAsString();

        JWKSet jwkSet = JWKSet.parse(jwksJson);
        assertEquals(1, jwkSet.getKeys().size());
        ECKey key = (ECKey) jwkSet.getKeys().getFirst();
        assertEquals("wrp-test-key", key.getKeyID());
        assertEquals(Curve.P_256, key.getCurve());
        assertEquals(KeyUse.SIGNATURE, key.getKeyUse());
        assertNull(key.getD());
        assertEquals(jws.getHeader().getKeyID(), key.getKeyID());
        assertTrue(jws.verify(new ECDSAVerifier(key.toECPublicKey())));
    }

    private void assertSignedWrpResponse(
        String identifier,
        WalletRelyingParty expectedRelyingParty,
        String additionalIdentifier
    ) throws Exception {
        String token = mockMvc.perform(get("/wrp/{identifier}", identifier))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.parseMediaType("application/jwt")))
            .andExpect(header().string("x-jku-url", JWKS_URL))
            .andReturn()
            .getResponse()
            .getContentAsString();

        JWSObject jws = JWSObject.parse(token);
        assertEquals("JWT", jws.getHeader().getType().getType());
        assertEquals("wrp-test-key", jws.getHeader().getKeyID());
        assertTrue(jws.verify(new ECDSAVerifier((ECPublicKey) signingKeyPair.getPublic())));

        Map<String, Object> payload = jws.getPayload().toJSONObject();
        assertEquals("https://registry.example.test", payload.get("iss"));
        assertTrue(((Number) payload.get("iat")).longValue() > 0);

        Map<?, ?> data = (Map<?, ?>) payload.get("data");
        assertEquals(expectedRelyingParty.getTradeName(), data.get("tradeName"));
        assertEquals("https://registry.example.test/wrp", data.get("registryURI"));
        assertTrue(data.containsKey("isPSB"));
        assertFalse(data.containsKey("postalAddress"));
        assertFalse(data.containsKey("id"));
        assertEquals(
            List.of(Map.of("identifier", additionalIdentifier, "type", "urn:example:euid")),
            data.get("identifier")
        );
        Map<?, ?> service = (Map<?, ?>) ((List<?>) data.get("services")).getFirst();
        assertEquals(
            expectedRelyingParty.getServices().getFirst().getServiceTradeName(),
            service.get("serviceTradeName")
        );
        assertFalse(service.containsKey("serviceIdentifier"));
        assertFalse(service.containsKey("supportURI"));
        Map<?, ?> intendedUse = (Map<?, ?>) ((List<?>) service.get("intendedUses")).getFirst();
        assertEquals(List.of(Map.of(
            "type", "http://data.europa.eu/eudi/policy/privacy-statement",
            "policyURI", "https://example.test/privacy")), intendedUse.get("privacyPolicy"));
        Map<?, ?> credential = (Map<?, ?>) ((List<?>) intendedUse.get("credentials")).getFirst();
        assertEquals(Map.of("doctype_value", "org.iso.18013-5.1.mDL"), credential.get("meta"));
        assertEquals(
            List.of(Map.of("path", List.of("org.iso.18013.5.1", "family_name"))),
            credential.get("claims")
        );
    }

    private void suspendService(WalletRelyingPartyService service) {
        suspendService(service, LocalDate.now(ZoneOffset.UTC));
    }

    private void suspendService(WalletRelyingPartyService service, LocalDate suspendedAt) {
        jdbcTemplate.update(
            "UPDATE wallet_relying_party_service SET status = ?, suspended_at = ? WHERE id = ?",
            WalletRelyingPartyService.STATUS_SUSPENDED,
            java.sql.Date.valueOf(suspendedAt),
            service.getId()
        );
    }

    private static void assertServiceLifecycleFields(
        Map<?, ?> relyingPartyResponse,
        WalletRelyingPartyService expectedService
    ) {
        Map<?, ?> service = findServiceInResponse(relyingPartyResponse, expectedService);

        assertEquals(expectedService.getStatus(), service.get("status"));
        assertEquals(expectedService.getCreatedAt().toString(), service.get("createdAt"));
        assertLifecycleDate(service, "suspendedAt", expectedService.getSuspendedAt());
        assertLifecycleDate(service, "revokedAt", expectedService.getRevokedAt());
    }

    private static void assertSuspendedServiceLifecycleFields(
        Map<?, ?> relyingPartyResponse,
        WalletRelyingPartyService expectedService,
        LocalDate suspendedAt
    ) {
        Map<?, ?> service = findServiceInResponse(relyingPartyResponse, expectedService);

        assertEquals(WalletRelyingPartyService.STATUS_SUSPENDED, service.get("status"));
        assertEquals(expectedService.getCreatedAt().toString(), service.get("createdAt"));
        assertLifecycleDate(service, "suspendedAt", suspendedAt);
    }

    private static Map<?, ?> findServiceInResponse(
        Map<?, ?> relyingPartyResponse,
        WalletRelyingPartyService expectedService
    ) {
        return ((List<?>) relyingPartyResponse.get("services")).stream()
            .map(item -> (Map<?, ?>) item)
            .filter(item -> expectedService.getServiceTradeName().equals(item.get("serviceTradeName")))
            .findFirst()
            .orElseThrow();
    }

    private static void assertLifecycleDate(Map<?, ?> service, String field, LocalDate expectedDate) {
        if (expectedDate == null) {
            assertFalse(service.containsKey(field));
        } else {
            assertEquals(expectedDate.toString(), service.get(field));
        }
    }

    private JWSObject getCollectionPage(Integer limit, String cursor) throws Exception {
        return getCollectionPage(limit, cursor, Map.of());
    }

    private JWSObject getCollectionPage(
        Integer limit,
        String cursor,
        Map<String, String> filters
    ) throws Exception {
        var request = get("/wrp");
        if (limit != null) {
            request.param("limit", limit.toString());
        }
        if (cursor != null) {
            request.param("cursor", cursor);
        }
        filters.forEach((name, value) -> request.param(name, value));
        String token = mockMvc.perform(request)
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.parseMediaType("application/jwt")))
            .andExpect(header().string("x-jku-url", JWKS_URL))
            .andReturn()
            .getResponse()
            .getContentAsString();

        JWSObject jws = JWSObject.parse(token);
        assertEquals("JWT", jws.getHeader().getType().getType());
        assertEquals("wrp-test-key", jws.getHeader().getKeyID());
        assertTrue(jws.verify(new ECDSAVerifier((ECPublicKey) signingKeyPair.getPublic())));
        return jws;
    }

    private List<String> collectionTradeNames(JWSObject jws) {
        return ((List<?>) jws.getPayload().toJSONObject().get("data")).stream()
            .map(item -> (String) ((Map<?, ?>) item).get("tradeName"))
            .toList();
    }

    private WalletRelyingParty partyWithSearchData(
        String tradeName,
        String registeredIdentifier,
        String legalName
    ) {
        WalletRelyingParty party = partyNamed(tradeName);
        party.setIdentifier(List.of(new Identifier("urn:example:test", registeredIdentifier)));
        party.setLegalPerson(new LegalPerson(List.of(legalName), List.of()));
        return party;
    }

    private IntendedUse intendedUseWithClaims(String identifier, List<Map<String, Object>> claims) {
        IntendedUse intendedUse = new IntendedUse(
            identifier,
            "2026-01-01",
            null,
            List.of(new MultiLangString("en", "Purpose")),
            List.of(new Policy("PrivacyStatement", "https://example.test/privacy"))
        );
        intendedUse.setCredentials(List.of(new Credential(
            "mso_mdoc",
            Map.of("doctype", "org.iso.18013-5.1.mDL"),
            claims
        )));
        return intendedUse;
    }

    private IntendedUse intendedUseWithCredentials(
        String identifier,
        String revokedAt,
        List<Credential> credentials
    ) {
        IntendedUse intendedUse = new IntendedUse(
            identifier,
            "2026-01-01",
            revokedAt,
            List.of(new MultiLangString("en", "Purpose")),
            List.of(new Policy("PrivacyStatement", "https://example.test/privacy"))
        );
        intendedUse.setCredentials(credentials);
        return intendedUse;
    }

    private WalletRelyingParty partyWithCredentialFormats(String name, String... formats) {
        WalletRelyingParty party = partyWithSearchData(name, "urn:example:" + name, name);
        party.getServices().getFirst().setIntendedUses(List.of(intendedUseWithCredentials(
            "format-intended-use",
            null,
            Arrays.stream(formats)
                .map(format -> new Credential(
                    format, Map.of("vct_values", List.of("urn:example:pid")), List.of(claimPath("birthdate"))))
                .toList()
        )));
        return party;
    }

    private Credential credentialWithMeta(Map<String, Object> meta) {
        return new Credential("dc+sd-jwt", meta, List.of(claimPath("credential-meta-claim")));
    }

    private Map<String, Object> claimPath(Object... pathParts) {
        return Map.of("path", Arrays.asList(pathParts));
    }

    private WalletRelyingParty partyNamed(String tradeName) {
        WalletRelyingParty party = EntityGenerator.generateWalletRelyingParty(1);
        party.setOrgno(TestDataGenerator.generateValidOrgno());
        party.setTradeName(tradeName);
        return party;
    }

    private RelyingPartyInstance instanceWithEntitlements(String... entitlements) {
        return new RelyingPartyInstance(
            Arrays.stream(entitlements).map(RelyingPartyEntitlement::new).toList(),
            List.of()
        );
    }
}
