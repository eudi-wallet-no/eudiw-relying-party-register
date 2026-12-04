package no.idporten.eudiw.rp.admin.web;

import no.idporten.eudiw.rp.admin.integrations.registerservice.ServiceStatus;
import no.idporten.eudiw.rp.admin.integrations.registerservice.CertificateType;
import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.security.SecurityTestUtils;
import no.idporten.eudiw.rp.admin.service.MockWebServerConfiguration;
import no.idporten.eudiw.rp.admin.service.accesscertificates.PKCS10CertificationRequestConverter;
import no.idporten.eudiw.rp.admin.testdata.CertificatesGenerator;
import no.idporten.eudiw.rp.admin.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.admin.web.form.InstanceRoleOption;
import no.idporten.eudiw.rp.admin.web.form.InstanceRolesForm;
import no.idporten.eudiw.rp.admin.web.form.ServiceCredentialIssuerUrlsForm;
import no.idporten.eudiw.rp.admin.web.resource.PagedResponse;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyEntitlementResource;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.admin.web.resource.certificates.RelyingPartyCertificateResource;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.regex.Pattern;
import org.springframework.web.util.HtmlUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("junit")
@AutoConfigureMockMvc
@Import(MockWebServerConfiguration.class)
class RegistrationWorkflowTests {

    private static final String RETAINED_ROLE = " urn:Retained/Role+Case ";


    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private MockWebServer server;

    private final JsonMapper jsonMapper = new JsonMapper();
    private final UUID relyingPartyServiceId = new UUID(0, 2);
    private final UUID relyingPartyId = new UUID(0, 3);
    private final List<String> expectedRequests = new ArrayList<>();
    private RelyingPartyResource relyingPartyResource;
    private String expectedUpdatedServiceName;
    private int initialRequestCount;
    private String expectedRelyingPartyAlias;
    private String expectedRolesRequest;
    private String expectedEaasRequest;
    private String expectedServiceInformation;
    private String expectedCredentialIssuerUrls;

    @BeforeEach
    void setUp() {
        var certificate = ResourceGenerator.generateCertificateResource();
        var accessCertificate = new RelyingPartyCertificateResource(certificate.certificate(), new UUID(0, 4), null, 0);
        var issuerCertificate = new RelyingPartyCertificateResource(
            certificate.certificate(),
            new UUID(0, 5),
            "https://uri.etsi.org/19475/Entitlement/QEAA_Provider",
            0);
        relyingPartyResource = new RelyingPartyResource(
            new UUID(0, 1),
            "123456785",
            "Service name",
            "Legal name",
            true,
            List.of(new RelyingPartyEntitlementResource(issuerCertificate.entitlement(), "Issuer", "https://issuer.test")),
            List.of(),
            List.of(accessCertificate),
            List.of(issuerCertificate),
            1700000000000L,
            1710000000000L,
            true,
            new RelyingPartyResource.RelyingPartyDetails("Original alias", "NO", "WalletRelyingParty",
                new RelyingPartyResource.LegalPersonDetails(List.of("Legal name"), List.of()),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, null, null),
            null,
            List.of(),
            relyingPartyId,
            relyingPartyServiceId);
        initialRequestCount = server.getRequestCount();
    }

    @AfterEach
    void verifyBackendRequests() throws Exception {
        for (String expected : expectedRequests) {
            var request = server.takeRequest(1, TimeUnit.SECONDS);
            assertNotNull(request, "Missing backend request: " + expected);
            assertEquals(expected, request.getMethod() + " " + request.getPath());
            if (expectedUpdatedServiceName != null && "PUT".equals(request.getMethod())) {
                assertEquals(
                    expectedUpdatedServiceName,
                    jsonMapper.readTree(request.getBody().readUtf8())
                        .get("name")
                        .asString());
            }
            if (expectedRolesRequest != null && "PATCH".equals(request.getMethod())) {
                assertEquals(jsonMapper.readTree(expectedRolesRequest),
                    jsonMapper.readTree(request.getBody().readUtf8()));
            }

            if (expectedCredentialIssuerUrls != null && "PATCH".equals(request.getMethod())) {
                assertEquals(jsonMapper.readTree(expectedCredentialIssuerUrls),
                    jsonMapper.readTree(request.getBody().readUtf8()));
            }

            if (expectedEaasRequest != null && "PATCH".equals(request.getMethod())) {
                assertEquals(jsonMapper.readTree(expectedEaasRequest),
                    jsonMapper.readTree(request.getBody().readUtf8()));
            }
            if (expectedServiceInformation != null && "PATCH".equals(request.getMethod())) {
                assertEquals(jsonMapper.readTree(expectedServiceInformation),
                    jsonMapper.readTree(request.getBody().readUtf8()));
            }
            if (expectedRelyingPartyAlias != null && "PATCH".equals(request.getMethod())) {
                assertEquals(jsonMapper.readTree(expectedRelyingPartyAlias),
                    jsonMapper.readTree(request.getBody().readUtf8()));
            }
        }
        assertEquals(initialRequestCount + expectedRequests.size(), server.getRequestCount(),
            "Unexpected backend request, e.g. V1 lookup, write or download after access denial");
    }

    @Test
    @DisplayName("Should preserve combined search filters and sorted pages when returning from registration details")
    void shouldPreserveCombinedSearchFiltersAndSortedPagesWhenReturningFromDetails() throws Exception {
        UUID secondInstanceId = relyingPartyResource.id();
        URI originalSearch = URI.create("/search?searchTerm=Test&includeInactive=true&hideSyntheticOrgnos=true"
            + "&requiredEntitlements=urn%3Afirst&requiredEntitlements=urn%3Asecond&page=2&sort=name");
        enqueueSearchPage(1, "name", "Second service");
        String secondPageHtml = mockMvc.perform(get(originalSearch).with(login(true)))
            .andExpectAll(status().isOk(), view().name("search_view"),
                content().string(allOf(
                    containsString("data-count=\"4\""), containsString("aria-label=\"4 aktive filter\""),
                    containsString("<td>123456785</td>"), containsString("<span>Legal name</span>"),
                    containsString("href=\"" + partyOverviewPath() + "?returnUrl="),
                    containsString("href=\"" + serviceDetailsPath() + "?returnUrl="),
                    containsString("<div>Second service</div>"),
                    containsString("data-color=\"success\">Aktiv</span>"),
                    containsString("<span>First role</span>"))))
            .andReturn().getResponse().getContentAsString();

        URI detailsLink = navigationLink(secondPageHtml, partyOverviewPath(), "returnUrl=");
        enqueueRelyingParty("Original alias");
        enqueue("GET", "/v2/services?partyId=" + relyingPartyId + "&includeInactive=true&page=0&pageSize=100",
            new PagedResponse<>(List.of(), new PagedResponse.PageMetadata(100, 0, 0, 0)));
        String detailsHtml = mockMvc.perform(get(detailsLink).with(login(true)))
            .andExpectAll(status().isOk(), view().name("party_overview_view"))
            .andReturn().getResponse().getContentAsString();

        URI returnLink = navigationLink(detailsHtml, "/search", "page=2");
        assertEquals(originalSearch, returnLink);

        URI serviceLink = navigationLink(secondPageHtml, serviceDetailsPath(), "returnUrl=");
        enqueueRelyingParty("Original alias");
        enqueueService();
        enqueueCredentialIssuerUrlRoleCatalog();
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/credential-issuer-urls", List.of());
        enqueueServiceInstances(secondInstanceId);
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/intended-uses", List.of());
        String serviceHtml = mockMvc.perform(get(serviceLink).with(login(true)))
            .andExpectAll(status().isOk(), view().name("service_overview_view"))
            .andReturn().getResponse().getContentAsString();
        assertEquals(originalSearch, navigationLink(serviceHtml, "/search", "page=2"));

        enqueueLookup();
        expectedRequests.add("PATCH /v2/instances/" + secondInstanceId + "/revoke");
        server.enqueue(new MockResponse().setResponseCode(204));
        String redirect = mockMvc.perform(post("/admin/status/" + secondInstanceId + "/revoke").with(login(true)).with(csrf())
                .param("returnUrl", originalSearch.toString()))
            .andExpect(status().is3xxRedirection())
            .andReturn().getResponse().getRedirectedUrl();
        relyingPartyResource = relyingPartyResource.withActive(false);
        enqueueLookup();
        detailsHtml = mockMvc.perform(get(URI.create(redirect)).with(login(true)))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertEquals(originalSearch, navigationLink(detailsHtml, "/search", "page=2"));
        enqueueSearchPage(1, "name", "Second service");
        mockMvc.perform(get(returnLink).with(login(true)))
            .andExpectAll(status().isOk(), content().string(containsString("<div>Second service</div>")));
    }

    @Test
    @DisplayName("Should show search results without dates and sort by service name by default")
    void shouldShowSearchResultsWithoutDatesSortedByServiceNameByDefault() throws Exception {
        enqueueSearchPage(0, "name", "First service");
        String html = mockMvc.perform(get("/search").with(login(true))
                .param("searchTerm", "Test").param("includeInactive", "true").param("hideSyntheticOrgnos", "true")
                .param("requiredEntitlements", "urn:first", "urn:second"))
            .andExpectAll(status().isOk(), content().string(allOf(
                containsString("<div>First service</div>"),
                containsString("<label for=\"search_term\" class=\"ds-label\">"
                    + "Søk på organisasjonsnummer, brukarstad eller teneste</label>"),
                not(containsString("Oppretta")), not(containsString("Sist endra")))))
            .andReturn().getResponse().getContentAsString();

        assertTrue(Pattern.compile("<th scope=\"col\" aria-sort=\"ascending\">\\s*<a[^>]*>\\s*Teneste\\s*</a>")
            .matcher(html).find());
        var row = Pattern.compile("(?s)<tbody>\\s*<tr>.*?</tr>").matcher(html);
        assertTrue(row.find());
        assertEquals(5, Pattern.compile("<td(?:\\s|>)").matcher(row.group()).results().count());
    }

    @Test
    @DisplayName("Should preserve combined search filters when changing pages and sorting")
    void shouldPreserveCombinedSearchFiltersWhenChangingPagesAndSorting() throws Exception {
        enqueueSearchPage(1, "name", "Second service");
        String secondPageHtml = mockMvc.perform(get("/search").with(login(true))
                .param("searchTerm", "Test").param("includeInactive", "true").param("hideSyntheticOrgnos", "true")
                .param("requiredEntitlements", "urn:first", "urn:second")
                .param("page", "2").param("sort", "name"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertTrue(Pattern.compile("<th scope=\"col\" aria-sort=\"ascending\">\\s*<a[^>]*>\\s*Teneste\\s*</a>")
            .matcher(secondPageHtml).find());

        enqueueSearchPage(0, "name", "First service");
        String firstPageHtml = mockMvc.perform(get(navigationLink(secondPageHtml, "/search", "page=1")).with(login(true)))
            .andExpectAll(status().isOk(), content().string(containsString("<div>First service</div>")))
            .andReturn().getResponse().getContentAsString();

        enqueueSearchPage(0, "orgno", "First service");
        String organizationNumberSortedHtml = mockMvc.perform(get(navigationLink(firstPageHtml, "/search", "sort=orgno")).with(login(true)))
            .andExpectAll(status().isOk(), content().string(containsString("<div>First service</div>")))
            .andReturn().getResponse().getContentAsString();
        assertTrue(Pattern.compile("<th scope=\"col\" aria-sort=\"ascending\">\\s*<a[^>]*>\\s*Org\\.nr\\.\\s*</a>")
            .matcher(organizationNumberSortedHtml).find());
    }

    @Test
    @DisplayName("Should search only authorized registrations and keep links to matching services")
    void shouldSearchOnlyAuthorizedRegistrationsAndKeepLinksToMatchingServices() throws Exception {
        var matching = new V2RegisterClient.Registration(
            relyingPartyResource.id(), relyingPartyId, relyingPartyServiceId, "Kontrollteneste",
            List.of(new V2RegisterClient.Role("Service Provider")), 1700000000000L, 1710000000000L);
        var other = new V2RegisterClient.Registration(new UUID(0, 9), relyingPartyId, new UUID(0, 99),
            "Annan teneste", List.of(), null, null);
        enqueue("GET", "/v2/registrations?orgno=" + relyingPartyResource.orgno(), List.of(matching, other));

        mockMvc.perform(get("/registrations").with(login(false))
                .param("searchTerm", "  KONTROLL  ").param("orgno", "987654321"))
            .andExpectAll(status().isOk(), content().string(allOf(
                containsString("href=\"" + serviceDetailsPath() + "\""),
                containsString("Kontrollteneste"), not(containsString("Annan teneste")))));
    }

    @Test
    @DisplayName("Should display register service failures instead of empty registration search results")
    void shouldDisplayRegisterServiceFailuresInsteadOfEmptyRegistrationSearchResults() throws Exception {
        expectedRequests.add("GET /v2/registrations?orgno=" + relyingPartyResource.orgno());
        server.enqueue(new MockResponse().setResponseCode(500).setHeader("Content-Type", "application/json")
            .setBody("{\"error\":\"service_unavailable\",\"error_description\":\"Register service unavailable\"}"));

        mockMvc.perform(get("/registrations").with(login(false)).param("searchTerm", "Test"))
            .andExpectAll(status().isInternalServerError(), view().name("error/5xx"));
    }

    @ParameterizedTest
    @CsvSource({
        "search, 500, '{\"error\":\"service_unavailable\",\"error_description\":\"Register service unavailable\"}'",
        "catalog, 500, '{\"error\":\"service_unavailable\",\"error_description\":\"Register service unavailable\"}'",
        "search, 200, not json",
        "catalog, 200, not json"})
    @DisplayName("Should show V2 search and catalog failures without falling back to V1 or displaying empty results")
    void shouldShowV2SearchAndCatalogFailuresWithoutFallback(String failedOperation, int status, String body) throws Exception {
        String failedPath = "/v2/services?searchTerm=&includeInactive=false&hideSyntheticOrgnos=false&page=0&pageSize=25&sort=name";
        if (failedOperation.equals("catalog")) {
            enqueue("GET", failedPath, new PagedResponse<>(List.of(), new PagedResponse.PageMetadata(25, 0, 0, 0)));
            failedPath = "/v2/entitlements?includeInactive=false";
        }
        expectedRequests.add("GET " + failedPath);
        server.enqueue(new MockResponse().setResponseCode(status).setHeader("Content-Type", "application/json")
            .setBody(body));

        mockMvc.perform(get("/search").with(login(true)))
            .andExpectAll(status().isInternalServerError(), view().name("error/5xx"));
    }

    @Test
    @DisplayName("Should offer active V2 roles in the administrator create form")
    void shouldOfferActiveV2RolesInAdministratorCreateForm() throws Exception {
        enqueue("GET", "/v2/entitlements?includeInactive=false", new V2RegisterClient.Entitlements(List.of(
            new V2RegisterClient.Entitlement(new UUID(0, 7), "urn:additional", true, "Additional role"))));

        mockMvc.perform(get("/create").with(login(true)))
            .andExpectAll(status().isOk(), view().name("create_form_view"),
                content().string(containsString("Additional role")));
    }

    @ParameterizedTest
    @EnumSource(CertificateType.class)
    @DisplayName("Should return to the selected certificate list from the certificate form")
    void shouldReturnToSelectedCertificateListFromCertificateForm(CertificateType certificateType) throws Exception {
        String certificateTab = certificateType.pathSegment() + "-certificates";
        enqueueLookup();

        mockMvc.perform(get("/csr/" + certificateType.pathSegment() + "/" + relyingPartyResource.id()).with(login(false)))
            .andExpectAll(status().isOk(),
                content().string(containsString("href=\"/details/" + relyingPartyResource.id() + "#" + certificateTab + "\"")));

        enqueueLookup();
        mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(false)))
            .andExpectAll(status().isOk(),
                content().string(allOf(containsString("href=\"#" + certificateTab + "\""),
                    containsString("id=\"" + certificateTab + "\""))));
    }

    @ParameterizedTest
    @EnumSource(CertificateType.class)
    @DisplayName("Should submit an access or issuer certificate order for the owning organization")
    void shouldSubmitCertificateOrderForOwningOrganization(CertificateType certificateType) throws Exception {
        enqueueLookup();
        var certificationRequest = CertificatesGenerator.generatePKCS10Csr();
        var certificate = activeCertificate(certificateType);
        String path = "/v2/instances/" + relyingPartyResource.id() + "/certificates/" + certificateType.pathSegment();
        enqueue("POST", path, certificate);

        mockMvc.perform(post("/csr/" + certificateType.pathSegment() + "/" + relyingPartyResource.id())
                .with(csrf())
                .with(login(false))
                .formField("csrField", PKCS10CertificationRequestConverter.toString(certificationRequest))
                .formField("entitlement", relyingPartyResource.issuerCertificates().getFirst().entitlement()))
            .andExpectAll(status().isOk(), view().name(certificateType == CertificateType.ISSUER
                    ? "csr_issuer_submit_success_view" : "csr_submit_success_view"),
                content().string(containsString("href=\"/details/" + relyingPartyResource.id()
                    + "#" + certificateType.pathSegment() + "-certificates\"")));
    }

    @ParameterizedTest
    @EnumSource(CertificateType.class)
    @DisplayName("Should download an existing access or issuer certificate for the owning organization")
    void shouldDownloadExistingCertificatesForOwningOrganization(CertificateType certificateType) throws Exception {
        enqueueLookup();
        var certificate = certificate(certificateType);
        enqueue(
            "GET",
            "/v2/instances/" + relyingPartyResource.id() + "/certificates/" + certificateType.pathSegment() + "/" + certificate.id(),
            certificate);
        String downloadPath = "/get-certificate/" + relyingPartyResource.id() + (certificateType == CertificateType.ISSUER ? "/issuer" : "")
            + "/" + certificate.id();

        mockMvc.perform(get(downloadPath).with(login(false)))
            .andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({
        "true, true, revoked, false",
        "false, true, revoked, false",
        "true, true, unrevoked, true",
        "false, true, unrevoked, true",
        "true, true, absent, true",
        "false, true, absent, true",
        "true, false, unrevoked, false",
        "false, false, unrevoked, false"
    })
    @DisplayName("Should preserve existing certificate actions and offer ordering only when the instance and party allow it")
    void shouldPreserveExistingCertificateActionsAndOfferOrderingOnlyWhenTheInstanceAndPartyAllowIt(
        boolean administrator, boolean active, String partyState, boolean orderingAllowed
    ) throws Exception {
        var party = relyingPartyResource.relyingParty();
        relyingPartyResource = relyingPartyResource.withActive(active)
            .withRelyingParty(partyState.equals("absent") ? null : new RelyingPartyResource.RelyingPartyDetails(
                party.tradeName(), party.country(), party.providerType(), party.legalPerson(), party.identifier(),
                party.policy(), party.postalAddress(), party.email(), party.phone(), party.infoUri(), party.x5c(),
                party.supervisoryAuthority(), party.registryUri(), partyState.equals("revoked") ? "2026-11-27" : null))
            .withAccessCertificates(List.of(activeCertificate(CertificateType.ACCESS)))
            .withIssuerCertificates(List.of(activeCertificate(CertificateType.ISSUER)));
        enqueueLookup();

        var result = mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(administrator)))
            .andExpect(status().isOk());
        for (var certificateType : CertificateType.values()) {
            String orderLink = "href=\"/csr/" + certificateType.pathSegment() + "/" + relyingPartyResource.id() + "\"";
            var certificate = certificate(certificateType);
            String downloadPath = "/get-certificate/" + relyingPartyResource.id()
                + (certificateType == CertificateType.ISSUER ? "/issuer" : "") + "/" + certificate.id();
            result.andExpectAll(
                content().string(orderingAllowed ? containsString(orderLink) : not(containsString(orderLink))),
                content().string(containsString("href=\"" + downloadPath + "\"")),
                content().string(containsString("action=\"/revoke-certificate/" + relyingPartyResource.id()
                    + "/" + certificateType.pathSegment() + "/" + certificate.id() + "\"")));
        }
    }

    @ParameterizedTest
    @EnumSource(CertificateType.class)
    @DisplayName("Should submit an access or issuer certificate revocation for the owning organization")
    void shouldSubmitCertificateRevocationForOwningOrganization(CertificateType certificateType) throws Exception {
        enqueueLookup();
        var certificate = activeCertificate(certificateType);
        String certificatePath = "/v2/instances/" + relyingPartyResource.id() + "/certificates/"
            + certificateType.pathSegment() + "/" + certificate.id();
        expectedRequests.add("PATCH " + certificatePath + "/revoke");
        server.enqueue(new MockResponse().setResponseCode(204));

        mockMvc.perform(post("/revoke-certificate/" + relyingPartyResource.id() + "/" + certificateType.pathSegment() + "/" + certificate.id())
                .with(csrf())
                .with(login(false)))
            .andExpect(status().is3xxRedirection());
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET /details/{id}", "GET /csr/access/{id}",
        "GET /csr/issuer/{id}", "GET /get-certificate/{id}/{cert}",
        "GET /get-certificate/{id}/issuer/{cert}", "POST /csr/access/{id}",
        "POST /csr/issuer/{id}", "POST /revoke-certificate/{id}/access/{cert}",
        "POST /revoke-certificate/{id}/issuer/{cert}", "POST /relying-party/revoke/{partyId}"})
    @DisplayName("Should prevent another organization from viewing or editing the registration, ordering or downloading certificates, or submitting revocations")
    void shouldPreventOtherOrganizationsFromAccessingOrChangingRegistration(String operation) throws Exception {
        if (operation.contains("{partyId}")) {
            enqueueRelyingParty("Original alias");
        } else {
            enqueueLookup();
        }
        String path = operation.substring(operation.indexOf(' ') + 1)
            .replace("{id}", relyingPartyResource.id().toString())
            .replace("{partyId}", relyingPartyId.toString())
            .replace("{cert}", certificate(CertificateType.ACCESS).id().toString());
        var request = operation.startsWith("GET") ? get(path) : post(path).with(csrf());

        mockMvc.perform(request.with(SecurityTestUtils.oidcLoginForOrgno("987654325")))
            .andExpectAll(status().isNotFound(), view().name("error/404"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Should let an authorized user revoke the owning party")
    void shouldLetAnAuthorizedUserRevokeTheOwningParty(boolean administrator) throws Exception {
        enqueueRelyingParty("Original alias");
        enqueue("GET", "/v2/services?partyId=" + relyingPartyId + "&includeInactive=true&page=0&pageSize=100",
            new PagedResponse<>(List.of(), new PagedResponse.PageMetadata(100, 0, 0, 0)));
        String activePartyHtml = mockMvc.perform(get(partyOverviewPath()).with(login(administrator)))
            .andExpectAll(status().isOk(),
                content().string(containsString("Revoker brukarstad")),
                content().string(containsString("Registreringsstatus")),
                content().string(containsString("Alle tenestene til brukarstaden blir revokerte.")),
                content().string(containsString("confirm_revocation-")))
            .andReturn().getResponse().getContentAsString();
        assertRegistrationStatusBadgeIsInTitle(activePartyHtml, "success", "Aktiv");
        assertFalse(activePartyHtml.contains(
            "Revokasjon av brukarstaden revokerer også alle tenestene og instansane"));

        enqueueRelyingParty("Original alias");
        expectedRequests.add("PATCH /v2/relying-parties/" + relyingPartyId + "/revoke");
        server.enqueue(new MockResponse().setResponseCode(204));
        var revocation = mockMvc.perform(post("/relying-party/revoke/" + relyingPartyId)
                .with(login(administrator)).with(csrf()))
            .andExpectAll(status().is3xxRedirection(),
                redirectedUrlPattern(partyOverviewPath() + "?returnUrl=*"),
                flash().attribute("revocationSuccess",
                    "Brukarstaden er revokert saman med alle tilhøyrande tenester og instansar."))
            .andReturn();

        var party = relyingPartyResource.relyingParty();
        relyingPartyResource = relyingPartyResource.withRelyingParty(new RelyingPartyResource.RelyingPartyDetails(
            party.tradeName(), party.country(), party.providerType(), party.legalPerson(), party.identifier(),
            party.policy(), party.postalAddress(), party.email(), party.phone(), party.infoUri(), party.x5c(),
            party.supervisoryAuthority(), party.registryUri(), "2026-11-27")).withActive(false);
        enqueueRelyingParty("Original alias");
        enqueue("GET", "/v2/services?partyId=" + relyingPartyId + "&includeInactive=true&page=0&pageSize=100",
            new PagedResponse<>(List.of(), new PagedResponse.PageMetadata(100, 0, 0, 0)));
        String revokedPartyHtml = mockMvc.perform(get(URI.create(revocation.getResponse().getRedirectedUrl()))
                .flashAttrs(revocation.getFlashMap()).with(login(administrator)))
            .andExpectAll(status().isOk(),
                content().string(containsString(
                    "Brukarstaden er revokert saman med alle tilhøyrande tenester og instansar.")),
                content().string(not(containsString("Brukarstaden er revokert."))),
                content().string(not(containsString("Revoker brukarstad"))),
                content().string(not(containsString("Rediger brukarstaden"))),
                content().string(not(containsString(
                    "class=\"ds-tag fit-width\" data-color=\"danger\">Revokert</span>"))))
            .andReturn().getResponse().getContentAsString();
        assertFeedbackMessageIsBelowTitle(revokedPartyHtml);
        assertRegistrationStatusBadgeIsInTitle(revokedPartyHtml, "danger", "Revokert");
        enqueueRelyingParty("Original alias");
        enqueue("GET", "/v2/services?partyId=" + relyingPartyId + "&includeInactive=true&page=0&pageSize=100",
            new PagedResponse<>(List.of(), new PagedResponse.PageMetadata(100, 0, 0, 0)));
        String reloadedPartyHtml = mockMvc.perform(get(URI.create(revocation.getResponse().getRedirectedUrl()))
                .with(login(administrator)))
            .andExpectAll(status().isOk(), content().string(containsString("Brukarstaden er revokert.")),
                content().string(not(containsString("Revoker brukarstad"))))
            .andReturn().getResponse().getContentAsString();
        assertFeedbackMessageIsBelowTitle(reloadedPartyHtml);
        assertRegistrationStatusBadgeIsInTitle(reloadedPartyHtml, "danger", "Revokert");
        if (administrator) {
            enqueueLookup();
            mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(true))).andExpectAll(
                content().string(containsString("Instansen er revokert.")),
                content().string(not(containsString("Revoker instans"))));
        }
    }

    @Test
    @DisplayName("Should reject party revocation without CSRF protection")
    void shouldRejectPartyRevocationWithoutCsrfProtection() throws Exception {
        mockMvc.perform(post("/relying-party/revoke/" + relyingPartyId).with(login(false)))
            .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({
        "ACTIVE, success, Aktiv",
        "SUSPENDED, warning, Suspendert",
        "REVOKED, danger, Revokert"
    })
    @DisplayName("Should show each service status in the party overview")
    void shouldShowEachServiceStatusInThePartyOverview(
        ServiceStatus serviceStatus, String color, String label
    ) throws Exception {
        enqueueRelyingParty("Original alias");
        var service = new V2RegisterClient.ServiceSummary(
            relyingPartyServiceId, relyingPartyId, "Service name", null, null, List.of(),
            serviceStatus == ServiceStatus.ACTIVE, List.of(relyingPartyResource.id()), null, null,
            List.of(), List.of(), List.of(), false, List.of(), List.of(), serviceStatus);
        enqueue("GET", "/v2/services?partyId=" + relyingPartyId + "&includeInactive=true&page=0&pageSize=100",
            new PagedResponse<>(List.of(service), new PagedResponse.PageMetadata(100, 0, 1, 1)));

        String html = mockMvc.perform(get(partyOverviewPath()).with(login(true)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertTrue(Pattern.compile("<span\\s+class=\"ds-tag\"\\s+data-color=\"" + color + "\">" + label + "</span>")
            .matcher(html).find());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Should let an authorized user revoke a service")
    void shouldLetAnAuthorizedUserRevokeAService(boolean administrator) throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueService();
        expectedRequests.add("PATCH /v2/services/" + relyingPartyServiceId + "/revoke");
        server.enqueue(new MockResponse().setResponseCode(204));

        var revocation = mockMvc.perform(post(serviceDetailsPath() + "/revoke")
                .with(login(administrator)).with(csrf()))
            .andExpectAll(status().is3xxRedirection(),
                redirectedUrlPattern(serviceDetailsPath() + "?returnUrl=*"),
                flash().attribute("revocationSuccess",
                    "Tenesta er revokert saman med alle tilhøyrande instansar."))
            .andReturn();

        enqueueRelyingParty("Original alias");
        relyingPartyResource = relyingPartyResource.withActive(false).withRelyingPartyService(
            new RelyingPartyResource.RelyingPartyServiceDetails(null, List.of(), null, null, null,
                List.of(), List.of(), false, List.of(), List.of(), false, ServiceStatus.REVOKED));
        enqueueService();
        enqueueCredentialIssuerUrlRoleCatalog();
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/credential-issuer-urls", List.of());
        enqueueServiceInstances(relyingPartyResource.id());
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/intended-uses", List.of());
        String revokedServiceHtml = mockMvc.perform(get(URI.create(revocation.getResponse().getRedirectedUrl()))
                .flashAttrs(revocation.getFlashMap()).with(login(administrator)))
            .andExpectAll(status().isOk(),
                content().string(containsString(">Revokert</span>")),
                content().string(containsString("Tenesta er revokert saman med alle tilhøyrande instansar.")),
                content().string(not(containsString("Tenesta er revokert."))),
                content().string(not(containsString(">Revoker teneste</button>"))))
            .andReturn().getResponse().getContentAsString();
        assertFeedbackMessageIsBelowTitle(revokedServiceHtml);

        enqueueRelyingParty("Original alias");
        enqueueService();
        enqueueCredentialIssuerUrlRoleCatalog();
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/credential-issuer-urls", List.of());
        enqueueServiceInstances(relyingPartyResource.id());
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/intended-uses", List.of());
        String reloadedServiceHtml = mockMvc.perform(get(serviceDetailsPath()).with(login(administrator)))
            .andExpectAll(status().isOk(),
                content().string(containsString("Tenesta er revokert.")),
                content().string(containsString(">Revokert</span>")))
            .andReturn().getResponse().getContentAsString();
        assertFeedbackMessageIsBelowTitle(reloadedServiceHtml);
    }

    @Test
    @DisplayName("Should reject service revocation for another organization")
    void shouldRejectServiceRevocationForAnotherOrganization() throws Exception {
        enqueueRelyingParty("Original alias");

        mockMvc.perform(post(serviceDetailsPath() + "/revoke")
                .with(SecurityTestUtils.oidcLoginForOrgno("987654325")).with(csrf()))
            .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Should reject service revocation when the service belongs to another party")
    void shouldRejectServiceRevocationWhenTheServiceBelongsToAnotherParty() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueue("GET", "/v2/services/" + relyingPartyServiceId, new V2RegisterClient.ServiceSummary(
            relyingPartyServiceId, UUID.randomUUID(), "Other service", null, null, List.of(), true, List.of(),
            null, null, List.of(), List.of(), List.of(), false, List.of(), List.of(), ServiceStatus.ACTIVE));

        mockMvc.perform(post(serviceDetailsPath() + "/revoke").with(login(false)).with(csrf()))
            .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Should reject service revocation without CSRF protection")
    void shouldRejectServiceRevocationWithoutCsrfProtection() throws Exception {
        mockMvc.perform(post(serviceDetailsPath() + "/revoke").with(login(false)))
            .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({
        "true, true, true, true, danger, Revokert",
        "true, false, true, true, danger, Revokert",
        "false, true, true, true, danger, Revokert",
        "false, false, true, true, danger, Revokert",
        "true, true, true, false, success, Aktiv",
        "true, false, true, false, danger, Revokert",
        "false, true, true, false, success, Aktiv",
        "false, false, true, false, danger, Revokert",
        "true, true, false, false, success, Aktiv",
        "false, false, false, false, danger, Revokert"
    })
    @DisplayName("Should show the party revocation or instance status in the details badge")
    void shouldShowThePartyRevocationOrInstanceStatusInTheDetailsBadge(
        boolean administrator, boolean active, boolean partyPresent, boolean revoked, String color, String label
    ) throws Exception {
        var party = relyingPartyResource.relyingParty();
        relyingPartyResource = relyingPartyResource.withActive(active)
            .withRelyingParty(partyPresent ? new RelyingPartyResource.RelyingPartyDetails(
                party.tradeName(), party.country(), party.providerType(), party.legalPerson(), party.identifier(),
                party.policy(), party.postalAddress(), party.email(), party.phone(), party.infoUri(), party.x5c(),
                party.supervisoryAuthority(), party.registryUri(), revoked ? "2026-11-27" : null) : null);
        enqueueLookup();

        String html = mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(administrator)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(Pattern.compile("<div class=\"registration-title\">(?:(?!</div>).)*?<span\\s+class=\"ds-tag\"\\s+data-color=\""
                + color + "\">" + label + "</span>", Pattern.DOTALL)
            .matcher(html).find(), "Expected the details badge to show " + label + " in " + color);
    }

    @Test
    @DisplayName("Should revoke an instance and show the new status")
    void shouldRevokeAnInstanceAndShowTheNewStatus() throws Exception {
        enqueueLookup();
        String activeInstanceHtml = mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(true)))
            .andExpectAll(status().isOk(), content().string(allOf(
                containsString(">Aktiv</span>"),
                containsString("Registreringsstatus</h2>"),
                containsString("Access- og issuer-sertifikata til instansen blir revokerte."),
                containsString(">Revoker instans</button>"))))
            .andReturn().getResponse().getContentAsString();
        assertFalse(activeInstanceHtml.contains(
            "Revokasjon av instansen revokerer også access- og issuer-sertifikata."));

        enqueueLookup();
        expectedRequests.add("PATCH /v2/instances/" + relyingPartyResource.id() + "/revoke");
        server.enqueue(new MockResponse().setResponseCode(204));
        var revocation = mockMvc.perform(post("/admin/status/" + relyingPartyResource.id() + "/revoke")
                .with(login(true)).with(csrf()))
            .andExpectAll(status().is3xxRedirection(),
                redirectedUrl("/details/" + relyingPartyResource.id() + "?returnUrl=%2Fsearch"),
                flash().attribute("revocationSuccess", "Instansen er revokert."))
            .andReturn();

        relyingPartyResource = relyingPartyResource.withActive(false);
        enqueueLookup();
        String revokedInstanceHtml = mockMvc.perform(get("/details/" + relyingPartyResource.id())
                .flashAttrs(revocation.getFlashMap()).with(login(true)))
            .andExpectAll(status().isOk(), content().string(allOf(
                containsString(">Revokert</span>"),
                containsString("Instansen er revokert."),
                containsString("role=\"status\""),
                not(matchesPattern(
                    "(?s).*<p(?=[^>]*class=\"ds-alert\")(?=[^>]*data-color=\"danger\")(?=[^>]*role=\"status\")[^>]*>.*")),
                not(containsString("Denne instansen har eigne roller og sertifikat.")),
                not(containsString("Revokasjon av instansen revokerer også")),
                not(containsString(">Revoker instans</button>")))))
            .andReturn().getResponse().getContentAsString();
        assertFeedbackMessageIsBelowTitle(revokedInstanceHtml);

        enqueueLookup();
        String reloadedInstanceHtml = mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(true)))
            .andExpectAll(status().isOk(),
                content().string(containsString("Instansen er revokert.")),
                content().string(containsString(">Revokert</span>")),
                content().string(matchesPattern(
                    "(?s).*<p(?=[^>]*class=\"ds-alert\")(?=[^>]*data-color=\"danger\")(?=[^>]*role=\"status\")[^>]*>.*")))
            .andReturn().getResponse().getContentAsString();
        assertFeedbackMessageIsBelowTitle(reloadedInstanceHtml);
    }

    @Test
    @DisplayName("Should not offer activation when an instance is revoked")
    void shouldNotOfferActivationWhenAnInstanceIsRevoked() throws Exception {
        relyingPartyResource = relyingPartyResource.withActive(false).withRelyingPartyService(
            new RelyingPartyResource.RelyingPartyServiceDetails(null, List.of(), null, null, null, List.of(), List.of(),
                false, List.of(), List.of(), false, ServiceStatus.SUSPENDED));
        enqueueLookup();
        mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(true)))
            .andExpectAll(status().isOk(), content().string(allOf(
                containsString("Instansen er revokert."),
                not(containsString("Aktiver registrering")))));
    }

    @Test
    @DisplayName("Should not offer instance editing under a revoked service")
    void shouldNotOfferInstanceEditingUnderARevokedService() throws Exception {
        relyingPartyResource = relyingPartyResource.withRelyingPartyService(
            new RelyingPartyResource.RelyingPartyServiceDetails(null, List.of(), null, null, null, List.of(), List.of(),
                false, List.of(), List.of(), false, ServiceStatus.REVOKED));
        enqueueLookup();

        mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(false)))
            .andExpectAll(status().isOk(), content().string(allOf(
                not(containsString("/roles/edit/")), not(containsString("/eaas/edit/")))));
    }

    @Test
    @DisplayName("Should show suspended status without a status message")
    void shouldShowSuspendedStatusWithoutAStatusMessage() throws Exception {
        relyingPartyResource = relyingPartyResource.withRelyingPartyService(
            new RelyingPartyResource.RelyingPartyServiceDetails(null, List.of(), null, null, null, List.of(), List.of(),
                false, List.of(), List.of(), false, ServiceStatus.SUSPENDED));
        enqueueLookup();

        String html = mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(true)))
            .andExpectAll(status().isOk(), content().string(allOf(
                containsString(">Suspendert</span>"),
                containsString("Registreringsstatus"),
                not(containsString("Instansen er suspendert.")),
                containsString(">Revoker instans</button>"),
                not(containsString("Legg til nytt access-sertifikat")),
                not(containsString("Legg til nytt issuer-sertifikat")))))
            .andReturn().getResponse().getContentAsString();
    }

    @Test
    @DisplayName("Should submit another revocation request for a revoked instance")
    void shouldSubmitAnotherRevocationRequestForARevokedInstance() throws Exception {
        relyingPartyResource = relyingPartyResource.withActive(false);
        enqueueLookup();
        expectedRequests.add("PATCH /v2/instances/" + relyingPartyResource.id() + "/revoke");
        server.enqueue(new MockResponse().setResponseCode(204));
        mockMvc.perform(post("/admin/status/" + relyingPartyResource.id() + "/revoke").with(login(true)).with(csrf()))
            .andExpectAll(status().is3xxRedirection(), redirectedUrl("/details/" + relyingPartyResource.id() + "?returnUrl=%2Fsearch"));
    }

    @Test
    @DisplayName("Should reject instance revocation without administrator access")
    void shouldRejectInstanceRevocationWithoutAdministratorAccess() throws Exception {
        mockMvc.perform(post("/admin/status/" + relyingPartyResource.id() + "/revoke").with(login(false)).with(csrf()))
            .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Should show backend errors rather than confirm a failed status change")
    void shouldShowBackendErrorsRatherThanConfirmFailedStatusChange() throws Exception {
        enqueueLookup();
        expectedRequests.add("PATCH /v2/instances/" + relyingPartyResource.id() + "/revoke");
        server.enqueue(new MockResponse().setResponseCode(500).setHeader("Content-Type", "application/json")
            .setBody("{\"error\":\"service_unavailable\",\"error_description\":\"Register service unavailable\"}"));

        mockMvc.perform(post("/admin/status/" + relyingPartyResource.id() + "/revoke").with(login(true)).with(csrf()))
            .andExpectAll(status().isInternalServerError(), view().name("error/5xx"),
                flash().attributeCount(0),
                content().string(containsString("Nokre sertifikat kan vere revokerte")));
    }

    private void assertFeedbackMessageIsBelowTitle(String html) {
        int titleEnd = html.indexOf("</h1>");
        int statusMessage = html.indexOf("class=\"ds-alert\"");
        int pageContent = html.indexOf("class=\"overview-cards\"");

        if (pageContent < 0) {
            pageContent = html.indexOf("class=\"overview-section\"");
        }

        assertTrue(titleEnd >= 0 && statusMessage > titleEnd && pageContent > statusMessage,
            "Feedback message must appear below the page title and before the page content");
    }

    private void assertRegistrationStatusBadgeIsInTitle(String html, String color, String label) {
        assertTrue(Pattern.compile("<div class=\"registration-title\">(?:(?!</div>).)*?<span\\s+class=\"ds-tag\"\\s+data-color=\""
                + color + "\">" + label + "</span>", Pattern.DOTALL)
            .matcher(html).find(), "Expected the title badge to show " + label + " in " + color);
    }

    private URI navigationLink(String html, String path, String parameter) {
        var links = Pattern.compile("href=\"(" + Pattern.quote(path) + "\\?[^\"]*)\"").matcher(html);
        while (links.find()) {
            String link = HtmlUtils.htmlUnescape(links.group(1));
            if (link.contains(parameter)) {
                return URI.create(link);
            }
        }
        throw new AssertionError("Missing " + path + " link with " + parameter);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Should save trade name and country and keep lists with several values unchanged")
    void shouldSaveTradeNameAndCountryAndKeepListsWithSeveralValuesUnchanged(boolean administrator) throws Exception {
        relyingPartyResource = relyingPartyResource.withActive(false);
        enqueueRelyingParty("Original alias");
        enqueueEmptyServices();
        String html = mockMvc.perform(get(partyOverviewPath()).with(login(administrator)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        URI editLink = navigationLink(html, "/relying-party/edit/" + relyingPartyId, "returnUrl=");
        enqueueRelyingParty("Original alias");
        mockMvc.perform(get(editLink).with(login(administrator)))
            .andExpectAll(status().isOk(), view().name("relying_party_information_form_view"),
                content().string(allOf(containsString("Original alias"), containsString("Legal name"),
                    containsString("alle tenestene"), containsString("Postboks 1"), containsString("0100 Oslo"),
                    not(containsString("name=\"postalAddress\"")), containsString("name=\"email\""),
                    containsString("post@example.test"), not(containsString("name=\"legalName\"")),
                    not(containsString("name=\"isPSB\"")))));
        enqueueRelyingParty("Original alias");
        expectedRelyingPartyAlias = """
            {"tradeName":"Digdir","country":"SE","postalAddress":null,"email":[],
             "phone":["+4711111111"],"infoURI":["https://digdir.no"]}
            """;
        enqueue("PATCH", "/v2/relying-parties/" + relyingPartyId, "{}");
        String redirect = mockMvc.perform(post(editLink).with(login(administrator)).with(csrf())
                .param("tradeName", " Digdir ").param("country", "SE")
                .param("postalAddress", " Postboks 2 ").param("email", "")
                .param("phone", "+4711111111").param("informationUri", "https://digdir.no")
                .param("isPSB", "true").param("legalName", "Changed").param("orgno", "987654321"))
            .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();
        assertTrue(redirect.startsWith(partyOverviewPath() + "?returnUrl="));
        relyingPartyResource = relyingPartyResource.withRelyingParty(
            new RelyingPartyResource.RelyingPartyDetails("Digdir", "SE", "WalletRelyingParty",
                new RelyingPartyResource.LegalPersonDetails(List.of("Legal name"), List.of()),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null, null, null));
        enqueueRelyingParty("Digdir");
        enqueueEmptyServices();
        mockMvc.perform(get(URI.create(redirect)).with(login(administrator)))
            .andExpectAll(status().isOk(), content().string(allOf(
                containsString("Digdir"), containsString("Legal name"))));
    }

    @Test
    @DisplayName("Should keep entered values and show an error when a required field is missing")
    void shouldKeepEnteredValuesAndShowErrorWhenCountryIsMissing() throws Exception {
        enqueueRelyingParty("Original alias");
        mockMvc.perform(post("/relying-party/edit/" + relyingPartyId).with(login(false)).with(csrf())
                .param("tradeName", "New alias").param("country", " "))
            .andExpectAll(status().isOk(), view().name("relying_party_information_form_view"),
                content().string(allOf(containsString("New alias"), containsString("Skriv inn land."),
                    containsString("aria-invalid=\"true\""), containsString("aria-describedby=\"country-error\""),
                    containsString("href=\"#country\""), containsString("autofocus"))));
    }

    @Test
    @DisplayName("Should show a field error when the country code is invalid")
    void shouldShowFieldErrorWhenCountryCodeIsInvalid() throws Exception {
        enqueueRelyingParty("Original alias");
        mockMvc.perform(post("/relying-party/edit/" + relyingPartyId).with(login(false)).with(csrf())
                .param("tradeName", "New alias").param("country", "Noreg"))
            .andExpectAll(status().isOk(), view().name("relying_party_information_form_view"),
                content().string(allOf(containsString("New alias"),
                    containsString("Skriv inn ein landskode med to store bokstavar."),
                    containsString("aria-invalid=\"true\""), containsString("aria-describedby=\"country-error\""))));
    }


    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST"})
    @DisplayName("Should deny editing a relying party that belongs to another organization")
    void shouldDenyEditingRelyingPartyForAnotherOrganization(String method) throws Exception {
        enqueueRelyingParty("Original alias");
        var request = method.equals("GET") ? get("/relying-party/edit/" + relyingPartyId)
            : post("/relying-party/edit/" + relyingPartyId).with(csrf()).param("country", "NO");
        mockMvc.perform(request.with(SecurityTestUtils.oidcLoginForOrgno("987654321")))
            .andExpectAll(status().isNotFound(), view().name("error/404"));
    }


    private static final String QEAA = "https://uri.etsi.org/19475/Entitlement/QEAA_Provider";

    @Test
    @DisplayName("Should offer only service roles and keep the instance selection")
    void shouldOfferOnlyServiceRolesAndKeepInstanceSelection() throws Exception {
        enqueueLookup();
        String html = mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(true)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        URI editLink = navigationLink(html, "/roles/edit/" + relyingPartyResource.id(), "returnUrl=");

        enqueueLookup();
        enqueueRoleCatalog();
        var result = mockMvc.perform(get(editLink).with(login(true)))
            .andExpectAll(status().isOk(), view().name("roles_form_view"))
            .andReturn();
        var form = (InstanceRolesForm) result.getModelAndView().getModel().get("editFormAttr");

        assertEquals(List.of(
            new InstanceRoleOption(QEAA, "Issuer", "https://issuer.test", true),
            new InstanceRoleOption("urn:second", "Second role", "https://second.test", false)),
            result.getModelAndView().getModel().get("roleOptions"));
        assertEquals(List.of(QEAA), form.selectedEntitlements().stream().map(role -> role.getEntitlement()).toList());
    }

    @Test
    @DisplayName("Should save instance roles without URLs or EAA values")
    void shouldSaveInstanceRolesWithoutUrlsOrEaaValues() throws Exception {
        enqueueLookup();
        enqueueRoleCatalog();
        expectedRolesRequest = """
            {"relyingPartyEntitlements":[
               {"entitlement":"%s"},
               {"entitlement":"urn:second"}]}
            """.formatted(QEAA);
        enqueue("PATCH", "/v2/instances/" + relyingPartyResource.id() + "/entitlements", "{}");

        String redirect = mockMvc.perform(post("/roles/edit/" + relyingPartyResource.id()).with(login(true)).with(csrf())
                .param("returnUrl", "/search?searchTerm=abc")
                .param("entitlements[0].entitlement", QEAA)
                .param("entitlements[0].credentialIssuerUrl", "http://stale.test")
                .param("entitlements[1].entitlement", "urn:second")
                .param("entitlements[1].credentialIssuerUrl", " https://second.test ")
                .param("eaas[0].namespace", "eu.europa.ec.eudi.pid").param("eaas[0].intent", "login")
                .param("name", "Changed").param("active", "false"))
            .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();

        assertTrue(redirect.startsWith("/details/" + relyingPartyResource.id() + "?returnUrl="));
        assertTrue(redirect.contains("searchTerm"));
    }

    @Test
    @DisplayName("Should remove a certificate-free legacy role with an HTTP issuer URL")
    void shouldRemoveCertificateFreeLegacyRoleWithHttpIssuerUrl() throws Exception {
        relyingPartyResource = relyingPartyResource
            .withIssuerCertificates(List.of())
            .withRelyingPartyEntitlements(List.of(
                new RelyingPartyEntitlementResource(QEAA, "Issuer", "http://legacy.test")));
        enqueueLookup();
        enqueueRoleCatalog();
        expectedRolesRequest = """
            {"relyingPartyEntitlements":[{"entitlement":"urn:second"}]}
            """;
        enqueue("PATCH", "/v2/instances/" + relyingPartyResource.id() + "/entitlements", "{}");

        mockMvc.perform(post("/roles/edit/" + relyingPartyResource.id()).with(login(true)).with(csrf())
                .param("entitlements[0].credentialIssuerUrl", "http://legacy.test")
                .param("entitlements[1].entitlement", "urn:second")
                .param("entitlements[1].credentialIssuerUrl", "https://second.test"))
            .andExpect(status().is3xxRedirection());
    }

    @Test
    @DisplayName("Should keep self-service roles without URLs or EAA values")
    void shouldKeepSelfServiceRolesWithoutUrlsOrEaaValues() throws Exception {
        enqueueLookup();
        enqueueRoleCatalog();
        String form = mockMvc.perform(get("/roles/edit/" + relyingPartyResource.id()).with(login(false)))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertFalse(form.contains("type=\"checkbox\""), "Self-service must not get role checkboxes");
        assertFalse(form.contains("for=\"role-0\""), "Self-service role names must not label a missing checkbox");
        assertTrue(form.contains("Bare administratoren kan legge til eller fjerne roller"));

        enqueueLookup();
        enqueueRoleCatalog();
        expectedRolesRequest = """
            {"relyingPartyEntitlements":[{"entitlement":"%s"}]}
            """.formatted(QEAA);
        enqueue("PATCH", "/v2/instances/" + relyingPartyResource.id() + "/entitlements", "{}");
        mockMvc.perform(post("/roles/edit/" + relyingPartyResource.id()).with(login(false)).with(csrf())
                .param("entitlements[0].entitlement", QEAA)
                .param("entitlements[0].credentialIssuerUrl", "https://issuer.test")
                .param("eaas[0].namespace", "ns").param("eaas[0].intent", "purpose"))
            .andExpect(status().is3xxRedirection());
    }

    @ParameterizedTest
    @ValueSource(strings = {"removed", "added", "other"})
    @DisplayName("Should deny self-service a changed role set without sending anything to the register")
    void shouldDenySelfServiceChangedRoleSet(String manipulation) throws Exception {
        enqueueLookup();
        enqueueRoleCatalog();
        var request = post("/roles/edit/" + relyingPartyResource.id()).with(login(false)).with(csrf())
            .param("eaas[0].namespace", "ns").param("eaas[0].intent", "purpose");
        switch (manipulation) {
            case "removed" -> { }
            case "added" -> request.param("entitlements[0].entitlement", QEAA)
                .param("entitlements[1].entitlement", "urn:second");
            default -> request.param("entitlements[0].entitlement", "urn:other");
        }
        mockMvc.perform(request).andExpectAll(status().isNotFound(), view().name("error/404"));
    }

    @Test
    @DisplayName("Should reject an EAA namespace containing a double quote")
    void shouldRejectEaaNamespaceWithDoubleQuote() throws Exception {
        enqueueLookup();

        mockMvc.perform(post("/eaas/edit/" + relyingPartyResource.id()).with(login(true)).with(csrf())
                .param("entitlements[0].entitlement", QEAA)
                .param("eaas[0].namespace", "\"onerror").param("eaas[0].intent", "test"))
            .andExpectAll(status().isOk(), view().name("eaas_form_view"),
                model().attributeHasFieldErrors("editFormAttr", "eaas[0].namespace"));
    }

    @Test
    @DisplayName("Should show an error when an administrator saves roles with no role selected")
    void shouldShowErrorWhenAdministratorSavesRolesWithNoRoleSelected() throws Exception {
        enqueueLookup();
        enqueueRoleCatalog();

        mockMvc.perform(post("/roles/edit/" + relyingPartyResource.id()).with(login(true)).with(csrf()))
            .andExpectAll(status().isOk(), view().name("roles_form_view"),
                content().string(containsString("Brukerstedet må ha minst ei rolle")));
    }

    @Test
    @DisplayName("Should show the form with an error and keep input when the register rejects the change")
    void shouldShowFormErrorWhenRegisterRejectsRoles() throws Exception {
        enqueueLookup();
        enqueueRoleCatalog();
        expectedRequests.add("PATCH /v2/instances/" + relyingPartyResource.id() + "/entitlements");
        server.enqueue(new MockResponse().setResponseCode(400).setHeader("Content-Type", "application/json")
            .setBody("{\"error\":\"bad_request\",\"error_description\":\"Cannot remove entitlement with issuer certificates\"}"));
        mockMvc.perform(post("/roles/edit/" + relyingPartyResource.id()).with(login(true)).with(csrf())
                .param("entitlements[1].entitlement", "urn:second")
                .param("entitlements[1].credentialIssuerUrl", "https://second.test"))
            .andExpectAll(status().isOk(), view().name("roles_form_view"),
                content().string(allOf(containsString("Endringen kunne ikke lagres"),
                    containsString("Second role"),
                    containsString("Nokre opplysningar må endrast før du kan lagre"))));
    }

    @Test
    @DisplayName("Should not offer role or EAA editing for a revoked instance")
    void shouldNotOfferRoleOrEaaEditingForARevokedInstance() throws Exception {
        relyingPartyResource = relyingPartyResource.withActive(false);
        enqueueLookup();
        String details = mockMvc.perform(get("/details/" + relyingPartyResource.id()).with(login(false)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(details.contains("/roles/edit/"));
        assertFalse(details.contains("/eaas/edit/"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST"})
    @DisplayName("Should deny editing roles for a registration that belongs to another organization")
    void shouldDenyEditingRolesForAnotherOrganization(String method) throws Exception {
        enqueueLookup();
        var request = method.equals("GET") ? get("/roles/edit/" + relyingPartyResource.id())
            : post("/roles/edit/" + relyingPartyResource.id()).with(csrf());
        mockMvc.perform(request.with(SecurityTestUtils.oidcLoginForOrgno("987654321")))
            .andExpectAll(status().isNotFound(), view().name("error/404"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Should save EAA types without sending submitted roles or issuer URLs")
    void shouldSaveEaaTypesWithoutSendingSubmittedRolesOrIssuerUrls(boolean administrator) throws Exception {
        enqueueLookup();
        expectedEaasRequest = """
            {"relyingPartyEaas":[{"namespace":"eu.europa.ec.eudi.pid","intent":"login"}]}
            """;
        enqueue("PATCH", "/v2/instances/" + relyingPartyResource.id() + "/eaas", "{}");

        mockMvc.perform(post("/eaas/edit/" + relyingPartyResource.id()).with(login(administrator)).with(csrf())
                .param("eaas[0].namespace", " eu.europa.ec.eudi.pid ").param("eaas[0].intent", " login ")
                .param("entitlements[0].entitlement", "urn:other")
                .param("entitlements[0].credentialIssuerUrl", "http://stale.test")
                .param("name", "Changed").param("active", "false"))
            .andExpectAll(status().is3xxRedirection(),
                redirectedUrlPattern("/details/" + relyingPartyResource.id() + "?returnUrl=*"));
    }

    @Test
    @DisplayName("Should remove all EAA types without sending role values")
    void shouldRemoveAllEaaTypesWithoutSendingRoleValues() throws Exception {
        enqueueLookup();
        expectedEaasRequest = "{\"relyingPartyEaas\":[]}";
        enqueue("PATCH", "/v2/instances/" + relyingPartyResource.id() + "/eaas", "{}");

        mockMvc.perform(post("/eaas/edit/" + relyingPartyResource.id()).with(login(false)).with(csrf()))
            .andExpect(status().is3xxRedirection());
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST"})
    @DisplayName("Should deny editing EAA types for another organization")
    void shouldDenyEditingEaaTypesForAnotherOrganization(String method) throws Exception {
        enqueueLookup();
        var request = method.equals("GET") ? get("/eaas/edit/" + relyingPartyResource.id())
            : post("/eaas/edit/" + relyingPartyResource.id()).with(csrf());

        mockMvc.perform(request.with(SecurityTestUtils.oidcLoginForOrgno("987654321")))
            .andExpectAll(status().isNotFound(), view().name("error/404"));
    }

    @Test
    @DisplayName("Should keep EAA input when the register rejects the change")
    void shouldKeepEaaInputWhenRegisterRejectsChange() throws Exception {
        enqueueLookup();
        expectedRequests.add("PATCH /v2/instances/" + relyingPartyResource.id() + "/eaas");
        server.enqueue(new MockResponse().setResponseCode(400).setHeader("Content-Type", "application/json")
            .setBody("{\"error\":\"bad_request\",\"error_description\":\"Invalid EAA\"}"));

        mockMvc.perform(post("/eaas/edit/" + relyingPartyResource.id()).with(login(false)).with(csrf())
                .param("eaas[0].namespace", "ns").param("eaas[0].intent", "purpose"))
            .andExpectAll(status().isOk(), view().name("eaas_form_view"),
                model().attributeHasErrors("editFormAttr"));
    }

    @Test
    @DisplayName("Should save service information from the overview edit link")
    void shouldSaveServiceInformationFromTheOverviewEditLink() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueService();
        enqueueCredentialIssuerUrlRoleCatalog();
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/credential-issuer-urls", List.of());
        enqueueServiceInstances(relyingPartyResource.id());
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/intended-uses", List.of());
        String html = mockMvc.perform(get(serviceDetailsPath()).with(login(false)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        URI editLink = navigationLink(html, serviceEditPath(), "returnUrl=");

        relyingPartyResource = relyingPartyResource.withRelyingPartyService(
            new RelyingPartyResource.RelyingPartyServiceDetails("service-1",
                List.of(new RelyingPartyResource.MultiLangStringDetails("en", "Service description"),
                    new RelyingPartyResource.MultiLangStringDetails("nb", "Tenesteskildring")),
                "https://example.test/support", null, null, List.of("urn:example:sub"),
                List.of(new RelyingPartyResource.ProvidedAttestationDetails("jwt", "attestation")),
                false, List.of(), List.of(), true, ServiceStatus.ACTIVE));

        enqueueRelyingParty("Original alias");
        enqueueService();
        mockMvc.perform(get(editLink).with(login(false)))
            .andExpectAll(status().isOk(), view().name("service_information_form_view"),
                content().string(allOf(containsString("value=\"Service name\""),
                    containsString("href=\"" + serviceDetailsPath() + "?returnUrl="),
                    containsString("name=\"descriptions[0].lang\" value=\"en\""),
                    matchesPattern("(?s).*<textarea[^>]*name=\"descriptions\\[1].content\"[^>]*>Tenesteskildring</textarea>.*"),
                    containsString("Tenesta er mellomledd"),
                    containsString("Skrivebeskytta"),
                    not(containsString("id=\"subEntitlements\"")),
                    not(containsString("id=\"providesAttestations\"")))));

        enqueueRelyingParty("Original alias");
        enqueueService();
        expectedServiceInformation = """
            {"serviceTradeName":"Changed service","serviceIdentifier":"service-1",
             "srvDescription":[{"lang":"nb","content":"Ny skildring"},{"lang":"en","content":"Service description"}],
             "supportURI":"https://example.test/support","email":null,"phone":null}
            """;
        enqueue("PATCH", "/v2/services/" + relyingPartyServiceId, "{}");
        String redirect = mockMvc.perform(post(serviceEditPath()).with(login(false)).with(csrf())
                .param("returnUrl", "/search?searchTerm=abc")
                .param("serviceTradeName", " Changed service ").param("serviceIdentifier", "service-1")
                .param("descriptions[0].lang", "nb").param("descriptions[0].content", " Ny skildring ")
                .param("descriptions[1].lang", "en").param("descriptions[1].content", "Service description")
                .param("descriptions[2].lang", "").param("descriptions[2].content", "")
                .param("supportUri", "https://example.test/support")
                .param("active", "false").param("relyingPartyServiceId", UUID.randomUUID().toString()))
            .andExpect(status().is3xxRedirection()).andReturn().getResponse().getRedirectedUrl();

        assertTrue(redirect.startsWith(serviceDetailsPath() + "?returnUrl="));
        assertTrue(redirect.contains("searchTerm"));
    }

    @ParameterizedTest
    @EnumSource(ServiceStatus.class)
    @DisplayName("Should offer service editing only when the service is not revoked")
    void shouldOfferServiceEditingOnlyWhenTheServiceIsNotRevoked(ServiceStatus serviceStatus) throws Exception {
        relyingPartyResource = relyingPartyResource.withRelyingPartyService(
            new RelyingPartyResource.RelyingPartyServiceDetails(null, List.of(), null, null, null, List.of(), List.of(),
                false, List.of(), List.of(), serviceStatus == ServiceStatus.ACTIVE, serviceStatus));
        enqueueRelyingParty("Original alias");
        enqueueService();
        enqueueCredentialIssuerUrlRoleCatalog();
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/credential-issuer-urls", List.of());
        enqueueServiceInstances(relyingPartyResource.id());
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/intended-uses", List.of());

        String html = mockMvc.perform(get(serviceDetailsPath()).with(login(false)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertEquals(serviceStatus != ServiceStatus.REVOKED, html.contains("Rediger tenesta"));
        assertEquals(serviceStatus != ServiceStatus.REVOKED, html.contains("Rediger roller og utstedar-URL-ar"));
        String expectedLabel = switch (serviceStatus) {
            case REVOKED -> "Revokert";
            case SUSPENDED -> "Suspendert";
            default -> "Aktiv";
        };
        String expectedColor = switch (serviceStatus) {
            case REVOKED -> "danger";
            case SUSPENDED -> "warning";
            default -> "success";
        };
        assertTrue(Pattern.compile("<span\\s+class=\"ds-tag\"\\s+data-color=\"" + expectedColor + "\">"
                + expectedLabel + "</span>")
            .matcher(html).find());
        assertEquals(serviceStatus != ServiceStatus.REVOKED, html.contains("Registreringsstatus"));
        assertEquals(serviceStatus != ServiceStatus.REVOKED, html.contains(">Revoker teneste</button>"));
        if (serviceStatus == ServiceStatus.REVOKED) {
            assertTrue(html.contains("Tenesta er revokert."));
        } else {
            assertFalse(html.contains("Tenesta er suspendert."));
            assertFalse(html.contains("Revokasjon av tenesta revokerer også instansane"));
        }
        assertEquals(serviceStatus == ServiceStatus.REVOKED, html.contains("class=\"ds-alert\""));
        assertEquals(serviceStatus == ServiceStatus.ACTIVE, html.contains("Legg til føremål"));
    }

    @ParameterizedTest
    @CsvSource({
        "true, ACTIVE, true, success, Aktiv",
        "true, SUSPENDED, false, warning, Suspendert",
        "true, REVOKED, false, danger, Revokert",
        "false, ACTIVE, true, danger, Revokert",
        "false, SUSPENDED, false, danger, Revokert"
    })
    @DisplayName("Should show the effective instance status in the service overview")
    void shouldShowTheEffectiveInstanceStatusInTheServiceOverview(
        boolean instanceActive, ServiceStatus serviceStatus, boolean serviceActive, String color, String label
    ) throws Exception {
        relyingPartyResource = relyingPartyResource.withActive(instanceActive).withRelyingPartyService(
            new RelyingPartyResource.RelyingPartyServiceDetails(null, List.of(), null, null, null,
                List.of(), List.of(), false, List.of(), List.of(), serviceActive, serviceStatus));
        enqueueRelyingParty("Original alias");
        enqueueService();
        enqueueCredentialIssuerUrlRoleCatalog();
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/credential-issuer-urls", List.of());
        enqueueServiceInstances(relyingPartyResource.id());
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/intended-uses", List.of());

        String html = mockMvc.perform(get(serviceDetailsPath()).with(login(false)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        int instanceTableStart = html.indexOf("aria-label=\"Instansar\"");
        int instanceTableEnd = html.indexOf("</table>", instanceTableStart);
        assertTrue(instanceTableStart >= 0);
        assertTrue(instanceTableEnd > instanceTableStart);
        String instanceTable = html.substring(instanceTableStart, instanceTableEnd);
        assertTrue(Pattern.compile("<span\\s+class=\"ds-tag\"\\s+data-color=\"" + color + "\">" + label + "</span>")
            .matcher(instanceTable).find());
    }

    @Test
    @DisplayName("Should reject service descriptions with a missing text or a duplicate language")
    void shouldRejectIncompleteOrDuplicateServiceDescriptions() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueService();
        mockMvc.perform(post(serviceEditPath()).with(login(false)).with(csrf())
                .param("serviceTradeName", "Service").param("supportUri", "https://example.test/support")
                .param("descriptions[0].lang", "nb").param("descriptions[0].content", "")
                .param("descriptions[1].lang", "en").param("descriptions[1].content", "Text"))
            .andExpectAll(status().isOk(), view().name("service_information_form_view"),
                content().string(allOf(containsString("Fyll ut både språk og skildring på kvar linje."),
                    matchesPattern("(?s).*<textarea(?=[^>]*description-content)(?=[^>]*aria-invalid=\"true\")(?=[^>]*aria-describedby=\"descriptions-error\")[^>]*>.*"))));

        enqueueRelyingParty("Original alias");
        enqueueService();
        mockMvc.perform(post(serviceEditPath()).with(login(false)).with(csrf())
                .param("serviceTradeName", "Service").param("supportUri", "https://example.test/support")
                .param("descriptions[0].lang", "nb").param("descriptions[0].content", "A")
                .param("descriptions[1].lang", "NB").param("descriptions[1].content", "B"))
            .andExpectAll(status().isOk(), view().name("service_information_form_view"),
                content().string(allOf(containsString("Kvart språk kan berre ha éi skildring."),
                    matchesPattern("(?s).*<input(?=[^>]*description-lang)(?=[^>]*aria-invalid=\"true\")[^>]*>.*"))));
    }

    @Test
    @DisplayName("Should show errors and keep input when the service has no name or contact details")
    void shouldShowErrorsWhenServiceHasNoNameOrContactDetails() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueService();
        mockMvc.perform(post(serviceEditPath()).with(login(false)).with(csrf())
                .param("serviceTradeName", " ").param("serviceIdentifier", "service-1"))
            .andExpectAll(status().isOk(), view().name("service_information_form_view"),
                content().string(allOf(containsString("Skriv inn tenestenamn."),
                    containsString("Skriv inn tenesteskildring."),
                    containsString("Skriv inn støtteadresse, e-post eller telefon."),
                    containsString("value=\"service-1\""),
                    matchesPattern("(?s).*<input(?=[^>]*id=\"email\")(?=[^>]*aria-invalid=\"true\")[^>]*>.*"),
                    matchesPattern("(?s).*<input(?=[^>]*id=\"phone\")(?=[^>]*aria-invalid=\"true\")[^>]*>.*"),
                    matchesPattern("(?s).*<textarea(?=[^>]*description-content)(?=[^>]*aria-invalid=\"true\")(?=[^>]*aria-describedby=\"descriptions-error\")[^>]*>.*"))));
    }

    @Test
    @DisplayName("Should reject a service name with unsupported characters")
    void shouldRejectServiceNameWithUnsupportedCharacters() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueService();
        mockMvc.perform(post(serviceEditPath()).with(login(false)).with(csrf())
                .param("serviceTradeName", "<script>")
                .param("descriptions[0].lang", "nb").param("descriptions[0].content", "Skildring")
                .param("email", "post@example.test"))
            .andExpectAll(status().isOk(), view().name("service_information_form_view"),
                content().string(containsString("Ugyldig tenestenamn")));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Should show service roles and URLs to owners and administrators for inactive registrations")
    void shouldShowServiceRolesAndUrlsToOwnersAndAdministratorsWhenRegistrationsAreNotActive(boolean administrator) throws Exception {
        relyingPartyResource = relyingPartyResource.withActive(false);
        enqueueRelyingParty("Original alias");
        enqueueServiceConfiguration(administrator, List.of(
            new V2RegisterClient.ServiceCredentialIssuerUrl(QEAA, null),
            new V2RegisterClient.ServiceCredentialIssuerUrl(RETAINED_ROLE, "https://issuer.test/Case+Path")));

        var result = mockMvc.perform(get(serviceCredentialIssuerUrlsPath())
                .with(login(administrator)))
            .andExpectAll(status().isOk(), view().name("service_credential_issuer_urls_form_view"))
            .andReturn();
        var html = result.getResponse().getContentAsString();
        var form = (ServiceCredentialIssuerUrlsForm) result.getModelAndView().getModel()
            .get("credentialIssuerUrlsForm");
        assertTrue(html.contains("<div class=\"ds-alert\" data-color=\"info\">"));
        assertTrue(html.contains("Utstedar-URL-en gjeld alle instansar av tenesta med same rolle."));
        assertTrue(form.getCredentialIssuerUrls().stream()
            .anyMatch(role -> role.getEntitlement().equals(QEAA) && role.isServiceRole()));
        assertTrue(form.getCredentialIssuerUrls().stream()
            .anyMatch(role -> role.getEntitlement().equals(RETAINED_ROLE)
                && role.getCredentialIssuerUrl().equals("https://issuer.test/Case+Path")));
    }

    @Test
    @DisplayName("Should add a service role and its URL in one save")
    void shouldAddServiceRoleAndItsUrlTogether() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueServiceConfiguration(true, List.of(
            new V2RegisterClient.ServiceCredentialIssuerUrl(QEAA, "https://issuer.test")));
        expectedCredentialIssuerUrls = """
            {"entitlements":["%s","urn:second"],
             "credentialIssuerUrls":[{"entitlement":"urn:second","credentialIssuerUrl":"https://second.test"}]}
            """.formatted(QEAA);
        enqueue("PATCH", "/v2/services/" + relyingPartyServiceId + "/entitlements", "{}");

        mockMvc.perform(post(serviceCredentialIssuerUrlsPath())
                .with(login(true)).with(csrf())
                .param("credentialIssuerUrls[0].entitlement", QEAA)
                .param("credentialIssuerUrls[0].selected", "true")
                .param("credentialIssuerUrls[0].credentialIssuerUrl", "https://issuer.test")
                .param("credentialIssuerUrls[1].entitlement", "urn:second")
                .param("credentialIssuerUrls[1].selected", "true")
                .param("credentialIssuerUrls[1].credentialIssuerUrl", "https://second.test")
                .param("returnUrl", "/search?searchTerm=abc"))
            .andExpectAll(status().is3xxRedirection(), redirectedUrlPattern(serviceDetailsPath() + "?returnUrl=*"));
    }

    @Test
    @DisplayName("Should let organization users change service URLs without changing service roles")
    void shouldLetOrganizationUsersChangeServiceUrlsWithoutChangingRoles() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueServiceConfiguration(false, List.of(
            new V2RegisterClient.ServiceCredentialIssuerUrl(QEAA, "https://issuer.test")));
        expectedCredentialIssuerUrls = """
            [{"entitlement":"%s","credentialIssuerUrl":"https://issuer.test/NewPath"}]
            """.formatted(QEAA);
        enqueue("PATCH", "/v2/services/" + relyingPartyServiceId + "/credential-issuer-urls", "[]");

        mockMvc.perform(post(serviceCredentialIssuerUrlsPath())
                .with(login(false)).with(csrf())
                .param("credentialIssuerUrls[0].entitlement", QEAA)
                .param("credentialIssuerUrls[0].selected", "true")
                .param("credentialIssuerUrls[0].credentialIssuerUrl", "https://issuer.test/NewPath"))
            .andExpect(status().is3xxRedirection());
    }

    @Test
    @DisplayName("Should deny organization users a change to the service role set")
    void shouldDenyOrganizationUsersAChangeToTheServiceRoleSet() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueServiceConfiguration(false, List.of(
            new V2RegisterClient.ServiceCredentialIssuerUrl(QEAA, "https://issuer.test")));

        mockMvc.perform(post(serviceCredentialIssuerUrlsPath())
                .with(login(false)).with(csrf())
                .param("credentialIssuerUrls[0].entitlement", QEAA)
                .param("credentialIssuerUrls[0].credentialIssuerUrl", "https://issuer.test"))
            .andExpectAll(status().isNotFound(), view().name("error/404"));
    }

    @Test
    @DisplayName("Should skip saving service roles and URLs when no value changes")
    void shouldSkipSavingServiceRolesAndUrlsWhenNoValueChanges() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueServiceConfiguration(false, List.of(
            new V2RegisterClient.ServiceCredentialIssuerUrl(QEAA, "https://issuer.test"),
            new V2RegisterClient.ServiceCredentialIssuerUrl("urn:second", "https://second.test")));

        mockMvc.perform(post(serviceCredentialIssuerUrlsPath()).with(login(false)).with(csrf())
                .param("credentialIssuerUrls[0].entitlement", QEAA)
                .param("credentialIssuerUrls[0].selected", "true")
                .param("credentialIssuerUrls[0].credentialIssuerUrl", "https://issuer.test")
                .param("credentialIssuerUrls[1].entitlement", "urn:second")
                .param("credentialIssuerUrls[1].selected", "true")
                .param("credentialIssuerUrls[1].credentialIssuerUrl", "https://second.test"))
            .andExpect(status().is3xxRedirection());
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://issuer.test", "https:/missing-host", "HTTPS://issuer.test", " https://issuer.test "})
    @DisplayName("Should reject all service URL changes when one URL is invalid")
    void shouldRejectAllServiceUrlChangesWhenOneUrlIsInvalid(String url) throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueServiceConfiguration(false, List.of(
            new V2RegisterClient.ServiceCredentialIssuerUrl(QEAA, "https://issuer.test"),
            new V2RegisterClient.ServiceCredentialIssuerUrl("urn:second", "https://second.test")));

        var result = mockMvc.perform(post(serviceCredentialIssuerUrlsPath())
                .with(login(false)).with(csrf())
                .param("credentialIssuerUrls[0].entitlement", QEAA)
                .param("credentialIssuerUrls[0].selected", "true")
                .param("credentialIssuerUrls[0].credentialIssuerUrl", "https://issuer.test/NewPath")
                .param("credentialIssuerUrls[1].entitlement", "urn:second")
                .param("credentialIssuerUrls[1].selected", "true")
                .param("credentialIssuerUrls[1].credentialIssuerUrl", url))
            .andExpectAll(status().isOk(), model().attributeHasFieldErrors("credentialIssuerUrlsForm", "credentialIssuerUrls[1].credentialIssuerUrl"))
            .andReturn();
        var form = (ServiceCredentialIssuerUrlsForm) result.getModelAndView().getModel().get("credentialIssuerUrlsForm");

        assertEquals("https://issuer.test/NewPath", form.getCredentialIssuerUrls().get(0).getCredentialIssuerUrl());
        assertEquals("urn:second", form.getCredentialIssuerUrls().get(1).getEntitlement());
        assertEquals(url, form.getCredentialIssuerUrls().get(1).getCredentialIssuerUrl());
        assertEquals("https://second.test", form.getCredentialIssuerUrls().get(1).getOriginalCredentialIssuerUrl());
    }

    @Test
    @DisplayName("Should keep the submitted roles and URLs when the register rejects the save")
    void shouldKeepSubmittedRolesAndUrlsWhenRegisterRejectsSave() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueServiceConfiguration(true, List.of(
            new V2RegisterClient.ServiceCredentialIssuerUrl(QEAA, "https://issuer.test"),
            new V2RegisterClient.ServiceCredentialIssuerUrl("urn:second", "https://second.test")));
        expectedRequests.add("PATCH /v2/services/" + relyingPartyServiceId + "/entitlements");
        server.enqueue(new MockResponse().setResponseCode(400).setHeader("Content-Type", "application/json")
            .setBody("{\"error\":\"bad_request\",\"error_description\":\"Role is in use\"}"));

        var result = mockMvc.perform(post(serviceCredentialIssuerUrlsPath())
                .with(login(true)).with(csrf())
                .param("credentialIssuerUrls[0].entitlement", QEAA)
                .param("credentialIssuerUrls[0].selected", "true")
                .param("credentialIssuerUrls[0].credentialIssuerUrl", "https://issuer.test/NewPath")
                .param("credentialIssuerUrls[1].entitlement", "urn:second")
                .param("credentialIssuerUrls[1].credentialIssuerUrl", ""))
            .andExpectAll(status().isOk(), model().attributeHasErrors("credentialIssuerUrlsForm"))
            .andReturn();
        var bindingResult = (org.springframework.validation.BindingResult) result.getModelAndView().getModel()
            .get(org.springframework.validation.BindingResult.MODEL_KEY_PREFIX + "credentialIssuerUrlsForm");
        var form = (ServiceCredentialIssuerUrlsForm) bindingResult.getTarget();

        assertEquals(1, bindingResult.getGlobalErrorCount());
        assertEquals("Endringane kunne ikkje lagrast. Kontroller rollene og utstedar-URL-ane, og prøv igjen.",
            bindingResult.getGlobalError().getDefaultMessage());
        assertFalse(bindingResult.hasFieldErrors());
        assertEquals(List.of(QEAA), form.selectedEntitlements());
        assertEquals("https://issuer.test/NewPath", form.getCredentialIssuerUrls().get(0).getCredentialIssuerUrl());
        assertEquals("", form.getCredentialIssuerUrls().get(1).getCredentialIssuerUrl());
    }

    @Test
    @DisplayName("Should reject a submitted service role outside the available options")
    void shouldRejectSubmittedServiceRoleOutsideAvailableOptions() throws Exception {
        enqueueRelyingParty("Original alias");
        enqueueServiceConfiguration(true, List.of(
            new V2RegisterClient.ServiceCredentialIssuerUrl(QEAA, "https://issuer.test")));

        mockMvc.perform(post(serviceCredentialIssuerUrlsPath())
                .with(login(true)).with(csrf())
                .param("credentialIssuerUrls[0].entitlement", QEAA)
                .param("credentialIssuerUrls[0].credentialIssuerUrl", "https://issuer.test/NewPath")
                .param("credentialIssuerUrls[1].entitlement", "urn:unknown")
                .param("credentialIssuerUrls[1].selected", "true")
                .param("credentialIssuerUrls[1].credentialIssuerUrl", "https://issuer.test"))
            .andExpectAll(status().isNotFound(), view().name("error/404"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "POST"})
    @DisplayName("Should prevent service URL access for another organization")
    void shouldPreventServiceUrlAccessForAnotherOrganization(String method) throws Exception {
        enqueueRelyingParty("Original alias");
        var request = method.equals("GET") ? get(serviceCredentialIssuerUrlsPath())
            : post(serviceCredentialIssuerUrlsPath()).with(csrf());

        mockMvc.perform(request.with(SecurityTestUtils.oidcLoginForOrgno("987654321")))
            .andExpectAll(status().isNotFound(), view().name("error/404"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Should save instance roles without changing the role URI")
    void shouldSaveInstanceRolesWithoutChangingRoleUri(boolean administrator) throws Exception {
        relyingPartyResource = relyingPartyResource.withIssuerCertificates(List.of())
            .withRelyingPartyEntitlements(List.of(new RelyingPartyEntitlementResource(RETAINED_ROLE, RETAINED_ROLE, null)));
        enqueueLookup();

        enqueueInstanceRoleOptions(List.of(RETAINED_ROLE), List.of());

        expectedRolesRequest = """
            {"relyingPartyEntitlements":[{"entitlement":"%s"}]}
            """.formatted(RETAINED_ROLE);
        enqueue("PATCH", "/v2/instances/" + relyingPartyResource.id() + "/entitlements", "{}");

        mockMvc.perform(post("/roles/edit/" + relyingPartyResource.id()).with(login(administrator)).with(csrf())
                .param("entitlements[0].entitlement", RETAINED_ROLE))
            .andExpect(status().is3xxRedirection());
    }

    private void enqueueRoleCatalog() {
        enqueueInstanceRoleOptions(List.of(QEAA, "urn:second"), List.of(
            new V2RegisterClient.ServiceCredentialIssuerUrl(QEAA, "https://issuer.test"),
            new V2RegisterClient.ServiceCredentialIssuerUrl("urn:second", "https://second.test")));
    }

    private void enqueueInstanceRoleOptions(
        List<String> serviceEntitlements,
        List<V2RegisterClient.ServiceCredentialIssuerUrl> credentialIssuerUrls
    ) {
        enqueue("GET", "/v2/entitlements?includeInactive=true", new V2RegisterClient.Entitlements(List.of(
            new V2RegisterClient.Entitlement(new UUID(0, 7), QEAA, true, "Issuer"),
            new V2RegisterClient.Entitlement(new UUID(0, 8), "urn:second", true, "Second role"),
            new V2RegisterClient.Entitlement(new UUID(0, 9), "urn:catalog-only", true, "Catalog only"))));
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/credential-issuer-urls", credentialIssuerUrls);
        enqueue("GET", "/v2/services/" + relyingPartyServiceId,
            new V2RegisterClient.ServiceEntitlements(serviceEntitlements));
    }

    private void enqueueRelyingParty(String alias) {
        var relyingParty = relyingPartyResource.relyingParty();
        enqueue("GET", "/v2/relying-parties/" + relyingPartyId, new V2RegisterClient.RelyingParty(
            relyingPartyId, relyingPartyResource.orgno(), alias, relyingParty.country(),
            relyingPartyResource.publicSector(),
            relyingParty.legalPerson(), List.of("Postboks 1", "0100 Oslo"), List.of("post@example.test"),
            relyingParty.phone(), List.of("https://example.test"), relyingParty.providerType(),
            relyingParty.identifier(), relyingParty.policy(), relyingParty.x5c(), relyingParty.supervisoryAuthority(),
            relyingParty.registryUri(), relyingParty.revokedAt()));
    }

    private RequestPostProcessor login(boolean administrator) {
        return administrator ? user("admin").roles("ADMIN") : SecurityTestUtils.oidcLoginForOrgno(relyingPartyResource.orgno());
    }

    private RelyingPartyCertificateResource certificate(CertificateType certificateType) {
        return (certificateType == CertificateType.ISSUER ? relyingPartyResource.issuerCertificates() : relyingPartyResource.accessCertificates()).getFirst();
    }

    private void enqueueServiceConfiguration(
        boolean administrator,
        List<V2RegisterClient.ServiceCredentialIssuerUrl> credentialIssuerUrls
    ) {
        enqueueService(credentialIssuerUrls.stream()
            .map(V2RegisterClient.ServiceCredentialIssuerUrl::entitlement).toList());
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/credential-issuer-urls", credentialIssuerUrls);
        enqueueCredentialIssuerUrlRoleCatalog();
        if (administrator) {
            enqueueActiveRoleCatalog();
        }
    }

    private void enqueueActiveRoleCatalog() {
        enqueue("GET", "/v2/entitlements?includeInactive=false", new V2RegisterClient.Entitlements(List.of(
            new V2RegisterClient.Entitlement(new UUID(0, 7), QEAA, true, "Issuer"),
            new V2RegisterClient.Entitlement(new UUID(0, 8), "urn:second", true, "Second role"))));
    }

    private void enqueueCredentialIssuerUrlRoleCatalog() {
        enqueue("GET", "/v2/entitlements?includeInactive=true", new V2RegisterClient.Entitlements(List.of(
            new V2RegisterClient.Entitlement(new UUID(0, 7), QEAA, true, "Issuer"),
            new V2RegisterClient.Entitlement(new UUID(0, 8), "urn:second", false, "Second role"))));
    }

    private RelyingPartyCertificateResource activeCertificate(CertificateType certificateType) {
        var certificate = certificate(certificateType);
        return new RelyingPartyCertificateResource(certificate.certificate(), certificate.id(), certificate.entitlement(), -1);
    }

    private void enqueueSearchPage(int page, String sort, String serviceName) {
        var entitlements = new V2RegisterClient.Entitlements(List.of(
            new V2RegisterClient.Entitlement(new UUID(0, 7), "urn:first", true, "First role"),
            new V2RegisterClient.Entitlement(new UUID(0, 8), "urn:second", true, "Second role")));
        var service = new V2RegisterClient.ServiceSearchResult(relyingPartyServiceId, relyingPartyId,
            relyingPartyResource.orgno(), relyingPartyResource.orgName(),
            false, serviceName, true, ServiceStatus.ACTIVE,
            List.of(new V2RegisterClient.ServiceCredentialIssuerUrl("urn:first", "https://issuer.test"),
                new V2RegisterClient.ServiceCredentialIssuerUrl("urn:second", null)));
        enqueue("GET", "/v2/services?searchTerm=Test&includeInactive=true&hideSyntheticOrgnos=true&page=" + page + "&pageSize=25&sort=" + sort
                + "&requiredEntitlements=urn%3Afirst&requiredEntitlements=urn%3Asecond",
            new PagedResponse<>(List.of(service), new PagedResponse.PageMetadata(25, page, 26, 2)));
        enqueue("GET", "/v2/entitlements?includeInactive=true", entitlements);
        enqueue("GET", "/v2/entitlements?includeInactive=false", entitlements);
    }

    private void enqueueLookup() {
        enqueue(
            "GET",
            "/v2/registrations/" + relyingPartyResource.id(),
            new V2RegisterClient.RegistrationDetails(
                relyingPartyResource.id(),
                relyingPartyServiceId,
                relyingPartyId,
                relyingPartyResource.orgno(),
                relyingPartyResource.orgName(),
                relyingPartyResource.tradeName(),
                relyingPartyResource.publicSector(),
                relyingPartyResource.relyingPartyEntitlements()
                    .stream()
                    .map(relyingPartyEntitlement -> new V2RegisterClient.RelyingPartyEntitlement(
                        relyingPartyEntitlement.entitlement(),
                        relyingPartyEntitlement.displayName(),
                        relyingPartyEntitlement.credentialIssuerUrl()))
                    .toList(),
                relyingPartyResource.relyingPartyEaas(),
                relyingPartyResource.accessCertificates(),
                relyingPartyResource.issuerCertificates(),
                relyingPartyResource.createdMs(),
                relyingPartyResource.lastUpdatedMs(),
                relyingPartyResource.active(),
                relyingPartyResource.relyingParty(),
                relyingPartyResource.relyingPartyService()));
        enqueue("GET", "/v2/services/" + relyingPartyServiceId + "/intended-uses", List.of());
    }

    private void enqueueEmptyServices() {
        enqueue("GET", "/v2/services?partyId=" + relyingPartyId + "&includeInactive=true&page=0&pageSize=100",
            new PagedResponse<>(List.of(), new PagedResponse.PageMetadata(100, 0, 0, 0)));
    }

    private String partyOverviewPath() {
        return "/relying-parties/" + relyingPartyId;
    }

    private String serviceDetailsPath() {
        return "/relying-parties/" + relyingPartyId + "/services/" + relyingPartyServiceId;
    }

    private String serviceEditPath() {
        return serviceDetailsPath() + "/edit";
    }

    private String serviceCredentialIssuerUrlsPath() {
        return serviceDetailsPath() + "/credential-issuer-urls/edit";
    }

    private void enqueueService() {
        enqueueService(List.of());
    }

    private void enqueueService(List<String> entitlements) {
        var details = relyingPartyResource.relyingPartyService();
        enqueue("GET", "/v2/services/" + relyingPartyServiceId, new V2RegisterClient.ServiceSummary(
            relyingPartyServiceId, relyingPartyId, relyingPartyResource.tradeName(),
            details == null ? null : details.serviceIdentifier(),
            details == null ? null : details.supportUri(),
            details == null ? List.of() : details.srvDescription(),
            details == null || details.active(),
            List.of(relyingPartyResource.id()),
            details == null ? null : details.email(),
            details == null ? null : details.phone(),
            entitlements,
            details == null ? List.of() : details.subEntitlements(),
            details == null ? List.of() : details.providesAttestations(),
            details != null && details.isIntermediary(),
            details == null ? List.of() : details.usesIntermediaries(),
            details == null ? List.of() : details.servedWRPServices(),
            details == null ? ServiceStatus.ACTIVE : details.status()));
    }

    private void enqueueServiceInstances(UUID instanceId) {
        var instance = new V2RegisterClient.InstanceSummary(
            instanceId, relyingPartyServiceId, relyingPartyResource.active(),
            relyingPartyResource.createdMs(), List.of());
        enqueue("GET",
            "/v2/instances?serviceId=" + relyingPartyServiceId + "&includeInactive=true&page=0&pageSize=100",
            new PagedResponse<>(List.of(instance), new PagedResponse.PageMetadata(100, 0, 1, 1)));
    }

    private void enqueue(String method, String path, Object response) {
        expectedRequests.add(method + " " + path);
        server.enqueue(new MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody(response instanceof String json ? json : jsonMapper.writeValueAsString(response)));
    }
}
