package no.idporten.eudiw.rp.register.lookup.service;

import no.idporten.eudiw.rp.register.lookup.exception.LookupServiceException;
import no.idporten.eudiw.rp.register.lookup.service.exception.RelyingPartyNotFoundException;
import no.idporten.eudiw.rp.register.lookup.service.exception.UnauthorizedRequestException;
import no.idporten.eudiw.rp.register.lookup.service.exception.UnrecognizedErrorResponseException;
import no.idporten.eudiw.rp.register.lookup.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.register.lookup.web.form.SearchForm;
import no.idporten.eudiw.rp.register.lookup.web.resource.PagedResponse;
import no.idporten.eudiw.rp.register.lookup.web.resource.RelyingPartyEntitlementResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.ServiceStatus;
import no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse.IntendedUseResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse.MultiLangStringResource;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;

@SpringBootTest
@ActiveProfiles("local-test")
@Import(MockWebServerConfiguration.class)
@DisplayName("When using the lookup service directly")
public class RelyingPartiesServiceTest {

    @Autowired
    private RelyingPartiesService lookupService;

    @Autowired
    private MockWebServer mockWebServer;

    @DisplayName("Should preserve service status and show unknown register values as unknown")
    @ParameterizedTest(name = "Register status {0} is shown as {1}")
    @CsvSource({"active, ACTIVE", "suspended, SUSPENDED", "revoked, REVOKED", "future-status, UNKNOWN", ", UNKNOWN"})
    void shouldPreserveServiceStatusAndShowUnknownRegisterValuesAsUnknown(String status, ServiceStatus expected) {
        var id = UUID.randomUUID();
        var statusJson = status == null ? "null" : "\"" + status + "\"";
        mockWebServer.enqueue(new MockResponse().setResponseCode(200)
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"id": "%s", "orgno": "123456789", "organizationName": "Party",
                 "serviceTradeName": "Service", "partyRevoked": false, "status": %s,
                 "entitlements": [], "createdMs": 1, "lastUpdatedMs": 2}
                """.formatted(id, statusJson)));

        var service = lookupService.get(id);

        assertEquals(expected, service.effectiveStatus());
    }

    @DisplayName("then the ResponseErrorHandler properly handles valid 401 response")
    @Test
    void testErrorResponseExceptionThrownOnValidBadRequestResponse() {

        MockResponse badRequestMockResponse = new MockResponse().setResponseCode(401);
        mockWebServer.enqueue(badRequestMockResponse);

        assertThrowsExactly(UnauthorizedRequestException.class,
                            () -> lookupService.search(
                                ResourceGenerator.generateSearchForm().toResource()));
    }

    @Test
    @DisplayName("Should search services with inactive results, roles and paging while displaying catalog role names")
    void shouldSearchServicesWithInactiveResultsRolesAndPagingWhileDisplayingCatalogRoleNames() throws Exception {
        UUID serviceId = UUID.randomUUID();
        UUID partyId = UUID.randomUUID();
        mockWebServer.enqueue(new MockResponse()
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"content": [{"id": "%s", "partyId": "%s", "orgno": "999888777",
                  "organizationName": "Testorganisasjonen AS", "serviceTradeName": "Testtenesta",
                  "partyRevoked": true, "status": "suspended", "entitlements": ["role-one", "unknown-role"],
                  "createdMs": 1736899200000, "lastUpdatedMs": 1736899200000,
                  "instanceIds": ["%s"], "email": "internal@example.test"}],
                 "page": {"size": 10, "number": 2, "totalElements": 31, "totalPages": 4}}
                """.formatted(serviceId, partyId, UUID.randomUUID())));
        mockWebServer.enqueue(new MockResponse()
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"entitlements": [{"id": "%s", "entitlement": "role-one", "displayName": "Verifier", "active": false}]}
                """.formatted(UUID.randomUUID())));

        var result = lookupService.searchWithEntitlementDisplayNames(SearchForm.empty().toResource()
            .withSearchTerm("register")
            .withHideSyntheticOrgnos(true)
            .withIncludeInactive(true)
            .withRequiredEntitlements(List.of("role-one", "role-two"))
            .withPage(2)
            .withPageSize(10)
            .withOrdering("orgno"));

        var service = result.content().getFirst();
        assertEquals(serviceId, service.id());
        assertEquals(partyId, service.partyId());
        assertEquals(ServiceStatus.REVOKED, service.effectiveStatus());
        assertEquals(List.of(new RelyingPartyEntitlementResource("role-one", "Verifier"),
            new RelyingPartyEntitlementResource("unknown-role", "unknown-role")), service.relyingPartyEntitlements());
        assertEquals(31, result.page().totalElements());
        assertEquals(4, result.page().totalPages());

        var request = takeRequest("/v2/services", "searchTerm", "register");
        assertEquals("GET", request.getMethod());
        assertEquals("true", request.getRequestUrl().queryParameter("includeInactive"));
        assertEquals("true", request.getRequestUrl().queryParameter("hideSyntheticOrgnos"));
        assertEquals(List.of("role-one", "role-two"), request.getRequestUrl().queryParameterValues("requiredEntitlements"));
        assertEquals("2", request.getRequestUrl().queryParameter("page"));
        assertEquals("10", request.getRequestUrl().queryParameter("pageSize"));
        assertEquals("orgno", request.getRequestUrl().queryParameter("sort"));
        assertEquals("true", takeRequest("/v2/entitlements").getRequestUrl().queryParameter("includeInactive"));
    }

    @Test
    @DisplayName("Should count active services without reading instances or role names")
    void shouldCountActiveServicesWithoutReadingInstancesOrRoleNames() throws Exception {
        mockWebServer.enqueue(new MockResponse()
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"content": [], "page": {"size": 1, "number": 0, "totalElements": 42, "totalPages": 42}}
                """));

        assertEquals(42, lookupService.count());

        var request = takeRequest("/v2/services");
        assertEquals("false", request.getRequestUrl().queryParameter("includeInactive"));
        assertEquals("1", request.getRequestUrl().queryParameter("pageSize"));
    }

    @Test
    @DisplayName("Should resolve an old registration link to its service without changing certificate data")
    void shouldResolveAnOldRegistrationLinkToItsServiceWithoutChangingCertificateData() throws Exception {
        UUID instanceId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        mockWebServer.enqueue(new MockResponse()
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"id": "%s", "relyingPartyServiceId": "%s", "accessCertificates": [{"pem": "retained"}],
                 "issuerCertificates": [{"pem": "retained"}], "revokedAt": "2025-03-01"}
                """.formatted(instanceId, serviceId)));

        assertEquals(serviceId, lookupService.getRegistrationServiceId(instanceId));
        assertEquals("GET", takeRequest("/v2/registrations/" + instanceId).getMethod());
    }

    @Test
    @DisplayName("Should show registered role names in service details including revoked roles")
    void shouldShowRegisteredRoleNamesInServiceDetailsIncludingRevokedRoles() throws Exception {
        UUID serviceId = UUID.randomUUID();
        mockWebServer.enqueue(new MockResponse()
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"id": "%s", "partyId": "%s", "orgno": "999888777",
                 "organizationName": "Testorganisasjonen AS", "serviceTradeName": "Testtenesta",
                 "status": "revoked", "partyRevoked": false,
                 "entitlements": ["role-one", "unknown-role"],
                 "createdMs": 1736899200000, "lastUpdatedMs": 1736899200000}
                """.formatted(serviceId, UUID.randomUUID())));
        mockWebServer.enqueue(new MockResponse()
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"entitlements": [{"id": "%s", "entitlement": "role-one", "displayName": "Verifier", "active": false}]}
                """.formatted(UUID.randomUUID())));

        var service = lookupService.get(serviceId);

        assertEquals(ServiceStatus.REVOKED, service.effectiveStatus());
        assertEquals(List.of(new RelyingPartyEntitlementResource("role-one", "Verifier"),
            new RelyingPartyEntitlementResource("unknown-role", "unknown-role")), service.relyingPartyEntitlements());
        assertEquals("true", takeRequest("/v2/entitlements").getRequestUrl().queryParameter("includeInactive"));
    }

    @Test
    @DisplayName("Should report a role catalogue error instead of a missing service")
    void shouldReportARoleCatalogueErrorInsteadOfAMissingService() throws Exception {
        UUID serviceId = UUID.randomUUID();
        mockWebServer.enqueue(new MockResponse()
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"id": "%s", "partyId": "%s", "orgno": "999888777",
                 "organizationName": "Testorganisasjonen AS", "serviceTradeName": "Testtenesta",
                 "status": "active", "partyRevoked": false, "entitlements": ["role-one"],
                 "createdMs": 1736899200000, "lastUpdatedMs": 1736899200000}
                """.formatted(serviceId, UUID.randomUUID())));
        mockWebServer.enqueue(new MockResponse().setResponseCode(404)
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"error": "not_found", "error_description": "Role catalogue is unavailable"}
                """));

        var error = assertThrowsExactly(LookupServiceException.class,
            () -> lookupService.get(serviceId));

        assertEquals("Role catalogue could not be read", error.getMessage());
        assertEquals("Role catalogue is unavailable", error.getCause().getMessage());
        assertEquals("GET", takeRequest("/v2/services/" + serviceId).getMethod());
        assertEquals("GET", takeRequest("/v2/entitlements").getMethod());
    }

    @Test
    @DisplayName("Should report a missing service when the service lookup returns not found")
    void shouldReportAMissingServiceWhenTheServiceLookupReturnsNotFound() throws Exception {
        UUID serviceId = UUID.randomUUID();
        mockWebServer.enqueue(new MockResponse().setResponseCode(404)
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"error": "not_found", "error_description": "Service does not exist"}
                """));

        var error = assertThrowsExactly(RelyingPartyNotFoundException.class,
            () -> lookupService.get(serviceId));

        assertEquals(serviceId.toString(), error.getRequested());
        assertEquals("Service does not exist", error.getErrorDescription());
        assertEquals("GET", takeRequest("/v2/services/" + serviceId).getMethod());
    }

    @Test
    @DisplayName("Should show a party's legal name when its trade name is absent")
    void shouldShowAPartysLegalNameWhenItsTradeNameIsAbsent() {
        UUID partyId = UUID.randomUUID();
        mockWebServer.enqueue(new MockResponse()
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"id": "%s", "orgno": "999888777", "tradeName": null,
                 "isPSB": false, "country": "NO", "revokedAt": null,
                 "createdMs": 1736899200000, "lastUpdatedMs": 1736899200000,
                 "legalPerson": {"legalName": ["Testorganisasjonen AS"], "establishedByLaw": []}}
                """.formatted(partyId)));

        var party = lookupService.getParty(partyId);

        assertEquals(partyId, party.id());
        assertEquals("Testorganisasjonen AS", party.displayName());
    }

    @Test
    @DisplayName("Should report a register error when an old registration has no service link")
    void shouldReportARegisterErrorWhenAnOldRegistrationHasNoServiceLink() {
        UUID instanceId = UUID.randomUUID();
        mockWebServer.enqueue(new MockResponse().setResponseCode(200)
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("{}"));

        var error = assertThrowsExactly(LookupServiceException.class,
            () -> lookupService.getRegistrationServiceId(instanceId));

        assertEquals("Registration response has no service ID", error.getMessage());
    }

    private RecordedRequest takeRequest(String path, String queryParameter, String queryValue)
        throws InterruptedException {
        RecordedRequest request;
        do {
            request = mockWebServer.takeRequest(5, TimeUnit.SECONDS);
        } while (request != null &&
            (!path.equals(request.getRequestUrl().encodedPath()) ||
             !queryValue.equals(request.getRequestUrl().queryParameter(queryParameter))));

        assertNotNull(request, "Expected request to " + path + " with " + queryParameter + "=" + queryValue);
        return request;
    }

    private RecordedRequest takeRequest(String path) throws InterruptedException {
        RecordedRequest request;
        do {
            request = mockWebServer.takeRequest(5, TimeUnit.SECONDS);
        } while (request != null && !path.equals(request.getRequestUrl().encodedPath()));

        assertNotNull(request, "Expected request to " + path);
        return request;
    }

    @Nested
    @DisplayName("when reading the intended uses of the register service")
    class IntendedUseLookupTests {

        private static final String ENTITLEMENTS_RESPONSE_JSON = """
            {
              "entitlements": []
            }
            """;

        @Test
        @DisplayName("Should fetch intended uses for a service search result")
        void shouldFetchIntendedUsesForAServiceSearchResult() throws Exception {
            UUID serviceId = UUID.randomUUID();
            enqueueJsonResponse(servicesResponseJson(serviceId));
            enqueueJsonResponse(ENTITLEMENTS_RESPONSE_JSON);
            enqueueJsonResponse(intendedUsesResponseJson(intendedUseJson(serviceId, "Kontrollere alder", null)));

            List<RelyingPartyResource> searchResult = lookupService
                .searchWithEntitlementDisplayNames(SearchForm.empty().toResource())
                .content();

            RelyingPartyResource relyingParty = lookupService.withIntendedUses(searchResult.getFirst());

            IntendedUseResource intendedUse = relyingParty.intendedUses().getFirst();
            assertEquals(List.of(new MultiLangStringResource("nb", "Kontrollere alder")), intendedUse.purpose());
            assertEquals("https://example.test/personvern", intendedUse.privacyPolicy().getFirst().policyUri());
            assertEquals("Aldersbevis", intendedUse.credentials().getFirst().displayName());
            assertEquals("GET", takeRequest("/v2/services/" + serviceId + "/intended-uses").getMethod());
        }

        @Test
        @DisplayName("Should read active and revoked intended uses with their stored dates")
        void shouldReadActiveAndRevokedIntendedUsesWithTheirStoredDates() throws Exception {
            UUID serviceId = UUID.randomUUID();
            enqueueJsonResponse(serviceJson(serviceId));
            enqueueJsonResponse(ENTITLEMENTS_RESPONSE_JSON);
            enqueueJsonResponse(intendedUsesResponseJson(
                intendedUseJson(serviceId, "Kontrollere alder", null),
                intendedUseJson(serviceId, "Marknadsføring", "2025-03-01")));

            RelyingPartyResource relyingParty = lookupService.withIntendedUses(lookupService.get(serviceId));

            assertEquals(2, relyingParty.intendedUses().size());
            assertEquals("2025-03-01", relyingParty.intendedUses().getLast().revokedAt());
            assertEquals("2025-01-15", relyingParty.intendedUses().getFirst().createdAt());
            assertEquals(List.of(new MultiLangStringResource("nb", "Kontrollere alder")),
                relyingParty.intendedUses().getFirst().purpose());
            assertEquals("GET", takeRequest("/v2/services/" + serviceId + "/intended-uses").getMethod());
        }

        @Test
        @DisplayName("Should leave intended uses unavailable when fetching them from the register fails")
        void shouldLeaveIntendedUsesUnavailableWhenFetchingThemFromTheRegisterFails() throws Exception {
            UUID serviceId = UUID.randomUUID();
            enqueueJsonResponse(servicesResponseJson(serviceId));
            enqueueJsonResponse(ENTITLEMENTS_RESPONSE_JSON);
            enqueueRegisterErrorResponse();

            List<RelyingPartyResource> searchResult = lookupService
                .searchWithEntitlementDisplayNames(SearchForm.empty().toResource())
                .content();

            RelyingPartyResource relyingParty = lookupService.withIntendedUses(searchResult.getFirst());

            assertNull(relyingParty.intendedUses(),
                "A failed read must stay apart from a service without an intended use");
        }

        private void enqueueJsonResponse(String body) {
            mockWebServer.enqueue(new MockResponse()
                .setResponseCode(200)
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody(body));
        }

        private void enqueueRegisterErrorResponse() {
            mockWebServer.enqueue(new MockResponse()
                .setResponseCode(500)
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody("""
                    {"error": "server_error", "error_description": "Something went wrong"}
                    """));
        }

        private static String servicesResponseJson(UUID serviceId) {
            return """
                {
                  "content": [%s],
                  "page": {"size": 1, "number": 0, "totalElements": 1, "totalPages": 1}
                }
                """.formatted(serviceJson(serviceId));
        }

        private static String serviceJson(UUID serviceId) {
            return """
                {"id": "%s", "partyId": "%s", "orgno": "999888777",
                 "organizationName": "Testorganisasjonen AS", "serviceTradeName": "Testtenesta",
                 "status": "active", "partyRevoked": false,
                 "entitlements": ["https://uri.etsi.org/19475/Entitlement/Service_Provider"],
                 "createdMs": 1736899200000, "lastUpdatedMs": 1736899200000}
                """.formatted(serviceId, UUID.randomUUID());
        }

        private static String intendedUseJson(UUID serviceId, String purpose, String revokedAt) {
            return """
                {
                  "id": "2f1c8a0e-3d5b-4b3a-9a8e-6c1f0b7d9e21",
                  "serviceId": "%s",
                  "intendedUseIdentifier": "urn:no:eudiw:test",
                  "createdAt": "2025-01-15",
                  "revokedAt": %s,
                  "purpose": [{"lang": "nb", "content": "%s"}],
                  "privacyPolicy": [
                    {
                      "type": "http://data.europa.eu/eudi/policy/privacy-statement",
                      "policyURI": "https://example.test/personvern"
                    }
                  ],
                  "credentials": [
                    {
                      "format": "mso_mdoc",
                      "meta": {"doctype": "eu.europa.ec.eudi.pid.1"},
                      "claims": [{"path": ["age_over_18"]}],
                      "displayName": "Aldersbevis"
                    }
                  ]
                }
                """.formatted(serviceId, revokedAt == null ? "null" : "\"" + revokedAt + "\"", purpose);
        }

        private static String intendedUsesResponseJson(String... intendedUses) {
            return "[" + String.join(",", intendedUses) + "]";
        }
    }

    @Nested
    @DisplayName("when the lookup service receives unrecognized responses")
    class UnrecognizedErrorResponseHandlingTests {

        static List<MockResponse> invalidErrorResponses() {
            Function<String, MockResponse> getErrorResponse = bodyJson ->
                new MockResponse()
                           .setResponseCode(400)
                           .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                           .setBody(bodyJson);
            Stream<String> invalidErrorResponseJsons =
                Stream.of(
                // unrecognized field names
                "{\"ERROR\": \"foo\",\"error_descriptions\": \"bar\"}",
                // empty body
                "",
                // missing "error" field
                "{\"error_description\": \"foo\"}",
                // missing "error_description" field
                "{\"error\": \"foo\"}",
                // bad field type
                "{\"error\": [\"foo\"],\"error_description\": \"bar\"}"
            );
            return invalidErrorResponseJsons.map(getErrorResponse).toList();
        }

        @ParameterizedTest
        @MethodSource("invalidErrorResponses")
        @DisplayName("then the ResponseErrorHandler handles invalid error response bodies")
        void testUnrecognizedErrorResponseExceptionThrownOnBadResponse(
            MockResponse serverErrorMockResponse) {

            mockWebServer.enqueue(serverErrorMockResponse);

            assertThrowsExactly(UnrecognizedErrorResponseException.class,
                                () -> lookupService.search(
                                    ResourceGenerator.generateSearchForm().toResource()));
        }
    }
}
