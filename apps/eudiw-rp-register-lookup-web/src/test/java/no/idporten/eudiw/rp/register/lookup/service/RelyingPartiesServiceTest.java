package no.idporten.eudiw.rp.register.lookup.service;

import no.idporten.eudiw.rp.register.lookup.service.exception.UnauthorizedRequestException;
import no.idporten.eudiw.rp.register.lookup.service.exception.UnrecognizedErrorResponseException;
import no.idporten.eudiw.rp.register.lookup.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.register.lookup.web.form.SearchForm;
import no.idporten.eudiw.rp.register.lookup.web.resource.PagedResponse;
import no.idporten.eudiw.rp.register.lookup.web.resource.RelyingPartyEntitlementResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.entitlement.EntitlementResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.entitlement.EntitlementsResource;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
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
    @DisplayName("then valid search result responses are properly deserialized")
    void testCorrectDeserializationOfValidSearchResponse() throws Exception {
        List<RelyingPartyResource> generatedContent = ResourceGenerator.generateRelyingPartiesResource();
        Map<String, String> entitlementDisplayNames = generatedContent.stream()
            .flatMap(relyingParty -> relyingParty.relyingPartyEntitlements().stream())
            .map(RelyingPartyEntitlementResource::entitlement)
            .distinct()
            .collect(Collectors.toMap(
                Function.identity(), entitlement -> "Role " + entitlement));
        List<RelyingPartyResource> expectedContent = generatedContent.stream()
            .map(relyingParty -> relyingParty.withPublicSector(null).withRelyingPartyEntitlements(
                relyingParty.relyingPartyEntitlements().stream()
                    .map(entitlement -> new RelyingPartyEntitlementResource(
                        entitlement.entitlement(), entitlementDisplayNames.get(entitlement.entitlement())))
                    .toList()))
            .toList();
        List<RelyingPartyResource> v2Content = expectedContent.stream()
            .map(relyingParty -> relyingParty.withPublicSector(null).withRelyingPartyEntitlements(
                relyingParty.relyingPartyEntitlements().stream()
                    .map(entitlement -> new RelyingPartyEntitlementResource(entitlement.entitlement(), null))
                    .toList()))
            .toList();
        PagedResponse<RelyingPartyResource> expectedSearchResultResource = new PagedResponse<>(
            expectedContent,
            new PagedResponse.PageMetadata(expectedContent.size(), 0, expectedContent.size(), 1)
        );
        PagedResponse<RelyingPartyResource> v2SearchResultResource = new PagedResponse<>(
            v2Content,
            new PagedResponse.PageMetadata(v2Content.size(), 0, v2Content.size(), 1)
        );
        String responseBody = new ObjectMapper().writer().writeValueAsString(v2SearchResultResource);

        MockResponse mockValidResponse =
            new MockResponse()
                .setResponseCode(200)
                .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .setBody(responseBody);
        mockWebServer.enqueue(mockValidResponse);

        EntitlementsResource entitlementCatalog = new EntitlementsResource(entitlementDisplayNames.entrySet().stream()
            .map(entry -> new EntitlementResource(UUID.randomUUID(), entry.getKey(), entry.getValue(), false))
            .toList());
        mockWebServer.enqueue(new MockResponse()
            .setResponseCode(200)
            .setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody(new ObjectMapper().writer().writeValueAsString(entitlementCatalog)));

        PagedResponse<RelyingPartyResource> actualSearchResultResource =
            lookupService.searchWithEntitlementDisplayNames(SearchForm.empty().toResource()
                .withSearchTerm("register")
                .withHideSyntheticOrgnos(true)
                .withRequiredEntitlements(List.of("role-one", "role-two"))
                .withPage(2)
                .withPageSize(10)
                .withOrdering("orgno"));
        assertEquals(expectedSearchResultResource, actualSearchResultResource);

        var searchRequest = takeRequest("/v2/instances", "searchTerm", "register");
        assertEquals("GET", searchRequest.getMethod());
        assertEquals("/v2/instances", searchRequest.getRequestUrl().encodedPath());
        assertEquals("register", searchRequest.getRequestUrl().queryParameter("searchTerm"));
        assertEquals("true", searchRequest.getRequestUrl().queryParameter("hideSyntheticOrgnos"));
        assertEquals(List.of("role-one", "role-two"),
            searchRequest.getRequestUrl().queryParameterValues("requiredEntitlements"));
        assertEquals("2", searchRequest.getRequestUrl().queryParameter("page"));
        assertEquals("10", searchRequest.getRequestUrl().queryParameter("pageSize"));
        assertEquals("orgno", searchRequest.getRequestUrl().queryParameter("sort"));

        var entitlementRequest = takeRequest("/v2/entitlements", "includeInactive", "true");
        assertEquals("/v2/entitlements", entitlementRequest.getRequestUrl().encodedPath());
        assertEquals("true", entitlementRequest.getRequestUrl().queryParameter("includeInactive"));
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
        @DisplayName("Should fetch the intended use with the service ID of the instance response")
        void shouldFetchTheIntendedUseWithTheServiceIdOfTheInstanceResponse() throws Exception {
            UUID serviceId = UUID.randomUUID();
            enqueueJsonResponse(instancesResponseJson(serviceId));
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
        @DisplayName("Should fetch the intended use with the service ID of the registration response")
        void shouldFetchTheIntendedUseWithTheServiceIdOfTheRegistrationResponse() throws Exception {
            UUID id = UUID.randomUUID();
            UUID serviceId = UUID.randomUUID();
            enqueueJsonResponse(relyingPartyJson(id, serviceId, "relyingPartyServiceId"));
            enqueueJsonResponse(intendedUsesResponseJson(
                intendedUseJson(serviceId, "Kontrollere alder", null),
                intendedUseJson(serviceId, "Marknadsføring", "2025-03-01")));

            RelyingPartyResource relyingParty = lookupService.withIntendedUses(lookupService.get(id));

            assertEquals(2, relyingParty.intendedUses().size());
            assertEquals("2025-03-01", relyingParty.intendedUses().getLast().revokedAt());
            assertEquals(List.of(new MultiLangStringResource("nb", "Kontrollere alder")),
                relyingParty.intendedUses().getFirst().purpose());
            assertEquals("GET", takeRequest("/v2/services/" + serviceId + "/intended-uses").getMethod());
        }

        @Test
        @DisplayName("Should leave intended uses unavailable when fetching them from the register fails")
        void shouldLeaveIntendedUsesUnavailableWhenFetchingThemFromTheRegisterFails() throws Exception {
            UUID serviceId = UUID.randomUUID();
            enqueueJsonResponse(instancesResponseJson(serviceId));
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

        private static String instancesResponseJson(UUID serviceId) {
            return """
                {
                  "content": [%s],
                  "page": {"size": 1, "number": 0, "totalElements": 1, "totalPages": 1}
                }
                """.formatted(relyingPartyJson(UUID.randomUUID(), serviceId, "serviceId"));
        }

        private static String relyingPartyJson(UUID id, UUID serviceId, String serviceIdField) {
            return """
                {
                  "id": "%s",
                  "orgno": "999888777",
                  "organizationName": "Testorganisasjonen AS",
                  "serviceTradeName": "Testtenesta",
                  "isPSB": true,
                  "relyingPartyEntitlements": [
                    {"entitlement": "https://uri.etsi.org/19475/Entitlement/Service_Provider"}
                  ],
                  "relyingPartyEaas": [{"namespace": "test-namespace", "intent": "test-intent"}],
                  "createdMs": 1736899200000,
                  "lastUpdatedMs": 1736899200000,
                  "%s": "%s"
                }
                """.formatted(id, serviceIdField, serviceId);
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
