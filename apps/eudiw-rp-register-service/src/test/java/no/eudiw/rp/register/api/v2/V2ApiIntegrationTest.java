package no.eudiw.rp.register.api.v2;

import jakarta.persistence.EntityManagerFactory;
import no.eudiw.rp.register.api.v2.endpoints.entities.RegistrationDetailsResponse;
import no.eudiw.rp.register.api.v2.resource.IdentifierResource;
import no.eudiw.rp.register.api.v2.resource.LawResource;
import no.eudiw.rp.register.api.v2.resource.LegalPersonResource;
import no.eudiw.rp.register.api.v2.resource.MultiLangStringResource;
import no.eudiw.rp.register.api.v2.resource.PolicyResource;
import no.eudiw.rp.register.api.v2.resource.ProvidedAttestationResource;
import no.eudiw.rp.register.api.v2.resource.ServiceReferenceResource;
import no.eudiw.rp.register.api.v2.resource.SupervisoryAuthorityResource;
import no.eudiw.rp.register.domain.Entitlement;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.certificates.AccessCertificate;
import no.eudiw.rp.register.domain.certificates.IssuerCertificate;
import no.eudiw.rp.register.domain.certificates.PKCS10CertificationRequestConverter;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import no.eudiw.rp.register.integrations.certificateservice.CertificateServiceClient;
import no.eudiw.rp.register.repository.EntitlementRepository;
import no.eudiw.rp.register.repository.RelyingPartyInstanceRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyRepository;
import no.eudiw.rp.register.repository.WalletRelyingPartyServiceRepository;
import no.eudiw.rp.register.testdata.CertificatesGenerator;
import no.eudiw.rp.register.testdata.EntityGenerator;
import no.eudiw.rp.register.testdata.TestDataGenerator;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("junit")
class V2ApiIntegrationTest {

    private static final String API_KEY = "junit-api-key";
    private static final String RELYING_PARTY = """
        {"tradeName":"Updated party","isPSB":false,"country":"NO",
         "legalPerson":{"legalName":["Legal name"],"establishedByLaw":[]},
         "identifier":[{"type":"EUID","identifier":"NO-123"}],
         "policy":[{"type":"PrivacyPolicy","policyURI":"https://example.test/privacy"}],
         "email":["contact@example.test"]}
        """;
    private static final String RELYING_PARTY_SERVICE = """
        {"serviceTradeName":"Test service","serviceIdentifier":"service-1",
         "supportURI":"https://example.test/support",
         "srvDescription":[{"lang":"en","content":"Test service"}],
         "isIntermediary":false}
        """;
    private static final String RELYING_PARTY_INSTANCE = """
        {"relyingPartyEntitlements":[],"relyingPartyEaas":[]}
        """;
    private static final String PRIVACY_STATEMENT_TYPE = "http://data.europa.eu/eudi/policy/privacy-statement";
    private static final String INTENDED_USE = """
        {"purpose":[{"lang":"en","content":"Verify identity"}],
         "privacyPolicy":[{"type":"http://data.europa.eu/eudi/policy/privacy-statement","policyURI":"https://example.test/privacy"}],
         "credentials":[{"format":"dc+sd-jwt","meta":{"vct_values":["urn:example:pid"]},
                         "claims":[{"path":["given_name"]}]}]}
        """;

    private static final String MDOC_INTENDED_USE = """
        {"purpose":[{"lang":"en","content":"Verify identity"}],
         "privacyPolicy":[{"type":"http://data.europa.eu/eudi/policy/privacy-statement","policyURI":"https://example.test/privacy"}],
         "credentials":[{"format":"mso_mdoc","displayName":"Driving licence",
                         "meta":{"doctype":"org.iso.18013.5.1.mDL"},
                         "claims":[{"path":["org.iso.18013.5.1","given_name"]}]}]}
        """;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private WalletRelyingPartyRepository relyingPartyRepository;
    @Autowired
    private WalletRelyingPartyServiceRepository relyingPartyServiceRepository;
    @Autowired
    private RelyingPartyInstanceRepository relyingPartyInstanceRepository;
    @Autowired
    private EntitlementRepository entitlementRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManagerFactory entityManagerFactory;
    @MockitoBean
    private CertificateServiceClient certificateServiceClient;

    private Entitlement testEntitlement;

    @BeforeEach
    void clearRegistrations() {
        relyingPartyInstanceRepository.deleteAll();
        relyingPartyRepository.deleteAll();
    }

    @AfterEach
    void removeTestEntitlement() {
        if (testEntitlement != null) {
            relyingPartyInstanceRepository.deleteAll();
            relyingPartyRepository.deleteAll();
            entitlementRepository.delete(testEntitlement);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/v1/rp/00000000-0000-0000-0000-000000000001",
        "/v1/rp/00000000-0000-0000-0000-000000000001/certs/access",
        "/v1/entitlement",
        "/v1/credential-issuers"
    })
    @DisplayName("Should return 404 for retired V1 routes")
    void shouldReturnNotFoundForRetiredV1Routes(String path) throws Exception {
        request(get(path)).andExpect(status().isNotFound())
            .andExpect(result -> assertInstanceOf(NoResourceFoundException.class, result.getResolvedException()));
    }

    @Test
    @DisplayName("Should return issuer URLs with batched queries for instance search")
    void shouldReturnIssuerUrlsWithBatchedQueriesForInstanceSearch() throws Exception {
        String role = " urn:example:Issuer ";
        List<WalletRelyingPartyService> services = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            var instance = EntityGenerator.generateRelyingPartyInstance(
                "Batch service " + index, List.of(new RelyingPartyEntitlement(role)), List.of(), List.of());
            var service = instance.getWalletRelyingPartyService();

            if (index % 2 == 0) {
                service.setCredentialIssuerUrl(role, "https://issuer.example/Issuer/" + index + " ");
            }

            services.add(service);
        }

        relyingPartyRepository.saveAndFlush(new WalletRelyingParty(
            "Batch party", TestDataGenerator.generateValidOrgno(), true, services));

        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean statisticsWereEnabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        try {
            JsonNode response = read(get("/v2/instances").param("pageSize", "100"));
            JsonNode content = response.get("content");
            assertEquals(100, content.size());

            for (JsonNode instance : content) {
                String serviceName = instance.get("serviceTradeName").asString();
                int index = Integer.parseInt(serviceName.substring("Batch service ".length()));
                JsonNode roles = instance.get("relyingPartyEntitlements");

                assertEquals(1, roles.size());
                assertEquals(role, roles.get(0).get("entitlement").asString());

                JsonNode issuerUrl = roles.get(0).path("credentialIssuerUrl");

                if (index % 2 == 0) {
                    assertEquals("https://issuer.example/Issuer/" + index + " ", issuerUrl.asString());
                } else {
                    assertTrue(issuerUrl.isMissingNode() || issuerUrl.isNull());
                }
            }

            var urlStatistics = statistics.getEntityStatistics(
                no.eudiw.rp.register.domain.ServiceEntitlement.class.getName());
            assertEquals(100, urlStatistics.getLoadCount());
            assertEquals(0, urlStatistics.getFetchCount());
        } finally {
            statistics.setStatisticsEnabled(statisticsWereEnabled);
        }
    }

    @Test
    @DisplayName("Should make a new relying party available for services and registrations")
    void shouldMakeNewRelyingPartyAvailableForServicesAndRegistrations() throws Exception {
        String orgno = TestDataGenerator.generateValidOrgno();
        assertTrue(read(get("/v2/relying-parties").param("orgno", orgno)).get("content").isEmpty());
        assertEquals(0, relyingPartyRepository.count());

        JsonNode relyingParty = read(post("/v2/relying-parties"), "{\"orgno\":\"" + orgno + "\"}");
        String relyingPartyId = relyingParty.get("id").asString();
        assertEquals("https://registry.example.test/wrp", relyingParty.get("registryURI").asString());
        assertEquals(0, relyingPartyServiceRepository.count());
        request(post("/v2/relying-parties"), "{\"orgno\":\"" + orgno + "\"}")
            .andExpect(status().isBadRequest());
        assertEquals(relyingPartyId,
            read(get("/v2/relying-parties").param("orgno", orgno)).at("/content/0/id").asString());

        String relyingPartyServiceId = read(post("/v2/relying-parties/" + relyingPartyId + "/services"),
            RELYING_PARTY_SERVICE).get("id").asString();
        assertEquals(0, relyingPartyInstanceRepository.count());
        String relyingPartyInstanceId = read(post("/v2/services/" + relyingPartyServiceId + "/instances"),
            RELYING_PARTY_INSTANCE).get("id").asString();

        assertEquals(relyingPartyServiceId,
            read(get("/v2/relying-parties/" + relyingPartyId)).at("/serviceIds/0").asString());
        assertEquals(relyingPartyId,
            read(get("/v2/services/" + relyingPartyServiceId)).get("partyId").asString());
        assertEquals(relyingPartyServiceId,
            read(get("/v2/instances/" + relyingPartyInstanceId)).get("serviceId").asString());
        assertEquals(relyingPartyServiceId,
            read(get("/v2/services").param("partyId", relyingPartyId)).at("/content/0/id").asString());
        assertEquals(relyingPartyInstanceId,
            read(get("/v2/instances").param("serviceId", relyingPartyServiceId).param("orgno", orgno))
                .at("/content/0/id").asString());
        assertEquals(1, relyingPartyRepository.count());
        assertEquals(1, relyingPartyServiceRepository.count());
        assertEquals(1, relyingPartyInstanceRepository.count());
    }

    @Test
    @DisplayName("Should reject a service entitlement that differs from its catalog URI only by case")
    void shouldRejectCaseVariantOfCatalogEntitlementWhenCreatingService() throws Exception {
        String relyingPartyId = read(post("/v2/relying-parties"),
            "{\"orgno\":\"" + TestDataGenerator.generateValidOrgno() + "\"}").get("id").asString();
        String submittedEntitlement = "https://uri.etsi.org/19475/Entitlement/service_provider";
        String serviceRequest = RELYING_PARTY_SERVICE.replace("\"isIntermediary\":false",
            "\"entitlements\":[\"" + submittedEntitlement + "\"],\"isIntermediary\":false");

        request(post("/v2/relying-parties/" + relyingPartyId + "/services"), serviceRequest)
            .andExpect(status().isBadRequest());

        assertEquals(0, relyingPartyServiceRepository.count());
    }

    @ParameterizedTest
    @ValueSource(strings = {"sub-role", "http://[broken"})
    @DisplayName("Should reject a sub-entitlement that is not an absolute URI when creating a service")
    void shouldRejectNonAbsoluteSubEntitlementWhenCreatingService(String subEntitlement) throws Exception {
        String relyingPartyId = read(post("/v2/relying-parties"),
            "{\"orgno\":\"" + TestDataGenerator.generateValidOrgno() + "\"}").get("id").asString();
        String serviceRequest = RELYING_PARTY_SERVICE.replace("\"isIntermediary\":false",
            "\"subEntitlements\":[\"" + subEntitlement + "\"],\"isIntermediary\":false");

        request(post("/v2/relying-parties/" + relyingPartyId + "/services"), serviceRequest)
            .andExpect(status().isBadRequest());

        assertEquals(0, relyingPartyServiceRepository.count());
    }

    @Test
    @DisplayName("Should reject a non-absolute sub-entitlement when updating a service")
    void shouldRejectNonAbsoluteSubEntitlementWhenUpdatingService() throws Exception {
        Registration registration = createRegistration();
        String serviceRequest = RELYING_PARTY_SERVICE.replace("\"isIntermediary\":false",
            "\"subEntitlements\":[\"sub-role\"],\"isIntermediary\":false");

        request(put(registration.relyingPartyServicePath()), serviceRequest)
            .andExpect(status().isBadRequest());

        assertTrue(read(get(registration.relyingPartyServicePath())).get("subEntitlements").isEmpty());
    }

    @Test
    @DisplayName("Should create instances for a new or existing organization")
    void shouldCreateInstancesForNewOrExistingOrganization() throws Exception {
        String orgno = TestDataGenerator.generateValidOrgno();
        String entitlement = "urn:test:registration";
        testEntitlement = entitlementRepository.saveAndFlush(
            new Entitlement(entitlement, true, "Registration", "test-ca"));
        String request = """
            {"orgno":"%s","serviceTradeName":"Test service",
             "relyingPartyEntitlements":[{"entitlement":"%s"}]}
            """.formatted(orgno, entitlement);

        JsonNode firstInstance = read(post("/v2/instances"), request);
        JsonNode secondInstance = read(post("/v2/instances"),
            request.replace("Test service", "Second service"));

        assertAll(
            () -> assertEquals(orgno, firstInstance.get("orgno").asString()),
            () -> assertEquals("Test service", firstInstance.get("serviceTradeName").asString()),
            () -> assertEquals(entitlement,
                firstInstance.at("/relyingPartyEntitlements/0/entitlement").asString()),
            () -> assertTrue(firstInstance.get("relyingPartyEaas").isEmpty()),
            () -> assertNotEquals(firstInstance.get("id"), secondInstance.get("id")),
            () -> assertEquals(1, relyingPartyRepository.count()),
            () -> assertEquals(2, relyingPartyServiceRepository.count()),
            () -> assertEquals(2, relyingPartyInstanceRepository.count()));
    }

    @Test
    @DisplayName("Should reject invalid instance creation requests without persisting data")
    void shouldRejectInvalidInstanceCreationRequestsWithoutPersistingData() throws Exception {
        String orgno = TestDataGenerator.generateValidOrgno();
        String validRequest = """
            {"orgno":"%s","serviceTradeName":"Test service",
             "relyingPartyEntitlements":[{"entitlement":"urn:test"}]}
            """.formatted(orgno);

        List<String> invalidRequests = List.of(
            validRequest.replace("\"orgno\":\"" + orgno + "\"", "\"orgno\":\"invalid\""),
            validRequest.replace("\"serviceTradeName\":\"Test service\"", "\"serviceTradeName\":\" \""),
            validRequest.replace("\"relyingPartyEntitlements\":[{\"entitlement\":\"urn:test\"}]",
                "\"relyingPartyEntitlements\":[]"),
            validRequest.replace("\"entitlement\":\"urn:test\"", "\"entitlement\":\" \"")
        );

        for (String invalidRequest : invalidRequests) {
            request(post("/v2/instances"), invalidRequest).andExpect(status().isBadRequest());
        }

        assertAll(
            () -> assertEquals(0, relyingPartyRepository.count()),
            () -> assertEquals(0, relyingPartyServiceRepository.count()),
            () -> assertEquals(0, relyingPartyInstanceRepository.count()));
    }

    @Test
    @DisplayName("Should update service basic information and keep sub-roles, instances and intended uses")
    void shouldUpdateServiceBasicInformationAndKeepOtherServiceData() throws Exception {
        Registration registration = createRegistration();
        read(put(registration.relyingPartyServicePath()),
            RELYING_PARTY_SERVICE.replace("\"isIntermediary\":false",
                "\"subEntitlements\":[\"https://example.test/entitlements/sub-role\"],\"isIntermediary\":false"));
        JsonNode intendedUse = read(post(registration.intendedUsesPath()), INTENDED_USE);
        JsonNode before = read(get(registration.relyingPartyServicePath()));

        JsonNode updated = read(patch(registration.relyingPartyServicePath()), """
            {"serviceTradeName":"Renamed service","serviceIdentifier":" ","email":"post@example.test",
             "srvDescription":[{"lang":"nb","content":"Ny beskrivelse"}]}
            """);

        assertAll(
            () -> assertEquals("Renamed service", updated.get("serviceTradeName").asString()),
            () -> assertTrue(updated.get("serviceIdentifier").isNull()),
            () -> assertTrue(updated.get("supportURI").isNull()),
            () -> assertEquals("post@example.test", updated.get("email").asString()),
            () -> assertEquals("Ny beskrivelse", updated.at("/srvDescription/0/content").asString()),
            () -> assertEquals(1, updated.get("srvDescription").size()),
            () -> assertEquals(before.get("subEntitlements"), updated.get("subEntitlements")),
            () -> assertEquals(before.get("instanceIds"), updated.get("instanceIds")),
            () -> assertEquals(intendedUse.get("id"), updated.at("/intendedUseIds/0")),
            () -> assertEquals("Renamed service", read(get("/v2/registrations/"
                + registration.relyingPartyInstanceId())).get("serviceTradeName").asString()));

        request(patch(registration.relyingPartyServicePath()), "{\"serviceTradeName\":\"Renamed service\"}")
            .andExpect(status().isBadRequest());
        request(patch(registration.relyingPartyServicePath()),
            "{\"serviceTradeName\":\"Renamed service\",\"srvDescription\":[{\"lang\":\"nb\",\"content\":\"x\"}],"
                + "\"supportURI\":\"invalid URI\"}")
            .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Should return organization and service names in instance search without certificate service calls")
    void shouldReturnOrganizationAndServiceNamesInInstanceSearch() throws Exception {
        Registration registration = createRegistration();
        JsonNode relyingParty = read(put(registration.relyingPartyPath()), RELYING_PARTY);

        JsonNode searchResult = read(get("/v2/instances")
            .param("orgno", relyingParty.get("orgno").asString())
            .param("searchTerm", "Legal name")).at("/content/0");

        assertAll(
            () -> assertEquals(registration.relyingPartyInstanceId(), searchResult.get("id").asString()),
            () -> assertEquals(relyingParty.get("orgno"), searchResult.get("orgno")),
            () -> assertEquals("Legal name", searchResult.get("organizationName").asString()),
            () -> assertEquals("Test service", searchResult.get("serviceTradeName").asString()));
        verifyNoInteractions(certificateServiceClient);
    }

    @Test
    @DisplayName("Should exclude synthetic organizations from instance search only when requested")
    void shouldExcludeSyntheticOrganizationsFromInstanceSearchOnlyWhenRequested() throws Exception {
        Registration registration = createRegistration();
        setOrgno(registration, "123456785");

        JsonNode unfilteredResults = read(get("/v2/instances"));
        JsonNode filteredResults = read(get("/v2/instances").param("hideSyntheticOrgnos", "true"));

        assertEquals(registration.relyingPartyInstanceId(), unfilteredResults.at("/content/0/id").asString());
        assertTrue(filteredResults.get("content").isEmpty());
    }

    @Test
    @DisplayName("Should exclude synthetic organizations from service search only when requested")
    void shouldExcludeSyntheticOrganizationsFromServiceSearchOnlyWhenRequested() throws Exception {
        Registration registration = createRegistration();
        setOrgno(registration, "123456785");

        JsonNode unfilteredResults = read(get("/v2/services"));
        JsonNode filteredResults = read(get("/v2/services").param("hideSyntheticOrgnos", "true"));

        assertEquals(registration.relyingPartyServiceId(), unfilteredResults.at("/content/0/id").asString());
        assertTrue(filteredResults.get("content").isEmpty());
    }

    @Test
    @DisplayName("Should order service search by organization number when sorting by orgno")
    void shouldOrderServiceSearchByOrganizationNumberWhenSortingByOrgno() throws Exception {
        Registration highOrgno = createRegistration();
        Registration lowOrgno = createRegistration();
        setOrgno(highOrgno, "999999999");
        setOrgno(lowOrgno, "800000001");

        JsonNode searchResult = read(get("/v2/services").param("sort", "orgno"));

        List<String> organizationNumbers = new ArrayList<>();
        searchResult.get("content").forEach(service -> organizationNumbers.add(service.get("orgno").asString()));
        assertEquals(List.of("800000001", "999999999"), organizationNumbers);
    }

    @Test
    @DisplayName("Should sort by displayed service status before pagination")
    void shouldSortByDisplayedServiceStatusBeforePagination() throws Exception {
        // Give the legacy service the lower ID so raw-status sorting cannot pass by chance.
        var activeRegistrations = new ArrayList<>(List.of(createRegistration(), createRegistration()));
        activeRegistrations.sort(Comparator.comparing(Registration::relyingPartyServiceId));
        Registration revokedParentService = activeRegistrations.getFirst();
        Registration activeService = activeRegistrations.getLast();
        Registration revokedService = createRegistration();
        Registration suspendedService = createRegistration();
        revokeParty(revokedParentService.relyingPartyId());
        request(patch(revokedService.relyingPartyServicePath() + "/revoke"))
            .andExpect(status().isNoContent());
        suspendService(suspendedService);

        List<String> orderedServices = new ArrayList<>();
        for (int page = 0; page < 4; page++) {
            JsonNode searchResult = read(get("/v2/services")
                .param("includeInactive", "true")
                .param("sort", "status")
                .param("pageSize", "1")
                .param("page", Integer.toString(page)));

            assertEquals(4, searchResult.at("/page/totalElements").asInt());
            orderedServices.add(searchResult.at("/content/0/id").asString());
        }

        List<String> revokedServices = List.of(
            revokedParentService.relyingPartyServiceId(), revokedService.relyingPartyServiceId())
            .stream().sorted().toList();
        assertEquals(List.of(activeService.relyingPartyServiceId(), revokedServices.getFirst(),
            revokedServices.getLast(), suspendedService.relyingPartyServiceId()), orderedServices);
    }

    @Test
    @DisplayName("Should find a service by organization number, relying party name or service name")
    void shouldFindServiceByOrganizationNumberRelyingPartyNameOrServiceName() throws Exception {
        Registration registration = createRegistration();
        JsonNode relyingParty = read(put(registration.relyingPartyPath()), RELYING_PARTY);
        String orgno = relyingParty.get("orgno").asString();

        for (String searchTerm : List.of(orgno, "Legal name", "Test service")) {
            JsonNode searchResult = read(get("/v2/services").param("searchTerm", searchTerm));

            assertEquals(1, searchResult.get("content").size(), searchTerm);
            assertEquals(registration.relyingPartyServiceId(),
                searchResult.at("/content/0/id").asString(), searchTerm);
        }
    }

    @Test
    @DisplayName("Should return organization, service name and roles in service search")
    void shouldReturnOrganizationServiceNameAndRolesInServiceSearch() throws Exception {
        Registration registration = createRegistration();
        JsonNode relyingParty = read(put(registration.relyingPartyPath()), RELYING_PARTY);
        String role = "urn:test:issuer:" + UUID.randomUUID();
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(role, true, "Issuer", "test-ca"));
        registerServiceEntitlements(registration, role);

        JsonNode searchResult = read(get("/v2/services")
            .param("orgno", relyingParty.get("orgno").asString())).at("/content/0");

        assertAll(
            () -> assertEquals(registration.relyingPartyServiceId(), searchResult.get("id").asString()),
            () -> assertEquals(relyingParty.get("orgno"), searchResult.get("orgno")),
            () -> assertEquals("Legal name", searchResult.get("organizationName").asString()),
            () -> assertEquals("Test service", searchResult.get("serviceTradeName").asString()),
            () -> assertEquals(role, searchResult.at("/entitlements/0").asString()),
            () -> assertFalse(searchResult.has("credentialIssuerUrls")));
    }

    @Test
    @DisplayName("Should exclude a deactivated service from service search by default")
    void shouldExcludeDeactivatedServiceFromServiceSearchByDefault() throws Exception {
        Registration registration = createRegistration();
        suspendService(registration);

        JsonNode defaultServices = read(get("/v2/services"));
        JsonNode allServices = read(get("/v2/services").param("includeInactive", "true"));

        assertTrue(defaultServices.get("content").isEmpty());
        assertEquals(registration.relyingPartyServiceId(), allServices.at("/content/0/id").asString());
    }

    @Test
    @DisplayName("Should include suspended services when the party filter omits the inactive filter")
    void shouldIncludeSuspendedServicesWhenThePartyFilterOmitsTheInactiveFilter() throws Exception {
        Registration registration = createRegistration();
        suspendService(registration);

        JsonNode services = read(get("/v2/services").param("partyId", registration.relyingPartyId()));

        assertEquals(1, services.get("content").size());
        assertEquals(registration.relyingPartyServiceId(), services.at("/content/0/id").asString());
    }

    @Test
    @DisplayName("Should exclude suspended services when the party filter requests active services")
    void shouldExcludeSuspendedServicesWhenThePartyFilterRequestsActiveServices() throws Exception {
        Registration registration = createRegistration();
        suspendService(registration);

        JsonNode services = read(get("/v2/services")
            .param("partyId", registration.relyingPartyId())
            .param("includeInactive", "false"));

        assertTrue(services.get("content").isEmpty());
    }

    @Test
    @DisplayName("Should include services of a revoked party when the inactive filter is omitted")
    void shouldIncludeServicesOfARevokedPartyWhenTheInactiveFilterIsOmitted() throws Exception {
        Registration revokedParty = createRegistration();
        Registration activeParty = createRegistration();
        revokeParty(revokedParty.relyingPartyId());

        JsonNode revokedPartyServices = read(get("/v2/services")
            .param("partyId", revokedParty.relyingPartyId()));
        assertEquals(1, revokedPartyServices.get("content").size());
        JsonNode revokedPartyService = revokedPartyServices.at("/content/0");
        JsonNode activePartyService = read(get("/v2/services")
            .param("partyId", activeParty.relyingPartyId())).at("/content/0");

        assertAll(
            () -> assertEquals("active", revokedPartyService.get("status").asString()),
            () -> assertTrue(revokedPartyService.get("partyRevoked").asBoolean()),
            () -> assertFalse(activePartyService.get("partyRevoked").asBoolean()));
    }

    @Test
    @DisplayName("Should require every selected role in service search")
    void shouldRequireEverySelectedRoleInServiceSearch() throws Exception {
        Registration bothRoles = createRegistration();
        String firstRole = "urn:test:issuer:" + UUID.randomUUID();
        String secondRole = firstRole + ":second";
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(firstRole, true, "Issuer", "test-ca"));
        Entitlement secondEntitlement = entitlementRepository.saveAndFlush(
            new Entitlement(secondRole, true, "Reader", "test-ca"));
        registerServiceEntitlements(bothRoles, firstRole, secondRole);
        Registration oneRole = createRegistration();
        registerServiceEntitlements(oneRole, firstRole);

        JsonNode searchResult = read(get("/v2/services").param("requiredEntitlements", firstRole, secondRole));

        assertEquals(1, searchResult.get("content").size());
        assertEquals(bothRoles.relyingPartyServiceId(), searchResult.at("/content/0/id").asString());
        entitlementRepository.delete(secondEntitlement);
    }

    @Test
    @DisplayName("Should create and reload manual proofs without changing DCQL path values")
    void shouldCreateAndReloadManualProofsWithoutChangingDcqlPathValues() throws Exception {
        Registration registration = createRegistration();
        String requestBody = """
            {"purpose":[{"lang":"nn","content":"Identifisere brukaren"}],
             "privacyPolicy":[{"type":"http://data.europa.eu/eudi/policy/privacy-statement",
                               "policyURI":"https://example.test/privacy"}],
             "credentials":[{"format":"dc+sd-jwt","displayName":"Norsk ID-bevis",
                             "meta":{"vct_values":["urn:example:norsk-id"]},
                             "claims":[{"path":["items",0,null,2147483648,9223372036854775808," name "]}]}]}
            """;
        var expectedPath = objectMapper.readTree("[\"items\",0,null,2147483648,9223372036854775808,\" name \"]");

        JsonNode created = read(post(registration.intendedUsesPath()), requestBody);
        JsonNode stored = read(get(registration.intendedUsesPath())).get(0);

        for (JsonNode intendedUse : List.of(created, stored)) {
            assertEquals("Norsk ID-bevis", intendedUse.at("/credentials/0/displayName").asString());
            assertEquals(expectedPath, intendedUse.at("/credentials/0/claims/0/path"));
        }

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            var service = relyingPartyServiceRepository.findById(UUID.fromString(registration.relyingPartyServiceId()))
                .orElseThrow();
            var credential = service.getIntendedUses().getFirst().getCredentials().getFirst();
            assertEquals("Norsk ID-bevis", credential.getDisplayName());
            assertEquals(java.util.Arrays.asList("items", 0, null, 2147483648L,
                new java.math.BigInteger("9223372036854775808"), " name "), credential.getClaims().getFirst().get("path"));
        });
    }

    @Test
    @DisplayName("Should create and reload an mdoc credential with its document type and requested claim")
    void shouldCreateAndReloadAnMdocCredentialWithItsDocumentTypeAndRequestedClaim() throws Exception {
        Registration registration = createRegistration();
        JsonNode created = read(post(registration.intendedUsesPath()), MDOC_INTENDED_USE);
        JsonNode stored = read(get(registration.intendedUsesPath())).get(0);
        JsonNode expectedCredential = objectMapper.readTree(MDOC_INTENDED_USE).at("/credentials/0");

        for (JsonNode intendedUse : List.of(created, stored)) {
            assertEquals(expectedCredential, intendedUse.at("/credentials/0"));
        }

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            var service = relyingPartyServiceRepository
                .findById(UUID.fromString(registration.relyingPartyServiceId()))
                .orElseThrow();
            var credential = service.getIntendedUses().getFirst()
                .getCredentials().getFirst();

            assertEquals("mso_mdoc", credential.getFormat());
            assertEquals("Driving licence", credential.getDisplayName());
            assertEquals(Map.of("doctype", "org.iso.18013.5.1.mDL"), credential.getMeta());
            assertEquals(List.of(Map.of("path", List.of("org.iso.18013.5.1", "given_name"))), credential.getClaims());
        });
    }

    @Test
    @DisplayName("Should preserve multiple privacy statements when revoking and creating an intended use")
    void shouldPreserveMultiplePrivacyStatementsWhenRevokingAndCreatingAnIntendedUse() throws Exception {
        Registration registration = createRegistration();
        String policies = """
            [{"type":"http://data.europa.eu/eudi/policy/privacy-statement","policyURI":"https://example.test/privacy"},
             {"type":"http://data.europa.eu/eudi/policy/privacy-statement","policyURI":"https://example.test/privacy-nn"}]
            """;
        String requestBody = INTENDED_USE.replace(
            "[{\"type\":\"" + PRIVACY_STATEMENT_TYPE + "\",\"policyURI\":\"https://example.test/privacy\"}]",
            policies.strip());
        JsonNode expectedPolicies = objectMapper.readTree(policies);

        JsonNode created = read(post(registration.intendedUsesPath()), requestBody);
        assertEquals(expectedPolicies, created.get("privacyPolicy"));
        assertEquals(expectedPolicies, read(get(registration.intendedUsesPath())).get(0).get("privacyPolicy"));

        String revokePath = registration.intendedUsesPath() + "/" + created.get("id").asString() + "/revoke";
        JsonNode revoked = read(patch(revokePath));
        JsonNode current = read(post(registration.intendedUsesPath()), requestBody);
        assertEquals(expectedPolicies, current.get("privacyPolicy"));
        assertEquals(expectedPolicies, revoked.get("privacyPolicy"));
        JsonNode stored = read(get(registration.intendedUsesPath()));
        assertEquals(2, stored.size());
        stored.forEach(intendedUse -> assertEquals(expectedPolicies, intendedUse.get("privacyPolicy")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "PrivacyPolicy",
        "PrivacyStatement",
        "http://data.europa.eu/eudi/policy/privacy-policy",
        "https://data.europa.eu/eudi/policy/privacy-statement"
    })
    @DisplayName("Should reject other policy types and keep the old intended use revoked when creation fails")
    void shouldRejectOtherPolicyTypesAndKeepTheOldIntendedUseRevokedWhenCreationFails(String invalidType) throws Exception {
        Registration registration = createRegistration();
        String invalidRequest = INTENDED_USE.replace(PRIVACY_STATEMENT_TYPE, invalidType);
        request(post(registration.intendedUsesPath()), invalidRequest)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error_description", org.hamcrest.Matchers.containsString(
                "invalid_privacy_policy_type; allowed values: " + PRIVACY_STATEMENT_TYPE)));
        assertTrue(read(get(registration.intendedUsesPath())).isEmpty());

        JsonNode original = read(post(registration.intendedUsesPath()), INTENDED_USE);
        String revokePath = registration.intendedUsesPath() + "/" + original.get("id").asString() + "/revoke";
        JsonNode revoked = read(patch(revokePath));
        assertFalse(revoked.get("revokedAt").isNull());

        request(post(registration.intendedUsesPath()), invalidRequest)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error_description", org.hamcrest.Matchers.containsString(
                "invalid_privacy_policy_type; allowed values: " + PRIVACY_STATEMENT_TYPE)));
        JsonNode stored = read(get(registration.intendedUsesPath()));
        assertEquals(1, stored.size());
        assertEquals(revoked, stored.get(0));
    }

    @Test
    @DisplayName("Should reject a mixed policy list without changing existing intended uses")
    void shouldRejectAMixedPolicyListWithoutChangingExistingIntendedUses() throws Exception {
        Registration registration = createRegistration();
        String invalidRequest = INTENDED_USE.replace(
            "\"policyURI\":\"https://example.test/privacy\"}]",
            "\"policyURI\":\"https://example.test/privacy\"},"
                + "{\"type\":\"PrivacyPolicy\",\"policyURI\":\"https://example.test/other\"}]");
        request(post(registration.intendedUsesPath()), invalidRequest).andExpect(status().isBadRequest());
        assertTrue(read(get(registration.intendedUsesPath())).isEmpty());

        JsonNode original = read(post(registration.intendedUsesPath()), INTENDED_USE);
        request(post(registration.intendedUsesPath()), invalidRequest).andExpect(status().isBadRequest());
        JsonNode stored = read(get(registration.intendedUsesPath()));
        assertEquals(1, stored.size());
        assertEquals(original, stored.get(0));
    }

    @Test
    @DisplayName("Should retain policy field validation and allow other relying party policy types")
    void shouldRetainPolicyFieldValidationAndAllowOtherRelyingPartyPolicyTypes() throws Exception {
        Registration registration = createRegistration();
        for (String invalidRequest : List.of(
            INTENDED_USE.replace("\"type\":\"" + PRIVACY_STATEMENT_TYPE + "\",", ""),
            INTENDED_USE.replace(PRIVACY_STATEMENT_TYPE, ""),
            INTENDED_USE.replace("https://example.test/privacy", "relative/path"))) {
            request(post(registration.intendedUsesPath()), invalidRequest).andExpect(status().isBadRequest());
        }
        assertTrue(read(get(registration.intendedUsesPath())).isEmpty());

        JsonNode updated = read(put(registration.relyingPartyPath()), RELYING_PARTY);
        assertEquals("PrivacyPolicy", updated.at("/policy/0/type").asString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "[\"namespace\"]", "[\"namespace\",\"name\",\"extra\"]",
        "[\"namespace\",0]", "[null,\"name\"]", "[\"namespace\",\" \"]", "[\" \",\"name\"]"
    })
    @DisplayName("Should reject invalid mdoc claim paths without storing an intended use")
    void shouldRejectInvalidMdocClaimPathsWithoutStoringAnIntendedUse(String path) throws Exception {
        Registration registration = createRegistration();
        String requestBody = MDOC_INTENDED_USE.replace("[\"org.iso.18013.5.1\",\"given_name\"]", path);

        request(post(registration.intendedUsesPath()), requestBody).andExpect(status().isBadRequest());

        assertTrue(read(get(registration.intendedUsesPath())).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"doctype\":\" \"}", "{\"vct_values\":[\"urn:example:pid\"]}"})
    @DisplayName("Should reject mdoc metadata without a document type and not store an intended use")
    void shouldRejectMdocMetadataWithoutADocumentTypeAndNotStoreAnIntendedUse(String meta) throws Exception {
        Registration registration = createRegistration();
        String requestBody = MDOC_INTENDED_USE.replace("{\"doctype\":\"org.iso.18013.5.1.mDL\"}", meta);

        request(post(registration.intendedUsesPath()), requestBody).andExpect(status().isBadRequest());

        assertTrue(read(get(registration.intendedUsesPath())).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}", "{\"doctype\":\"org.iso.18013.5.1.mDL\"}", "{\"vct_values\":[]}",
        "{\"vct_values\":[\" \"]}", "{\"vct_values\":[123]}"
    })
    @DisplayName("Should reject mdoc metadata in a dc+sd-jwt credential and not store an intended use")
    void shouldRejectMdocMetadataInADcSdJwtCredentialAndNotStoreAnIntendedUse(String meta)
        throws Exception {
        Registration registration = createRegistration();
        String requestBody = INTENDED_USE.replace("{\"vct_values\":[\"urn:example:pid\"]}", meta);

        request(post(registration.intendedUsesPath()), requestBody).andExpect(status().isBadRequest());

        assertTrue(read(get(registration.intendedUsesPath())).isEmpty());
    }

    @Test
    @DisplayName("Should create and read an intended use without a credential display name")
    void shouldCreateAndReadAnIntendedUseWithoutACredentialDisplayName() throws Exception {
        Registration registration = createRegistration();

        JsonNode created = read(post(registration.intendedUsesPath()), INTENDED_USE);
        JsonNode stored = read(get(registration.intendedUsesPath())).get(0);

        for (JsonNode intendedUse : List.of(created, stored)) {
            JsonNode displayName = intendedUse.at("/credentials/0/displayName");
            assertTrue(displayName.isMissingNode() || displayName.isNull());
        }
    }

    @Test
    @DisplayName("Should reject a credential display name longer than 255 characters")
    void shouldRejectACredentialDisplayNameLongerThan255Characters() throws Exception {
        Registration registration = createRegistration();
        String requestBody = INTENDED_USE.replace(
            "\"format\":", "\"displayName\":\"" + "a".repeat(256) + "\",\"format\":");

        request(post(registration.intendedUsesPath()), requestBody).andExpect(status().isBadRequest());
        assertTrue(read(get(registration.intendedUsesPath())).isEmpty());
    }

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
        request(patch(registration.relyingPartyInstancePath() + "/eaas"), "{\"relyingPartyEaas\":[]}")
            .andExpect(status().isBadRequest());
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
        request(patch(registration.relyingPartyInstancePath() + "/eaas"), "{\"relyingPartyEaas\":[]}")
            .andExpect(status().isBadRequest());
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
        request(patch(registration.relyingPartyInstancePath() + "/eaas"), "{\"relyingPartyEaas\":[]}")
            .andExpect(status().isBadRequest());
        request(patch(registration.relyingPartyInstancePath() + "/entitlements"), "{\"relyingPartyEntitlements\":[]}")
            .andExpect(status().isBadRequest());
        read(patch(siblingPath + "/eaas"),
            "{\"relyingPartyEaas\":[{\"namespace\":\"example\",\"intent\":\"read\"}]}");

        assertEquals(before, read(get(registration.relyingPartyInstancePath())));
        assertEquals("read", read(get(siblingPath)).at("/relyingPartyEaas/0/intent").asString());
    }

    @Test
    void replacementsPersistOwnFieldsWithoutChangingIdentityHierarchyOrStatus() throws Exception {
        Registration registration = createRegistration();
        JsonNode intendedUse = read(post(registration.intendedUsesPath()), INTENDED_USE);
        read(put(registration.relyingPartyPath()), RELYING_PARTY);
        read(put(registration.relyingPartyPath()), RELYING_PARTY.replace("Legal name", "Changed legal name"));
        read(put(registration.relyingPartyServicePath()), RELYING_PARTY_SERVICE.replace("service-1", "service-2"));
        read(put(registration.relyingPartyInstancePath()), """
            {"relyingPartyEntitlements":[],"relyingPartyEaas":[{"namespace":"example","intent":"read"}]}
            """);

        JsonNode relyingParty = read(get(registration.relyingPartyPath()));
        JsonNode relyingPartyService = read(get(registration.relyingPartyServicePath()));
        JsonNode relyingPartyInstance = read(get(registration.relyingPartyInstancePath()));
        assertEquals("Changed legal name", relyingParty.at("/legalPerson/legalName/0").asString());
        assertEquals(registration.relyingPartyServiceId(), relyingParty.at("/serviceIds/0").asString());
        assertEquals("service-2", relyingPartyService.get("serviceIdentifier").asString());
        assertEquals(registration.relyingPartyId(), relyingPartyService.get("partyId").asString());
        assertEquals(registration.relyingPartyInstanceId(), relyingPartyService.at("/instanceIds/0").asString());
        assertEquals(intendedUse.get("id"), relyingPartyService.at("/intendedUseIds/0"));
        assertFalse(relyingPartyService.has("activeIntendedUseCount"));
        assertEquals("read", relyingPartyInstance.at("/relyingPartyEaas/0/intent").asString());
        assertEquals(registration.relyingPartyId(), relyingPartyInstance.get("partyId").asString());
        assertEquals(registration.relyingPartyServiceId(), relyingPartyInstance.get("serviceId").asString());

        request(patch(registration.relyingPartyPath() + "/revoke")).andExpect(status().isNoContent());
        request(put(registration.relyingPartyPath()), RELYING_PARTY.replace(
            "\"email\":[\"contact@example.test\"]", "\"email\":null")).andExpect(status().isBadRequest());
        request(put(registration.relyingPartyServicePath()), RELYING_PARTY_SERVICE.replace(
            "\"serviceIdentifier\":\"service-1\",", "")).andExpect(status().isBadRequest());
        request(put(registration.relyingPartyInstancePath()), RELYING_PARTY_INSTANCE).andExpect(status().isBadRequest());
        assertEquals("contact@example.test", read(get(registration.relyingPartyPath())).at("/email/0").asString());
        assertEquals("service-2", read(get(registration.relyingPartyServicePath())).get("serviceIdentifier").asString());
        assertEquals("read", read(get(registration.relyingPartyInstancePath())).at("/relyingPartyEaas/0/intent").asString());
        assertFalse(read(get(registration.relyingPartyPath())).get("revokedAt").isNull());
        assertEquals("revoked", read(get(registration.relyingPartyServicePath())).get("status").asString());
        assertFalse(read(get(registration.relyingPartyInstancePath())).get("revokedAt").isNull());
        assertEquals(intendedUse.get("credentials"),
            read(get(registration.intendedUsesPath())).get(0).get("credentials"));
    }

    @Test
    @DisplayName("Should save party details without changing its services or registrations")
    void shouldSavePartyDetailsWithoutChangingServicesOrRegistrations() throws Exception {
        Registration registration = createRegistration();
        read(put(registration.relyingPartyPath()), RELYING_PARTY.replace(
            "\"email\":[\"contact@example.test\"]",
            """
            "email":["contact@example.test"],"x5c":["chain"],"postalAddress":["Street 1"],
            "phone":["+4712345678"],"infoURI":["https://example.test/info"]
            """));
        read(post(registration.intendedUsesPath()), INTENDED_USE);
        var instance = relyingPartyInstanceRepository.findById(
            UUID.fromString(registration.relyingPartyInstanceId())).orElseThrow();
        instance.setAccessCertificates(List.of(
            new AccessCertificate("test-ca", CertificatesGenerator.generateX509Certificate(), instance)));
        relyingPartyInstanceRepository.saveAndFlush(instance);
        clearInvocations(certificateServiceClient);
        ObjectNode beforeRelyingParty = (ObjectNode) read(get(registration.relyingPartyPath()));
        ObjectNode beforeDetails = (ObjectNode) read(get("/v2/registrations/" + registration.relyingPartyInstanceId()));
        JsonNode beforeService = read(get(registration.relyingPartyServicePath()));
        JsonNode beforeIntendedUses = read(get(registration.intendedUsesPath()));

        request(patch(registration.informationPath()), """
            {"tradeName":" Digdir ","country":"SE","isPSB":true,
             "legalPerson":{"legalName":["Overposted name"]},"active":true}
            """).andExpect(status().isBadRequest());
        read(patch(registration.informationPath()),
            "{\"tradeName\":\" Digdir \",\"country\":\"SE\"}");
        ObjectNode afterRelyingParty = (ObjectNode) read(get(registration.relyingPartyPath()));
        ObjectNode afterDetails = (ObjectNode) read(get("/v2/registrations/" + registration.relyingPartyInstanceId()));
        assertEquals("Digdir", afterRelyingParty.get("tradeName").asString());
        assertEquals("SE", afterRelyingParty.get("country").asString());
        assertEquals("Legal name", afterDetails.get("organizationName").asString());
        assertEquals(beforeService, read(get(registration.relyingPartyServicePath())));
        assertEquals(beforeIntendedUses, read(get(registration.intendedUsesPath())));
        for (ObjectNode relyingParty : List.of(beforeRelyingParty, afterRelyingParty)) {
            relyingParty.remove(List.of("tradeName", "country", "lastUpdatedMs"));
        }
        for (ObjectNode details : List.of(beforeDetails, afterDetails)) {
            ((ObjectNode) details.get("relyingParty")).remove(List.of("tradeName", "country"));
        }
        assertEquals(beforeRelyingParty, afterRelyingParty);
        assertEquals(beforeDetails, afterDetails);
        assertTrue(read(patch(registration.informationPath()),
            "{\"tradeName\":\"  \",\"country\":\"SE\"}").get("tradeName").isNull());
        assertTrue(read(get(registration.relyingPartyPath())).get("tradeName").isNull());
        verifyNoInteractions(certificateServiceClient);
    }


    @Test
    @DisplayName("Should keep multiple contact details when other party details are saved")
    void shouldKeepMultipleContactDetailsWhenOtherPartyDetailsAreSaved() throws Exception {
        Registration registration = createRegistration();
        read(put(registration.relyingPartyPath()), RELYING_PARTY.replace(
            "\"email\":[\"contact@example.test\"]",
            """
            "email":["contact@example.test"],"postalAddress":["Street 1","Street 2"],
            "phone":["+4712345678"],"infoURI":["https://example.test/info"]
            """));

        JsonNode updated = read(patch(registration.informationPath()), """
            {"tradeName":"Digdir","country":"SE","postalAddress":null,"email":["post@example.test"],
             "phone":["+4711111111"],"infoURI":["https://example.test/info"]}
            """);
        assertEquals("Digdir", updated.get("tradeName").asString());
        assertEquals("SE", updated.get("country").asString());
        assertEquals("post@example.test", updated.at("/email/0").asString());
        assertEquals(2, updated.get("postalAddress").size());
        assertEquals("Street 1", updated.at("/postalAddress/0").asString());
        assertEquals("Street 2", updated.at("/postalAddress/1").asString());

        read(patch(registration.informationPath()), "{\"tradeName\":\"Digdir\",\"country\":\"SE\",\"phone\":[]}");
        JsonNode after = read(get(registration.relyingPartyPath()));
        assertEquals(2, after.get("postalAddress").size());
        assertEquals("Street 1", after.at("/postalAddress/0").asString());
        assertEquals("Street 2", after.at("/postalAddress/1").asString());
        assertEquals("post@example.test", after.at("/email/0").asString());
        assertEquals("https://example.test/info", after.at("/infoURI/0").asString());
        assertEquals(0, after.get("phone").size());
        request(patch(registration.informationPath()),
            "{\"tradeName\":\"Digdir\",\"country\":\"SE\",\"infoURI\":[\"not-a-uri\"]}")
            .andExpect(status().isBadRequest());
        request(patch(registration.informationPath()),
            "{\"tradeName\":\"Digdir\",\"country\":\"SE\",\"email\":[\" \"]}")
            .andExpect(status().isBadRequest());
        assertEquals(after, read(get(registration.relyingPartyPath())));
    }


    @Test
    void invalidRequestsAndUnknownResourcesReturnErrorsWithoutPersistingChanges() throws Exception {
        Registration registration = createRegistration();
        read(put(registration.relyingPartyPath()), RELYING_PARTY);
        List<JsonNode> before = List.of(read(get(registration.relyingPartyPath())),
            read(get(registration.relyingPartyServicePath())), read(get(registration.relyingPartyInstancePath())));

        for (String content : List.of("{", "{}", RELYING_PARTY.replace("\"identifier\":[{\"type\":\"EUID\",\"identifier\":\"NO-123\"}]", "\"identifier\":[]"),
            RELYING_PARTY.replace("\"establishedByLaw\":[]", "\"establishedByLaw\":[null]"),
            RELYING_PARTY.replace("\"country\":\"NO\"", "\"country\":\"Noreg\""))) {
            request(put(registration.relyingPartyPath()), content).andExpect(status().isBadRequest());
        }
        request(patch(registration.informationPath()), "{\"country\":\"Noreg\"}")
            .andExpect(status().isBadRequest());
        request(put(registration.relyingPartyServicePath()),
            RELYING_PARTY_SERVICE.replace("https://example.test/support", "invalid URI"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error_description").isNotEmpty());
        for (String content : List.of(
            "{\"relyingPartyEntitlements\":null,\"relyingPartyEaas\":[]}",
            "{\"relyingPartyEntitlements\":[{\"entitlement\":\"unknown\"},{\"entitlement\":\"unknown\"}],\"relyingPartyEaas\":[]}",
            "{\"relyingPartyEntitlements\":[{\"entitlement\":\"unknown\"}],\"relyingPartyEaas\":[]}",
            "{\"relyingPartyEntitlements\":[],\"relyingPartyEaas\":[],\"active\":false}")) {
            request(put(registration.relyingPartyInstancePath()), content).andExpect(status().isBadRequest());
        }
        assertEquals(before, List.of(read(get(registration.relyingPartyPath())),
            read(get(registration.relyingPartyServicePath())), read(get(registration.relyingPartyInstancePath()))));
        for (String content : List.of(INTENDED_USE.replace("[\"urn:example:pid\"]", "[]"),
            INTENDED_USE.replace("\"vct_values\":[\"urn:example:pid\"]", "\"doctype\":\"type\",\"extra\":\"value\""))) {
            request(post(registration.intendedUsesPath()), content).andExpect(status().isBadRequest());
        }
        assertTrue(read(get(registration.intendedUsesPath())).isEmpty());
        request(get("/v2/relying-parties").param("pageSize", "101")).andExpect(status().isBadRequest());
        request(get("/v2/relying-parties").param("sort", "unknown")).andExpect(status().isBadRequest());
        request(put("/v2/relying-parties/" + UUID.randomUUID()), RELYING_PARTY).andExpect(status().isNotFound());
        request(post("/v2/services/" + UUID.randomUUID() + "/instances"), RELYING_PARTY_INSTANCE)
            .andExpect(status().isNotFound());
        assertEquals(1, relyingPartyInstanceRepository.count());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "wrong-api-key"})
    void v2ReadsAndWritesRejectMissingOrInvalidApiKeys(String apiKey) throws Exception {
        Registration registration = createRegistration();
        for (MockHttpServletRequestBuilder builder : List.of(
            get(registration.relyingPartyPath()), get("/v2/services"), get("/v2/instances"), get("/v2/entitlements"),
            get("/v2/registrations/" + registration.relyingPartyInstanceId()),
            post("/v2/relying-parties"), post("/v2/instances"), post(registration.relyingPartyPath() + "/services"),
            post(registration.relyingPartyServicePath() + "/instances"),
            put(registration.relyingPartyPath()), put(registration.relyingPartyServicePath()),
            put(registration.relyingPartyInstancePath()), patch(registration.relyingPartyPath() + "/revoke"),
            post(registration.intendedUsesPath()), patch(registration.intendedUsesPath() + "/" + UUID.randomUUID() + "/revoke"),
            post(registration.relyingPartyInstancePath() + "/certificates/access"))) {
            if (!apiKey.isEmpty()) {
                builder.header("X-API-KEY", apiKey);
            }
            mockMvc.perform(builder).andExpect(status().isUnauthorized());
        }
        assertTrue(read(get(registration.relyingPartyPath())).get("revokedAt").isNull());
        assertTrue(read(get(registration.intendedUsesPath())).isEmpty());
        assertEquals(1, relyingPartyInstanceRepository.count());
    }

    @ParameterizedTest
    @ValueSource(strings = {"relying-parties", "services"})
    void inactiveAncestorsRejectChildAndIntendedUseWrites(String level) throws Exception {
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

    @Test
    @DisplayName("Should revoke an IntendedUse while the service is suspended")
    void shouldRevokeAnIntendedUseWhileTheServiceIsSuspended() throws Exception {
        Registration registration = createRegistration();
        JsonNode intendedUse = read(post(registration.intendedUsesPath()), INTENDED_USE);
        String intendedUsePath = registration.intendedUsesPath() + "/" + intendedUse.get("id").asString();
        suspendService(registration);

        JsonNode revoked = read(patch(intendedUsePath + "/revoke"));

        assertEquals(intendedUse.get("id"), revoked.get("id"));
        assertFalse(revoked.get("revokedAt").isNull());
        assertEquals(revoked, read(get(registration.intendedUsesPath())).get(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"relying-parties", "services"})
    @DisplayName("Should revoke an IntendedUse that is still active under a revoked relying party or service")
    void shouldRevokeAnIntendedUseThatIsStillActiveUnderARevokedRelyingPartyOrService(String level) throws Exception {
        Registration registration = createRegistration();
        JsonNode intendedUse = read(post(registration.intendedUsesPath()), INTENDED_USE);
        String ancestorPath = level.equals("relying-parties")
            ? registration.relyingPartyPath() : registration.relyingPartyServicePath();
        request(patch(ancestorPath + "/revoke")).andExpect(status().isNoContent());
        clearIntendedUseRevocation(registration, intendedUse.get("id").asString());

        JsonNode revoked = read(
            patch(registration.intendedUsesPath() + "/" + intendedUse.get("id").asString() + "/revoke"));

        assertEquals(intendedUse.get("id"), revoked.get("id"));
        assertFalse(revoked.get("revokedAt").isNull());
    }

    @Test
    @DisplayName("Should revoke only the selected IntendedUse and preserve its data and original revocation date")
    void shouldRevokeOnlyTheSelectedIntendedUseAndPreserveItsDataAndOriginalRevocationDate() throws Exception {
        Registration registration = createRegistration();
        JsonNode selected = read(post(registration.intendedUsesPath()), INTENDED_USE);
        JsonNode other = read(post(registration.intendedUsesPath()), INTENDED_USE.replace("given_name", "family_name"));
        String selectedPath = registration.intendedUsesPath() + "/" + selected.get("id").asString();
        LocalDate revocationDate = LocalDate.of(2026, 11, 30);

        try (var dates = mockStatic(LocalDate.class, CALLS_REAL_METHODS)) {
            dates.when(() -> LocalDate.now(ZoneOffset.UTC)).thenReturn(revocationDate);

            JsonNode revoked = read(patch(selectedPath + "/revoke"));

            assertEquals(selected.get("id"), revoked.get("id"));
            assertEquals(revocationDate.toString(), revoked.get("revokedAt").asString());
            assertEquals(selected.get("intendedUseIdentifier"), revoked.get("intendedUseIdentifier"));
            assertEquals(selected.get("createdAt"), revoked.get("createdAt"));
            assertEquals(selected.get("purpose"), revoked.get("purpose"));
            assertEquals(selected.get("privacyPolicy"), revoked.get("privacyPolicy"));
            assertEquals(selected.get("credentials"), revoked.get("credentials"));

            JsonNode intendedUses = read(get(registration.intendedUsesPath()));
            assertEquals(2, intendedUses.size());

            for (JsonNode intendedUse : intendedUses) {
                assertEquals(intendedUse.get("id").equals(selected.get("id")) ? revoked : other, intendedUse);
            }

            dates.when(() -> LocalDate.now(ZoneOffset.UTC)).thenReturn(revocationDate.plusDays(1));
            request(patch(selectedPath + "/revoke")).andExpect(status().isBadRequest());
            assertEquals(intendedUses, read(get(registration.intendedUsesPath())));
        }
    }

    @Test
    @DisplayName("Should keep the revoked intended use when creating a new intended use with a new identifier")
    void shouldKeepTheRevokedIntendedUseWhenCreatingANewIntendedUseWithANewIdentifier() throws Exception {
        Registration registration = createRegistration();
        JsonNode original = read(post(registration.intendedUsesPath()), INTENDED_USE);
        String originalPath = registration.intendedUsesPath() + "/" + original.get("id").asString();
        String otherServiceId = read(post(registration.relyingPartyPath() + "/services"), RELYING_PARTY_SERVICE)
            .get("id").asString();
        request(patch("/v2/services/" + otherServiceId + "/intended-uses/" + original.get("id").asString() + "/revoke"))
            .andExpect(status().isNotFound());
        assertEquals(original, read(get(registration.intendedUsesPath())).get(0));

        JsonNode revoked = read(patch(originalPath + "/revoke"));
        JsonNode current = read(post(registration.intendedUsesPath()), INTENDED_USE.replace("given_name", "family_name"));

        assertNotEquals(original.get("id"), current.get("id"));
        assertNotEquals(original.get("intendedUseIdentifier"), current.get("intendedUseIdentifier"));
        assertFalse(revoked.get("revokedAt").isNull());
        assertTrue(current.get("revokedAt").isNull());
        assertEquals(original.get("credentials"), revoked.get("credentials"));
        assertEquals("family_name", current.at("/credentials/0/claims/0/path/0").asString());

        JsonNode history = read(get(registration.intendedUsesPath()));
        assertEquals(2, history.size());
        for (JsonNode intendedUse : history) {
            assertEquals(intendedUse.get("id").equals(original.get("id")) ? revoked : current, intendedUse);
        }
    }

    @Test
    @DisplayName("Should leave existing intended uses unchanged when calling the removed replace endpoint")
    void shouldLeaveExistingIntendedUsesUnchangedWhenCallingTheRemovedReplaceEndpoint() throws Exception {
        Registration registration = createRegistration();
        JsonNode original = read(post(registration.intendedUsesPath()), INTENDED_USE);
        String replacePath = registration.intendedUsesPath() + "/" + original.get("id").asString() + "/replace";

        request(post(replacePath), INTENDED_USE).andExpect(status().isNotFound());

        JsonNode stored = read(get(registration.intendedUsesPath()));
        assertEquals(1, stored.size());
        assertEquals(original, stored.get(0));
    }

    @Test
    @DisplayName("Should change instance roles and EAA data without changing the other list")
    void shouldChangeInstanceRolesAndEaasWithoutChangingOtherList() throws Exception {
        Registration registration = createRegistration();
        String entitlementValue = "urn:test:issuer:" + UUID.randomUUID();
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer", "test-ca"));
        String roles = """
            {"relyingPartyEntitlements":[{"entitlement":"%s","credentialIssuerUrl":"https://issuer.example.test/Issuer"}]}
            """.formatted(entitlementValue);
        String eaas = """
            {"relyingPartyEaas":[{"namespace":"example","intent":"read"}]}
            """;
        String instancePath = registration.relyingPartyInstancePath();
        registerServiceEntitlements(registration, entitlementValue);
        setServiceIssuerUrl(registration, entitlementValue, "https://issuer.example.test/Issuer");
        JsonNode registered = read(patch(instancePath + "/entitlements"), roles);

        JsonNode updatedEaas = read(patch(instancePath + "/eaas"), eaas);
        assertEquals(registered.get("relyingPartyEntitlements"), updatedEaas.get("relyingPartyEntitlements"));
        assertEquals("example", updatedEaas.at("/relyingPartyEaas/0/namespace").asString());
        assertEquals("read", updatedEaas.at("/relyingPartyEaas/0/intent").asString());

        setServiceIssuerUrl(registration, entitlementValue, "https://changed.example.test/Issuer");
        JsonNode updatedRoles = read(patch(instancePath + "/entitlements"),
            roles.replace("https://issuer.example.test/Issuer", "https://changed.example.test/Issuer"));
        assertEquals(updatedEaas.get("relyingPartyEaas"), updatedRoles.get("relyingPartyEaas"));
        JsonNode persisted = read(get(instancePath));
        assertEquals("https://changed.example.test/Issuer", persisted.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
        assertEquals(updatedEaas.get("relyingPartyEaas"), persisted.get("relyingPartyEaas"));
        JsonNode details = read(get("/v2/registrations/" + registration.relyingPartyInstanceId()));
        assertEquals(entitlementValue, details.at("/relyingPartyEntitlements/0/entitlement").asString());
        assertEquals("https://changed.example.test/Issuer",
            details.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
        assertEquals(persisted.get("relyingPartyEaas"), details.get("relyingPartyEaas"));

        read(patch(instancePath + "/eaas"), "{\"relyingPartyEaas\":[]}");
        assertTrue(read(get(instancePath)).get("relyingPartyEaas").isEmpty());
        assertEquals(updatedRoles.get("relyingPartyEntitlements"), read(get(instancePath)).get("relyingPartyEntitlements"));
        read(patch(instancePath + "/eaas"), eaas);
        read(patch(instancePath + "/entitlements"), "{\"relyingPartyEntitlements\":[]}");
        assertTrue(read(get(instancePath)).get("relyingPartyEntitlements").isEmpty());
        assertEquals(updatedEaas.get("relyingPartyEaas"), read(get(instancePath)).get("relyingPartyEaas"));
    }

    @Test
    @DisplayName("Should keep inactive roles but reject changes to their issuer URLs")
    void shouldKeepInactiveRolesButRejectChangesToTheirIssuerUrls() throws Exception {
        Registration registration = createRegistration();
        String entitlementValue = "urn:test:issuer:" + UUID.randomUUID();
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer", "test-ca"));
        String roles = """
            {"relyingPartyEntitlements":[{"entitlement":"%s","credentialIssuerUrl":"https://issuer.example.test"}]}
            """.formatted(entitlementValue);
        String instancePath = registration.relyingPartyInstancePath();
        registerServiceEntitlements(registration, entitlementValue);
        setServiceIssuerUrl(registration, entitlementValue, "https://issuer.example.test");
        read(patch(instancePath + "/entitlements"), roles);
        testEntitlement.setActive(false);
        entitlementRepository.saveAndFlush(testEntitlement);

        read(patch(instancePath + "/entitlements"), roles);
        read(patch(instancePath + "/eaas"), "{\"relyingPartyEaas\":[{\"namespace\":\"example\",\"intent\":\"read\"}]}");
        request(patch(instancePath + "/entitlements"),
            roles.replace("https://issuer.example.test", "https://changed.example.test"))
            .andExpect(status().isBadRequest());

        JsonNode persisted = read(get(instancePath));
        assertEquals("https://issuer.example.test", persisted.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
        assertEquals("example", persisted.at("/relyingPartyEaas/0/namespace").asString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"eaas", "entitlements"})
    @DisplayName("Should reject missing or null instance lists without deleting data")
    void shouldRejectMissingOrNullInstanceListsWithoutDeletingData(String resource) throws Exception {
        Registration registration = createRegistration();
        read(patch(registration.relyingPartyInstancePath() + "/eaas"),
            "{\"relyingPartyEaas\":[{\"namespace\":\"example\",\"intent\":\"read\"}]}");
        JsonNode before = read(get(registration.relyingPartyInstancePath()));
        String field = resource.equals("eaas") ? "relyingPartyEaas" : "relyingPartyEntitlements";

        for (String content : List.of("{}", "{\"" + field + "\":null}", "{\"" + field + "\":[null]}")) {
            request(patch(registration.relyingPartyInstancePath() + "/" + resource), content)
                .andExpect(status().isBadRequest());
        }
        assertEquals(before, read(get(registration.relyingPartyInstancePath())));
    }

    @Test
    @DisplayName("Should reject EAA entries without a namespace or intent")
    void shouldRejectEaaEntriesWithoutNamespaceOrIntent() throws Exception {
        Registration registration = createRegistration();
        JsonNode before = read(get(registration.relyingPartyInstancePath()));

        request(patch(registration.relyingPartyInstancePath() + "/eaas"),
            "{\"relyingPartyEaas\":[{\"namespace\":\" \",\"intent\":\"read\"}]}")
            .andExpect(status().isBadRequest());
        request(patch(registration.relyingPartyInstancePath() + "/eaas"),
            "{\"relyingPartyEaas\":[{\"namespace\":\"example\",\"intent\":\" \"}]}")
            .andExpect(status().isBadRequest());
        assertEquals(before, read(get(registration.relyingPartyInstancePath())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"eaas", "entitlements"})
    @DisplayName("Should reject instance changes without authentication and changes for a missing instance")
    void shouldRejectInstanceChangesWithoutAuthenticationAndChangesForMissingInstance(String resource) throws Exception {
        Registration registration = createRegistration();
        String content = resource.equals("eaas") ? "{\"relyingPartyEaas\":[]}" : "{\"relyingPartyEntitlements\":[]}";
        JsonNode before = read(get(registration.relyingPartyInstancePath()));

        mockMvc.perform(patch(registration.relyingPartyInstancePath() + "/" + resource)
            .contentType(MediaType.APPLICATION_JSON).content(content)).andExpect(status().isUnauthorized());
        mockMvc.perform(patch(registration.relyingPartyInstancePath() + "/" + resource)
            .header("X-API-KEY", "invalid-api-key").contentType(MediaType.APPLICATION_JSON).content(content))
            .andExpect(status().isUnauthorized());
        request(patch("/v2/instances/" + UUID.randomUUID() + "/" + resource), content)
            .andExpect(status().isNotFound());
        assertEquals(before, read(get(registration.relyingPartyInstancePath())));
    }

    @Test
    @DisplayName("Should edit instance roles and EAA entries under a suspended service")
    void shouldEditInstanceRolesAndEaasUnderASuspendedService() throws Exception {
        Registration registration = createRegistration();
        suspendService(registration);
        read(patch(registration.relyingPartyInstancePath() + "/eaas"),
            "{\"relyingPartyEaas\":[{\"namespace\":\"example\",\"intent\":\"read\"}]}");
        read(patch(registration.relyingPartyInstancePath() + "/entitlements"), "{\"relyingPartyEntitlements\":[]}");

        JsonNode instance = read(get(registration.relyingPartyInstancePath()));
        assertTrue(instance.get("revokedAt").isNull());
        assertEquals("example", instance.at("/relyingPartyEaas/0/namespace").asString());
        assertEquals("suspended", read(get(registration.relyingPartyServicePath())).get("status").asString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://issuer.example.test", "urn:example:issuer", "https:///issuer", "https://bad host", "issuer.example.test", "HTTPS://issuer.example.test", ""})
    @DisplayName("Should reject issuer addresses that are not HTTPS addresses with a host without changing the registration")
    void shouldRejectIssuerAddressesThatAreNotHttpsAddressesWithAHostWithoutChangingTheRegistration(String issuerUrl) throws Exception {
        Registration registration = createRegistration();
        String entitlementValue = "urn:test:issuer:" + UUID.randomUUID();
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer", "test-ca"));
        registerServiceEntitlements(registration, entitlementValue);
        setServiceIssuerUrl(registration, entitlementValue, "https://issuer.example.test/original");
        String content = objectMapper.writeValueAsString(Map.of(
            "relyingPartyEntitlements", List.of(Map.of("entitlement", entitlementValue, "credentialIssuerUrl", issuerUrl)),
            "relyingPartyEaas", List.of()));
        JsonNode before = read(get(registration.relyingPartyInstancePath()));

        request(post(registration.relyingPartyServicePath() + "/instances"), content)
            .andExpect(status().isBadRequest());
        request(put(registration.relyingPartyInstancePath()), content)
            .andExpect(status().isBadRequest());
        request(patch(registration.relyingPartyInstancePath() + "/entitlements"),
            objectMapper.writeValueAsString(Map.of("relyingPartyEntitlements",
                List.of(Map.of("entitlement", entitlementValue, "credentialIssuerUrl", issuerUrl)))))
            .andExpect(status().isBadRequest());

        request(patch(registration.relyingPartyServicePath() + "/credential-issuer-urls"),
            objectMapper.writeValueAsString(List.of(Map.of("entitlement", entitlementValue, "credentialIssuerUrl", issuerUrl))))
            .andExpect(status().isBadRequest());

        assertEquals(1, relyingPartyInstanceRepository.count());
        assertEquals(before, read(get(registration.relyingPartyInstancePath())));
    }

    @Test
    @DisplayName("Should register an issuer with an HTTPS address and allow its address to be omitted")
    void shouldRegisterAnIssuerWithAnHttpsAddressAndAllowItsAddressToBeOmitted() throws Exception {
        Registration registration = createRegistration();
        String entitlementValue = "urn:test:issuer:" + UUID.randomUUID();
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer", "test-ca"));
        String content = """
            {"relyingPartyEntitlements":[{"entitlement":"%s","credentialIssuerUrl":"https://issuer.example.test/Issuer"}],
             "relyingPartyEaas":[]}
            """.formatted(entitlementValue);

        registerServiceEntitlements(registration, entitlementValue);
        setServiceIssuerUrl(registration, entitlementValue, "https://issuer.example.test/Issuer");
        JsonNode issuer = read(post(registration.relyingPartyServicePath() + "/instances"), content);
        String issuerPath = "/v2/instances/" + issuer.get("id").asString();
        assertEquals("https://issuer.example.test/Issuer", read(get(issuerPath))
            .at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());

        request(put(issuerPath), content.replace("\"https://issuer.example.test/Issuer\"", "null"))
            .andExpect(status().isBadRequest());
        setServiceIssuerUrl(registration, entitlementValue, null);
        read(put(issuerPath), content.replace(",\"credentialIssuerUrl\":\"https://issuer.example.test/Issuer\"", ""));

        assertTrue(read(get(issuerPath)).at("/relyingPartyEntitlements/0/credentialIssuerUrl").isNull());
    }

    @Test
    @DisplayName("Should return previously stored HTTP issuer URLs")
    void shouldReturnPreviouslyStoredHttpIssuerUrls() throws Exception {
        String role = "urn:test:issuer:" + UUID.randomUUID();
        var instance = EntityGenerator.generateRelyingPartyInstance(
            "Legacy issuer", List.of(new RelyingPartyEntitlement(role)), List.of(), List.of());
        var service = instance.getWalletRelyingPartyService();
        service.setCredentialIssuerUrl(role, "http://issuer.example.test");
        relyingPartyRepository.saveAndFlush(new WalletRelyingParty(
            "Legacy issuer", TestDataGenerator.generateValidOrgno(), true, List.of(service)));

        assertEquals("http://issuer.example.test", read(get("/v2/instances/" + instance.getId()))
            .at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Should preserve certificates and their entitlement when EAA entries or issuer URLs change")
    void shouldPreserveCertificatesAndTheirEntitlementWhenEaasOrIssuerUrlsChange(boolean revoked) throws Exception {
        Registration registration = createRegistration();
        String entitlementValue = "urn:test:issuer:" + UUID.randomUUID();
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer", "test-ca"));
        registerServiceEntitlements(registration, entitlementValue);
        read(patch(registration.relyingPartyInstancePath() + "/entitlements"),
            "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + entitlementValue + "\"}]}");
        var instance = relyingPartyInstanceRepository.findById(UUID.fromString(registration.relyingPartyInstanceId())).orElseThrow();
        var entitlement = instance.getRelyingPartyEntitlement(entitlementValue).orElseThrow();
        setServiceIssuerUrl(registration, entitlementValue, "https://issuer.example.test");
        var issuerCertificate = new IssuerCertificate(CertificatesGenerator.generateX509Certificate(), "test-ca", entitlement);

        if (revoked) {
            issuerCertificate.revoke();
        }

        entitlement.addIssuerCertificate(issuerCertificate);
        var accessCertificate = new AccessCertificate("test-ca", CertificatesGenerator.generateX509Certificate(), instance);
        instance.setAccessCertificates(List.of(accessCertificate));
        var savedInstance = relyingPartyInstanceRepository.saveAndFlush(instance);
        UUID entitlementId = savedInstance.getRelyingPartyEntitlement(entitlementValue).orElseThrow().getId();
        JsonNode issuerCertificates = read(get(registration.relyingPartyInstancePath() + "/certificates/issuer"));
        JsonNode accessCertificates = read(get(registration.relyingPartyInstancePath() + "/certificates/access"));
        assertEquals(1, issuerCertificates.get("certificates").size());
        assertEquals(1, accessCertificates.get("certificates").size());
        String content = """
            {"relyingPartyEntitlements":[{"entitlement":"%s","credentialIssuerUrl":"https://issuer.example.test"}],
             "relyingPartyEaas":[{"namespace":"example","intent":"read"}]}
            """.formatted(entitlementValue);

        read(put(registration.relyingPartyInstancePath()), content);
        JsonNode before = read(get(registration.relyingPartyInstancePath()));
        request(put(registration.relyingPartyInstancePath()), RELYING_PARTY_INSTANCE).andExpect(status().isBadRequest());
        assertEquals(before, read(get(registration.relyingPartyInstancePath())));
        setServiceIssuerUrl(registration, entitlementValue, "https://changed.example.test");
        JsonNode changed = read(put(registration.relyingPartyInstancePath()),
            content.replace("https://issuer.example.test", "https://changed.example.test"));
        assertEquals("https://changed.example.test",
            changed.get("relyingPartyEntitlements").get(0).get("credentialIssuerUrl").asText());
        read(patch(registration.relyingPartyInstancePath() + "/eaas"),
            "{\"relyingPartyEaas\":[{\"namespace\":\"changed\",\"intent\":\"verify\"}]}");
        String roles = """
            {"relyingPartyEntitlements":[{"entitlement":"%s","credentialIssuerUrl":"https://separate.example.test"}]}
            """.formatted(entitlementValue);
        setServiceIssuerUrl(registration, entitlementValue, "https://separate.example.test");
        read(patch(registration.relyingPartyInstancePath() + "/entitlements"), roles);
        request(patch(registration.relyingPartyInstancePath() + "/entitlements"), "{\"relyingPartyEntitlements\":[]}")
            .andExpect(status().isBadRequest());
        setServiceIssuerUrl(registration, entitlementValue, null);
        read(patch(registration.relyingPartyInstancePath() + "/entitlements"),
            roles.replace("\"https://separate.example.test\"", "null"));

        JsonNode persisted = read(get(registration.relyingPartyInstancePath()));
        assertEquals("changed", persisted.at("/relyingPartyEaas/0/namespace").asString());
        assertEquals("verify", persisted.at("/relyingPartyEaas/0/intent").asString());
        assertTrue(persisted.at("/relyingPartyEntitlements/0/credentialIssuerUrl").isNull());
        var persistedInstance = relyingPartyInstanceRepository.findById(instance.getId()).orElseThrow();
        var persistedEntitlement = persistedInstance.getRelyingPartyEntitlement(entitlementValue).orElseThrow();
        assertEquals(entitlementId, persistedEntitlement.getId());
        assertEquals(instance.getId(), persistedInstance.getIssuerCertificates().getFirst().getRelyingPartyInstance().getId());
        assertEquals(entitlementId, persistedInstance.getIssuerCertificates().getFirst().getEntitlement().getId());
        assertEquals(issuerCertificates, read(get(registration.relyingPartyInstancePath() + "/certificates/issuer")));
        assertEquals(accessCertificates, read(get(registration.relyingPartyInstancePath() + "/certificates/access")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"services", "instances", "certificates/access", "certificates/issuer"})
    void writesWaitForDeactivationAndCannotCommitUnderInactiveParent(String resource) throws Exception {
        Registration registration = createRegistration();
        String parentPath = switch (resource) {
            case "services" -> registration.relyingPartyPath();
            case "instances" -> registration.relyingPartyServicePath();
            default -> registration.relyingPartyInstancePath();
        };
        String content;
        if (resource.startsWith("certificates/")) {
            String entitlement = "urn:test:concurrent-issuer:" + UUID.randomUUID();
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlement, true, "Issuer", "test-ca"));
            registerServiceEntitlements(registration, entitlement);
            read(put(registration.relyingPartyInstancePath()), """
                {"relyingPartyEntitlements":[{"entitlement":"%s"}],"relyingPartyEaas":[]}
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

    @Test
    @DisplayName("Retrieve organization registrations only with authentication and an organization number")
    void shouldRequireAuthenticationAndOrganizationToRetrieveRegistrations() throws Exception {
        Registration registration = createRegistration();
        String orgno = relyingPartyRepository.findById(UUID.fromString(registration.relyingPartyId())).orElseThrow().getOrgno();

        mockMvc.perform(get("/v2/registrations").param("orgno", orgno)).andExpect(status().isUnauthorized());
        request(get("/v2/registrations")).andExpect(status().isBadRequest());
        request(get("/v2/registrations").param("orgno", " ")).andExpect(status().isBadRequest());
        request(get("/v2/registrations").param("orgno", orgno))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(registration.relyingPartyInstanceId()));
    }

    @Test
    @DisplayName("Should return relying party and relying party service fields with registration details")
    void shouldReturnRelyingPartyAndRelyingPartyServiceFieldsWithRegistrationDetails() throws Exception {
        Registration registration = createRegistration();
        var expectedRelyingParty = new RegistrationDetailsResponse.RelyingPartyDetails(
            "Updated party",
            "SE",
            "WalletRelyingParty",
            new LegalPersonResource(List.of("Legal name"), List.of(new LawResource("law-1", "Act 1"))),
            List.of(new IdentifierResource("EUID", "NO-123")),
            List.of(new PolicyResource("PrivacyPolicy", "https://example.test/privacy")),
            List.of("Street 1"),
            List.of("party@example.test"),
            List.of("+4712345678"),
            List.of("https://example.test/info"),
            List.of("certificate-chain"),
            new SupervisoryAuthorityResource(
                "Datatilsynet", "NO", List.of("+4722396900"), List.of("postkasse@datatilsynet.no"), List.of()),
            "https://registry.example.test/wrp",
            null);
        var expectedRelyingPartyService = new RegistrationDetailsResponse.RelyingPartyServiceDetails(
            "service-1",
            List.of(new MultiLangStringResource("en", "Service description")),
            "https://example.test/support",
            "service@example.test",
            "+4798765432",
            List.of("urn:example:sub"),
            List.of(new ProvidedAttestationResource("jwt", "attestation")),
            true,
            List.of(),
            List.of(new ServiceReferenceResource(
                List.of(new IdentifierResource("EUID", "NO-456")),
                "service-2", "https://other-registry.example/wrp")),
            "active");
        ObjectNode relyingPartyRequest = objectMapper.valueToTree(expectedRelyingParty);
        relyingPartyRequest.remove(List.of("providerType", "supervisoryAuthority", "registryURI", "revokedAt"));
        relyingPartyRequest.put("isPSB", false);
        ObjectNode relyingPartyServiceRequest = objectMapper.valueToTree(expectedRelyingPartyService);
        relyingPartyServiceRequest.remove("status");
        relyingPartyServiceRequest.put("serviceTradeName", "Test service");
        request(put(registration.relyingPartyPath()), relyingPartyRequest.toString()).andExpect(status().isOk());
        request(put(registration.relyingPartyServicePath()), relyingPartyServiceRequest.toString())
            .andExpect(status().isOk());

        JsonNode details = read(get("/v2/registrations/" + registration.relyingPartyInstanceId()));

        assertAll(
            () -> assertEquals(registration.relyingPartyInstanceId(), details.get("id").asString()),
            () -> assertEquals(expectedRelyingParty, objectMapper.treeToValue(
                details.get("relyingParty"), RegistrationDetailsResponse.RelyingPartyDetails.class)),
            () -> assertEquals(expectedRelyingPartyService, objectMapper.treeToValue(
                details.get("relyingPartyService"), RegistrationDetailsResponse.RelyingPartyServiceDetails.class)));
    }

    @Test
    @DisplayName("Should return empty and null fields for older registrations")
    void shouldReturnEmptyAndNullFieldsForOlderRegistrations() throws Exception {
        Registration registration = createRegistration();
        var relyingPartyService = relyingPartyServiceRepository
            .findById(UUID.fromString(registration.relyingPartyServiceId()))
            .orElseThrow();
        relyingPartyService.setSrvDescription(null);
        relyingPartyService.setEmail(null);
        relyingPartyService.setPhone(null);
        relyingPartyServiceRepository.saveAndFlush(relyingPartyService);

        JsonNode details = read(get("/v2/registrations/" + registration.relyingPartyInstanceId()));

        var relyingParty = objectMapper.treeToValue(
            details.get("relyingParty"), RegistrationDetailsResponse.RelyingPartyDetails.class);
        assertAll(
            () -> assertEquals(List.of(), relyingParty.identifier()),
            () -> assertEquals(List.of(), relyingParty.policy()),
            () -> assertEquals(
                new RegistrationDetailsResponse.RelyingPartyServiceDetails(
                    "service-1", null, "https://example.test/support", null, null,
                    List.of(), List.of(), false, List.of(), List.of(), "active"),
                objectMapper.treeToValue(
                    details.get("relyingPartyService"), RegistrationDetailsResponse.RelyingPartyServiceDetails.class)));
    }

    @Test
    @DisplayName("Should retrieve the owning organization, roles and existing certificates after the relying party is deactivated")
    void shouldRetrieveExistingRegistrationDetailsAndCertificatesAfterPartyDeactivation() throws Exception {
        Registration registration = createRegistration();
        String orgno = read(get(registration.relyingPartyPath())).get("orgno").asString();
        String entitlementUri = "urn:test:registration-details";
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementUri, false, "Issuer", "test-ca"));
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(state -> {
            var service = relyingPartyServiceRepository.findById(UUID.fromString(registration.relyingPartyServiceId())).orElseThrow();
            service.setEntitlements(List.of(entitlementUri));
            relyingPartyServiceRepository.saveAndFlush(service);
            service.getRelyingPartyInstances().getFirst().setRelyingPartyEntitlements(
                List.of(new RelyingPartyEntitlement(entitlementUri)));
            relyingPartyServiceRepository.saveAndFlush(service);
        });
        var relyingPartyInstance = relyingPartyInstanceRepository.findById(UUID.fromString(registration.relyingPartyInstanceId()))
            .orElseThrow();
        var relyingPartyEntitlement = relyingPartyInstance.getRelyingPartyEntitlement(entitlementUri).orElseThrow();
        setServiceIssuerUrl(registration, entitlementUri, "https://issuer.example.test");
        var issuerCertificate = new IssuerCertificate(
            CertificatesGenerator.generateX509Certificate(), "test-ca", relyingPartyEntitlement);
        relyingPartyEntitlement.addIssuerCertificate(issuerCertificate);
        var accessCertificate = new AccessCertificate(
            "test-ca", CertificatesGenerator.generateX509Certificate(), relyingPartyInstance);
        relyingPartyInstance.setAccessCertificates(List.of(accessCertificate));
        var savedRelyingPartyInstance = relyingPartyInstanceRepository.saveAndFlush(relyingPartyInstance);
        UUID accessCertificateId = savedRelyingPartyInstance.getAccessCertificates().getFirst().getId();
        UUID issuerCertificateId = savedRelyingPartyInstance.getIssuerCertificates().getFirst().getId();
        var otherRegistration = createRegistration();
        String otherCertificatePath = otherRegistration.relyingPartyInstancePath()
            + "/certificates/issuer/" + issuerCertificateId;
        request(get(otherCertificatePath)).andExpect(status().isNotFound());
        request(patch(otherCertificatePath + "/revoke")).andExpect(status().isNotFound());

        when(certificateServiceClient.revokeCertificate(anyString(), anyInt(), anyString()))
            .thenReturn(HttpStatus.NO_CONTENT);
        request(patch(registration.relyingPartyPath() + "/revoke"))
            .andExpect(status().isNoContent());

        JsonNode registrationDetails = read(get("/v2/registrations/" + registration.relyingPartyInstanceId()));
        JsonNode searchResult = read(get("/v2/instances").param("orgno", orgno)
            .param("includeInactive", "true")).at("/content/0");

        assertEquals(accessCertificateId.toString(), searchResult.at("/accessCertificateIds/0").asString());
        assertEquals(issuerCertificateId.toString(), searchResult.at("/issuerCertificateIds/0").asString());
        assertAll(
            () -> assertEquals(orgno, registrationDetails.get("orgno").asString()),
            () -> assertFalse(registrationDetails.get("revokedAt").isNull()),
            () -> assertEquals("revoked", registrationDetails.at("/relyingPartyService/status").asString()),
            () -> assertFalse(registrationDetails.at("/relyingParty/revokedAt").isNull()),
            () -> assertEquals("Issuer", registrationDetails.at("/relyingPartyEntitlements/0/displayName").asString()),
            () -> assertEquals(
                "https://issuer.example.test",
                registrationDetails.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString()),
            () -> assertEquals(accessCertificateId.toString(), registrationDetails.at("/accessCertificates/0/id").asString()),
            () -> assertEquals(issuerCertificateId.toString(), registrationDetails.at("/issuerCertificates/0/id").asString()));
        verify(certificateServiceClient, times(2)).revokeCertificate(anyString(), anyInt(), anyString());
    }

    @Test
    @DisplayName("Should return not found when requesting details for a nonexistent registration")
    void shouldReturnNotFoundForNonexistentRegistration() throws Exception {
        request(get("/v2/registrations/" + new UUID(0, 999)))
            .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"usesIntermediaries", "servedWRPServices"})
    @DisplayName("Should keep service references for new and changed services")
    void shouldPreserveServiceReferencesWhenCreatingAndUpdating(String field) throws Exception {
        String reference = """
            {"identifier":[{"type":"EUID","identifier":"NO-123"},
                           {"type":"urn:example:identifier","identifier":"party-1"}],
             "serviceIdentifier":"referenced-service","registryURI":"https://other-registry.example/wrp"}
            """;
        String partyId = read(post("/v2/relying-parties"),
            "{\"orgno\":\"" + TestDataGenerator.generateValidOrgno() + "\"}").get("id").asString();
        String serviceId = read(post("/v2/relying-parties/" + partyId + "/services"),
            serviceRequestWithReference(field, reference)).get("id").asString();
        String instanceId = read(post("/v2/services/" + serviceId + "/instances"), RELYING_PARTY_INSTANCE)
            .get("id").asString();

        assertEquals(objectMapper.readTree(reference), read(get("/v2/services/" + serviceId)).at("/" + field + "/0"));

        String updatedReference = reference.replace("referenced-service", "updated-service")
            .replace("other-registry.example", "updated-registry.example");
        request(put("/v2/services/" + serviceId), serviceRequestWithReference(field, updatedReference))
            .andExpect(status().isOk());

        assertEquals(objectMapper.readTree(updatedReference),
            read(get("/v2/services/" + serviceId)).at("/" + field + "/0"));
        assertEquals(objectMapper.readTree(updatedReference),
            read(get("/v2/registrations/" + instanceId)).at("/relyingPartyService/" + field + "/0"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "null",
        "{\"serviceIdentifier\":\"service\",\"registryURI\":\"https://registry.example/wrp\"}",
        "{\"identifier\":[],\"serviceIdentifier\":\"service\",\"registryURI\":\"https://registry.example/wrp\"}",
        "{\"identifier\":[null],\"serviceIdentifier\":\"service\",\"registryURI\":\"https://registry.example/wrp\"}",
        "{\"identifier\":[{\"type\":\"EUID\",\"identifier\":\" \"}],\"serviceIdentifier\":\"service\",\"registryURI\":\"https://registry.example/wrp\"}",
        "{\"identifier\":[{\"type\":\" \",\"identifier\":\"party\"}],\"serviceIdentifier\":\"service\",\"registryURI\":\"https://registry.example/wrp\"}",
        "{\"identifier\":[{\"type\":\"EUID\",\"identifier\":\"party\"}],\"registryURI\":\"https://registry.example/wrp\"}",
        "{\"identifier\":[{\"type\":\"EUID\",\"identifier\":\"party\"}],\"serviceIdentifier\":\"service\"}",
        "{\"identifier\":[{\"type\":\"EUID\",\"identifier\":\"party\"}],\"serviceIdentifier\":\"service\",\"registryURI\":\"/relative\"}",
        "{\"identifier\":[{\"type\":\"EUID\",\"identifier\":\"party\"}],\"serviceIdentifier\":\"service\",\"registryURI\":\"https://invalid uri\"}"
    })
    @DisplayName("Should reject intermediary references without necessary data or with incorrect data")
    void shouldRejectInvalidIntermediaryServiceReferences(String reference) throws Exception {
        Registration registration = createRegistration();

        request(put(registration.relyingPartyServicePath()), serviceRequestWithReference("usesIntermediaries", reference))
            .andExpect(status().isBadRequest());
        assertTrue(read(get(registration.relyingPartyServicePath())).get("usesIntermediaries").isEmpty());
    }

    @Test
    @DisplayName("Should reject served service references without party identifiers")
    void shouldValidateServedServiceReferences() throws Exception {
        Registration registration = createRegistration();
        String reference = """
            {"identifier":[],"serviceIdentifier":"service","registryURI":"https://registry.example/wrp"}
            """;

        request(put(registration.relyingPartyServicePath()), serviceRequestWithReference("servedWRPServices", reference))
            .andExpect(status().isBadRequest());
        assertFalse(read(get(registration.relyingPartyServicePath())).get("isIntermediary").asBoolean());
    }

    private String serviceRequestWithReference(String field, String reference) {
        ObjectNode request = (ObjectNode) objectMapper.readTree(RELYING_PARTY_SERVICE);
        request.put("isIntermediary", "servedWRPServices".equals(field));
        request.set(field, objectMapper.readTree("[" + reference + "]"));

        return request.toString();
    }

    @Test
    @DisplayName("Should keep service URLs on instance updates and reject URL changes without other registration changes")
    void shouldKeepServiceUrlsAndRejectInstanceUrlChangesWithoutStoringOtherChanges() throws Exception {
        Registration registration = createRegistration();
        String entitlement = "urn:test:issuer:" + UUID.randomUUID();
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlement, true, "Issuer", "test-ca"));
        String addedRole = entitlement + ":added";
        Entitlement addedEntitlement = entitlementRepository.saveAndFlush(
            new Entitlement(addedRole, true, "Reader", "test-ca"));
        registerServiceEntitlements(registration, entitlement, addedRole);
        setServiceIssuerUrl(registration, entitlement, "https://issuer.example.test");

        String path = registration.relyingPartyInstancePath();
        String update = """
            {"relyingPartyEntitlements":[{"entitlement":"%s"%s}],
             "relyingPartyEaas":[{"namespace":"changed","intent":"verify"}]}
            """;
        JsonNode before = read(get(path));

        for (String value : List.of("null", "\"https://stale.example.test\"")) {
            String url = ",\"credentialIssuerUrl\":" + value;
            String rejected = update.formatted(entitlement, url + "},{\"entitlement\":\"" + addedRole + "\"");
            request(put(path), rejected).andExpect(status().isBadRequest());
            request(patch(path + "/entitlements"),
                "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + entitlement + "\"" + url + "}]}")
                .andExpect(status().isBadRequest());
            assertEquals(before, read(get(path)));
        }

        read(put(path), update.formatted(entitlement, ",\"credentialIssuerUrl\":\"https://issuer.example.test\""));
        read(put(path), update.formatted(entitlement, ""));
        assertEquals("https://issuer.example.test", read(get(path))
            .at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
        setServiceIssuerUrl(registration, entitlement, null);
        read(put(path), update.formatted(entitlement, ",\"credentialIssuerUrl\":null"));
        assertTrue(read(get(path)).at("/relyingPartyEntitlements/0/credentialIssuerUrl").isNull());
        entitlementRepository.delete(addedEntitlement);
    }

    @Test
    @DisplayName("Should share service URLs by exact role and keep URLs when all instances remove the role")
    void shouldShareServiceUrlsByExactRoleAndKeepUrlsWhenAllInstancesRemoveTheRole() throws Exception {
        Registration registration = createRegistration();
        String entitlement = "urn:test:issuer:" + UUID.randomUUID();
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlement, true, "Issuer", "test-ca"));
        String roles = "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + entitlement + "\"}]}";
        String issuerUrl = "https://shared.example.test/Issuer";
        registerServiceEntitlements(registration, entitlement);
        setServiceIssuerUrl(registration, entitlement, issuerUrl);
        request(patch(registration.relyingPartyServicePath() + "/credential-issuer-urls"),
            "[{\"entitlement\":\"" + entitlement.toUpperCase() + "\",\"credentialIssuerUrl\":\"https://case.example.test/Issuer\"}]")
            .andExpect(status().isBadRequest());
        request(patch(registration.relyingPartyServicePath() + "/credential-issuer-urls"),
            "[{\"entitlement\":\"" + entitlement + " \",\"credentialIssuerUrl\":\"https://space.example.test/Issuer\"}]")
            .andExpect(status().isBadRequest());
        read(patch(registration.relyingPartyInstancePath() + "/entitlements"), roles);
        JsonNode second = read(post(registration.relyingPartyServicePath() + "/instances"),
            roles.replace("}]}", "}],\"relyingPartyEaas\":[{\"namespace\":\"separate\",\"intent\":\"read\"}]}"));
        String secondPath = "/v2/instances/" + second.get("id").asString();
        assertEquals(issuerUrl, second.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
        JsonNode registry = read(get("/v2/credential-issuers"));
        assertTrue(registry.get("credential_issuer_urls").toString().contains(issuerUrl));
        assertFalse(registry.toString().contains("case.example.test"));
        assertFalse(registry.toString().contains("space.example.test"));
        request(post(registration.relyingPartyServicePath() + "/instances"),
            "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + entitlement
                + "\",\"credentialIssuerUrl\":\"https://stale.example.test\"}],\"relyingPartyEaas\":[]}")
            .andExpect(status().isBadRequest());
        assertEquals(2, read(get(registration.relyingPartyServicePath())).get("instanceIds").size());
        request(patch(registration.relyingPartyInstancePath() + "/revoke")).andExpect(status().isNoContent());
        assertTrue(read(get("/v2/credential-issuers")).toString().contains(issuerUrl));
        request(patch(secondPath + "/revoke")).andExpect(status().isNoContent());
        assertFalse(read(get("/v2/credential-issuers")).toString().contains(issuerUrl));
        setServiceIssuerUrl(registration, entitlement, "https://changed.example.test/Issuer");
        assertEquals("https://changed.example.test/Issuer", read(get(secondPath))
            .at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
        assertEquals("separate", read(get(secondPath)).at("/relyingPartyEaas/0/namespace").asString());

        Registration otherService = createRegistration();
        registerServiceEntitlements(otherService, entitlement);
        read(patch(otherService.relyingPartyInstancePath() + "/entitlements"), roles);
        assertTrue(read(get(otherService.relyingPartyInstancePath())).at("/relyingPartyEntitlements/0/credentialIssuerUrl").isNull());

        JsonNode otherServiceUrls = read(get(otherService.relyingPartyServicePath() + "/credential-issuer-urls"));
        assertEquals(entitlement, otherServiceUrls.get(0).get("entitlement").asString());
        assertTrue(otherServiceUrls.get(0).get("credentialIssuerUrl").isNull());

        request(patch(registration.relyingPartyInstancePath() + "/entitlements"), "{\"relyingPartyEntitlements\":[]}")
            .andExpect(status().isBadRequest());
        request(patch(secondPath + "/entitlements"), "{\"relyingPartyEntitlements\":[]}")
            .andExpect(status().isBadRequest());
        assertFalse(read(get("/v2/credential-issuers")).toString().contains("changed.example.test"));
        assertTrue(read(get(registration.relyingPartyServicePath() + "/credential-issuer-urls"))
            .toString().contains("changed.example.test"));
        setServiceIssuerUrl(registration, entitlement, null);
        assertTrue(read(get(secondPath)).at("/relyingPartyEntitlements/0/credentialIssuerUrl").isNull());
        assertEquals(1, read(get(registration.relyingPartyServicePath() + "/credential-issuer-urls")).size());
    }

    @Test
    @DisplayName("Should reject service URL access without authentication and reject invalid URL lists without configuration changes")
    void shouldRejectUnauthenticatedServiceUrlAccessAndInvalidListsWithoutStoringChanges() throws Exception {
        Registration registration = createRegistration();
        String path = registration.relyingPartyServicePath() + "/credential-issuer-urls";
        mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
        mockMvc.perform(patch(path).contentType(MediaType.APPLICATION_JSON).content("[]"))
            .andExpect(status().isUnauthorized());
        request(get("/v2/services/" + UUID.randomUUID() + "/credential-issuer-urls"))
            .andExpect(status().isNotFound());
        request(patch("/v2/services/" + UUID.randomUUID() + "/credential-issuer-urls"), "[]")
            .andExpect(status().isNotFound());
        testEntitlement = entitlementRepository.saveAndFlush(
            new Entitlement("urn:test:retained", true, "Issuer", "test-ca"));
        registerServiceEntitlements(registration, "urn:test:retained");
        setServiceIssuerUrl(registration, "urn:test:retained", "https://original.example.test");
        JsonNode before = read(get(path));
        read(patch(path), "[{\"entitlement\":\"urn:test:retained\"}]");
        assertEquals(before, read(get(path)));
        for (String body : List.of("[null]", "[{\"entitlement\":\" \"}]",
            "[{\"entitlement\":\"urn:test:retained\",\"credentialIssuerUrl\":null},{\"entitlement\":\"urn:test:retained\"}]",
            "[{\"entitlement\":\"urn:test:retained\",\"credentialIssuerUrl\":null},"
                + "{\"entitlement\":\"urn:test:retained\",\"credentialIssuerUrl\":\"HTTPS://issuer.example.test\"}]",
            "[{\"entitlement\":\"urn:test:unknown\",\"credentialIssuerUrl\":\"https://unknown.example.test\"}]")) {
            request(patch(path), body).andExpect(status().isBadRequest());
            assertEquals(before, read(get(path)));
        }
        request(patch(registration.relyingPartyPath() + "/revoke")).andExpect(status().isNoContent());
        request(patch(path), "[{\"entitlement\":\"urn:test:retained\",\"credentialIssuerUrl\":null}]")
            .andExpect(status().isBadRequest());
        assertEquals(before, read(get(path)));
    }

    @Test
    @DisplayName("Should register service roles before instance selection and keep referenced roles")
    void shouldRegisterServiceRolesBeforeInstanceSelectionAndKeepReferencedRoles() throws Exception {
        Registration registration = createRegistration();
        String role = "urn:test:service-role:" + UUID.randomUUID();
        testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(role, true, "Issuer", "test-ca"));
        request(patch(registration.relyingPartyServicePath() + "/credential-issuer-urls"),
            "[{\"entitlement\":\"" + role + "\",\"credentialIssuerUrl\":\"https://issuer.example.test\"}]")
            .andExpect(status().isBadRequest());
        JsonNode serviceBefore = read(get(registration.relyingPartyServicePath()));
        JsonNode instanceBefore = read(get(registration.relyingPartyInstancePath()));
        assertTrue(serviceBefore.get("entitlements").isEmpty());
        String roles = "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + role + "\"}]}";
        String choices = "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + role + "\"}],\"relyingPartyEaas\":[]}";

        for (var write : List.of(post(registration.relyingPartyServicePath() + "/instances"),
            put(registration.relyingPartyInstancePath()))) {
            request(write, choices).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error_description", org.hamcrest.Matchers.containsString("role is not on the service")));
        }
        request(patch(registration.relyingPartyInstancePath() + "/entitlements"), roles)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error_description", org.hamcrest.Matchers.containsString("role is not on the service")));
        assertEquals(serviceBefore, read(get(registration.relyingPartyServicePath())));
        assertEquals(instanceBefore, read(get(registration.relyingPartyInstancePath())));
        assertEquals(1, relyingPartyInstanceRepository.count());

        ObjectNode definition = (ObjectNode) objectMapper.readTree(RELYING_PARTY_SERVICE);
        definition.set("entitlements", objectMapper.valueToTree(List.of(role)));
        JsonNode separateService = read(post(registration.relyingPartyPath() + "/services"), definition.toString());
        assertEquals(role, separateService.at("/entitlements/0").asString());
        assertTrue(separateService.get("instanceIds").isEmpty());
        read(put(registration.relyingPartyServicePath()), definition.toString());
        assertEquals(instanceBefore, read(get(registration.relyingPartyInstancePath())));
        read(put(registration.relyingPartyServicePath()), RELYING_PARTY_SERVICE);
        assertEquals(role, read(get(registration.relyingPartyServicePath())).at("/entitlements/0").asString());
        String urls = registration.relyingPartyServicePath() + "/credential-issuer-urls";
        assertEquals(role, read(get(urls)).at("/0/entitlement").asString());
        setServiceIssuerUrl(registration, role, "https://issuer.example.test");

        read(patch(registration.relyingPartyInstancePath() + "/entitlements"), roles);
        request(patch(registration.relyingPartyInstancePath() + "/revoke")).andExpect(status().isNoContent());
        definition.set("entitlements", objectMapper.valueToTree(List.of()));
        request(put(registration.relyingPartyServicePath()), definition.toString()).andExpect(status().isBadRequest());
        request(patch(registration.relyingPartyServicePath() + "/entitlements"), "{\"entitlements\":[]}")
            .andExpect(status().isBadRequest());
        assertEquals("https://issuer.example.test", read(get(urls)).at("/0/credentialIssuerUrl").asString());
        assertEquals(role, read(get(registration.relyingPartyServicePath())).at("/entitlements/0").asString());
        assertEquals(role, read(get(registration.relyingPartyInstancePath())).at("/relyingPartyEntitlements/0/entitlement").asString());
        request(patch(registration.relyingPartyInstancePath() + "/entitlements"), "{\"relyingPartyEntitlements\":[]}")
            .andExpect(status().isBadRequest());
        assertEquals(role, read(get(registration.relyingPartyServicePath())).at("/entitlements/0").asString());
    }

    @Test
    @DisplayName("Should deny service role changes without authentication")
    void shouldDenyServiceRoleChangesWithoutAuthentication() throws Exception {
        Registration registration = createRegistration();

        mockMvc.perform(patch(registration.relyingPartyServicePath() + "/entitlements")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"entitlements\":[\"https://uri.etsi.org/19475/Entitlement/QEAA_Provider\"]}"))
            .andExpect(status().isUnauthorized());

        assertTrue(read(get(registration.relyingPartyServicePath())).get("entitlements").isEmpty());
    }

    @Test
    @DisplayName("Should reject role changes for a missing service")
    void shouldRejectRoleChangesForMissingService() throws Exception {
        request(patch("/v2/services/" + UUID.randomUUID() + "/entitlements"), "{\"entitlements\":[]}")
            .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Should update service roles and URLs together without changing existing URLs or instance choices")
    void shouldUpdateServiceRolesAndUrlsTogetherWithoutChangingExistingUrlsOrInstanceChoices() throws Exception {
        Registration registration = createRegistration();
        String role = "https://uri.etsi.org/19475/Entitlement/QEAA_Provider";
        String existingRole = "https://uri.etsi.org/19475/Entitlement/PID_Provider";
        registerServiceEntitlements(registration, existingRole);
        setServiceIssuerUrl(registration, existingRole, "https://existing.example.test/old");
        read(patch(registration.relyingPartyInstancePath() + "/entitlements"), """
            {"relyingPartyEntitlements":[{"entitlement":"%s"}]}
            """.formatted(existingRole));

        read(patch(registration.relyingPartyServicePath() + "/entitlements"), """
            {"entitlements":["%s","%s"],
             "credentialIssuerUrls":[{"entitlement":"%s","credentialIssuerUrl":"https://issuer.example.test"}]}
            """.formatted(existingRole, role, role));

        request(get(registration.relyingPartyServicePath()))
            .andExpect(jsonPath("$.entitlements", org.hamcrest.Matchers.containsInAnyOrder(existingRole, role)));
        request(get(registration.relyingPartyServicePath() + "/credential-issuer-urls"))
            .andExpect(jsonPath("$[?(@.entitlement == '%s')].credentialIssuerUrl".formatted(role),
                org.hamcrest.Matchers.contains("https://issuer.example.test")))
            .andExpect(jsonPath("$[?(@.entitlement == '%s')].credentialIssuerUrl".formatted(existingRole),
                org.hamcrest.Matchers.contains("https://existing.example.test/old")));
        request(get(registration.relyingPartyInstancePath()))
            .andExpect(jsonPath("$.relyingPartyEntitlements[*].entitlement", org.hamcrest.Matchers.contains(existingRole)));
    }

    @Test
    @DisplayName("Should keep the stored role and URL when a replacement includes a URL outside its role list")
    void shouldKeepStoredRoleAndUrlWhenReplacementIncludesUrlOutsideItsRoleList() throws Exception {
        Registration registration = createRegistration();
        String service = registration.relyingPartyServicePath();
        String existing = "https://uri.etsi.org/19475/Entitlement/PID_Provider";
        String replacement = "https://uri.etsi.org/19475/Entitlement/QEAA_Provider";
        registerServiceEntitlements(registration, existing);
        setServiceIssuerUrl(registration, existing, "https://original.example.test");

        request(patch(service + "/entitlements"), """
            {"entitlements":["%s"],"credentialIssuerUrls":[
              {"entitlement":"%s","credentialIssuerUrl":"https://new.example.test"},
              {"entitlement":"%s","credentialIssuerUrl":null}]}
            """.formatted(replacement, replacement, existing)).andExpect(status().isBadRequest());

        request(get(service)).andExpect(jsonPath("$.entitlements", org.hamcrest.Matchers.contains(existing)));
        request(get(service + "/credential-issuer-urls"))
            .andExpect(jsonPath("$[*].entitlement", org.hamcrest.Matchers.contains(existing)))
            .andExpect(jsonPath("$[0].credentialIssuerUrl").value("https://original.example.test"));
    }

    @Test
    @DisplayName("Should reject an HTTP URL for a service role")
    void shouldRejectHttpUrlForServiceRole() throws Exception {
        assertRejectedServiceEntitlementsChange("""
            {"entitlements":["urn:test:issuer"],
             "credentialIssuerUrls":[{"entitlement":"urn:test:issuer","credentialIssuerUrl":"http://issuer.example.test"}]}
            """);
    }

    @Test
    @DisplayName("Should reject a service role that is not in the role catalog")
    void shouldRejectServiceRoleOutsideRoleCatalog() throws Exception {
        assertRejectedServiceEntitlementsChange("{\"entitlements\":[\"urn:test:unknown\"]}");
    }

    @Test
    @DisplayName("Should reject duplicate service roles")
    void shouldRejectDuplicateServiceRoles() throws Exception {
        assertRejectedServiceEntitlementsChange("{\"entitlements\":[\"urn:test:issuer\",\"urn:test:issuer\"]}");
    }

    @Test
    @DisplayName("Should reject duplicate URL entries for a service role")
    void shouldRejectDuplicateIssuerUrlEntriesForServiceRole() throws Exception {
        assertRejectedServiceEntitlementsChange("""
            {"entitlements":["urn:test:issuer"],"credentialIssuerUrls":[
              {"entitlement":"urn:test:issuer","credentialIssuerUrl":null},
              {"entitlement":"urn:test:issuer","credentialIssuerUrl":"https://issuer.example.test"}]}
            """);
    }

    private void assertRejectedServiceEntitlementsChange(String body) throws Exception {
        Registration registration = createRegistration();
        testEntitlement = entitlementRepository.saveAndFlush(
            new Entitlement("urn:test:issuer", true, "Issuer", "test-ca"));

        request(patch(registration.relyingPartyServicePath() + "/entitlements"), body)
            .andExpect(status().isBadRequest());
    }

    private void registerServiceEntitlements(Registration registration, String... entitlements) throws Exception {
        JsonNode service = read(get(registration.relyingPartyServicePath()));
        List<String> roles = new ArrayList<>();
        service.get("entitlements").forEach(role -> roles.add(role.asString()));
        roles.addAll(List.of(entitlements));
        ObjectNode body = (ObjectNode) objectMapper.readTree(RELYING_PARTY_SERVICE);
        body.set("entitlements", objectMapper.valueToTree(roles.stream().distinct().toList()));
        read(put(registration.relyingPartyServicePath()), body.toString());
    }

    private void setServiceIssuerUrl(Registration registration, String entitlement, String credentialIssuerUrl) throws Exception {
        read(patch(registration.relyingPartyServicePath() + "/credential-issuer-urls"),
            "[{\"entitlement\":\"" + entitlement + "\",\"credentialIssuerUrl\":"
                + (credentialIssuerUrl == null ? "null" : "\"" + credentialIssuerUrl + "\"") + "}]");
    }

    private String renameServiceRequest(String tradeName) {
        return "{\"serviceTradeName\":\"" + tradeName + "\","
            + "\"srvDescription\":[{\"lang\":\"nb\",\"content\":\"Beskrivelse\"}],"
            + "\"email\":\"post@example.test\"}";
    }

    private void setOrgno(Registration registration, String orgno) {
        var relyingParty = relyingPartyRepository.findById(UUID.fromString(registration.relyingPartyId())).orElseThrow();
        relyingParty.setOrgno(orgno);
        relyingPartyRepository.saveAndFlush(relyingParty);
    }

    private void revokeParty(String relyingPartyId) {
        var relyingParty = relyingPartyRepository.findById(UUID.fromString(relyingPartyId)).orElseThrow();
        relyingParty.revoke();
        relyingPartyRepository.saveAndFlush(relyingParty);
    }

    private void suspendService(Registration registration) {
        jdbcTemplate.update(
            "UPDATE wallet_relying_party_service SET status = ?, suspended_at = ? WHERE id = ?",
            WalletRelyingPartyService.STATUS_SUSPENDED, LocalDate.now(ZoneOffset.UTC), registration.relyingPartyServiceId());
    }

    private void clearIntendedUseRevocation(Registration registration, String intendedUseId) {
        jdbcTemplate.update(
            "UPDATE wallet_relying_party_service_intended_use SET revoked_at = NULL "
                + "WHERE id = ? AND wallet_relying_party_service_id = ?",
            intendedUseId, registration.relyingPartyServiceId());
    }

    private Registration createRegistration() throws Exception {
        String relyingPartyId = read(post("/v2/relying-parties"), "{\"orgno\":\"" + TestDataGenerator.generateValidOrgno() + "\"}")
            .get("id").asString();
        String relyingPartyServiceId = read(post("/v2/relying-parties/" + relyingPartyId + "/services"), RELYING_PARTY_SERVICE)
            .get("id").asString();
        String relyingPartyInstanceId = read(post("/v2/services/" + relyingPartyServiceId + "/instances"), RELYING_PARTY_INSTANCE)
            .get("id").asString();
        return new Registration(relyingPartyId, relyingPartyServiceId, relyingPartyInstanceId);
    }

    private ResultActions request(MockHttpServletRequestBuilder builder) throws Exception {
        return mockMvc.perform(builder.header("X-API-KEY", API_KEY));
    }

    private ResultActions request(MockHttpServletRequestBuilder builder, String content) throws Exception {
        return request(builder.contentType(MediaType.APPLICATION_JSON).content(content));
    }

    private JsonNode read(MockHttpServletRequestBuilder builder) throws Exception {
        return read(request(builder));
    }

    private JsonNode read(MockHttpServletRequestBuilder builder, String content) throws Exception {
        return read(request(builder, content));
    }

    private JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private record Registration(String relyingPartyId, String relyingPartyServiceId, String relyingPartyInstanceId) {
        String relyingPartyPath() { return "/v2/relying-parties/" + relyingPartyId; }
        String informationPath() { return relyingPartyPath(); }
        String relyingPartyServicePath() { return "/v2/services/" + relyingPartyServiceId; }
        String relyingPartyInstancePath() { return "/v2/instances/" + relyingPartyInstanceId; }
        String intendedUsesPath() { return relyingPartyServicePath() + "/intended-uses"; }
        List<String> resourcePaths() { return List.of(relyingPartyPath(), relyingPartyServicePath(), relyingPartyInstancePath()); }
    }
}
