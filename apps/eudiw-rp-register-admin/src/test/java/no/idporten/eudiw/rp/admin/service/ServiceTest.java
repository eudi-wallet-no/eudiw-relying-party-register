package no.idporten.eudiw.rp.admin.service;

import no.idporten.eudiw.rp.admin.integrations.registerservice.ServiceStatus;
import no.idporten.eudiw.rp.admin.service.exception.UnauthorizedRequestException;
import no.idporten.eudiw.rp.admin.service.exception.UnrecognizedErrorResponseException;
import no.idporten.eudiw.rp.admin.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.admin.web.form.SearchForm;
import no.idporten.eudiw.rp.admin.web.resource.PagedResponse;
import no.idporten.eudiw.rp.admin.web.resource.RegistrationSearchResult;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyEntitlementResource;
import no.idporten.eudiw.rp.admin.web.resource.SearchRelyingPartyResource;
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

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrowsExactly;

@SpringBootTest
@ActiveProfiles("junit")
@Import(MockWebServerConfiguration.class)
@DisplayName("When using the lookup service directly")
public class ServiceTest {

    @Autowired
    private RelyingPartiesService relyingPartiesService;

    @Autowired
    private MockWebServer mockWebServer;

    @DisplayName("then the ResponseErrorHandler properly handles valid 401 response")
    @Test
    void testErrorResponseExceptionThrownOnValidUnauthorizedRequestResponse() {

        MockResponse badRequestMockResponse = new MockResponse().setResponseCode(401);
        mockWebServer.enqueue(badRequestMockResponse);

        SearchRelyingPartyResource searchResource =
            ResourceGenerator.generateSearchForm().toResource();
        assertThrowsExactly(UnauthorizedRequestException.class,
                            () -> relyingPartiesService.search(searchResource));
    }

    @Test
    @DisplayName("Should display service names, roles and status from the V2 service search")
    void shouldDisplayServiceNamesRolesAndStatusFromServiceSearch() throws Exception {
        mockWebServer.enqueue(new MockResponse().setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"content":[{"id":"00000000-0000-0000-0000-000000000001",
                  "partyId":"00000000-0000-0000-0000-000000000004","orgno":"123456785",
                  "organizationName":"Legal name","partyRevoked":false,"serviceTradeName":"Service name",
                  "active":true,"status":"active",
                  "credentialIssuerUrls":[{"entitlement":"urn:issuer","credentialIssuerUrl":"https://issuer.test"},
                                          {"entitlement":"urn:unknown"}]}],
                 "page":{"size":25,"number":1,"totalElements":26,"totalPages":2}}
                """));
        mockWebServer.enqueue(new MockResponse().setHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .setBody("""
                {"entitlements":[{"entitlement":"urn:issuer","displayName":"Historical issuer","active":false}]}
                """));

        PagedResponse<RegistrationSearchResult> results = relyingPartiesService.search(
            SearchForm.empty().toResource().withPage(1));

        assertEquals(new RegistrationSearchResult(
            new UUID(0, 4), new UUID(0, 1), "123456785", "Legal name", "Service name",
            List.of(new RelyingPartyEntitlementResource("urn:issuer", "Historical issuer", "https://issuer.test"),
                new RelyingPartyEntitlementResource("urn:unknown", "urn:unknown", null)),
            ServiceStatus.ACTIVE, false), results.content().getFirst());
        assertEquals(new PagedResponse.PageMetadata(25, 1, 26, 2), results.page());
        assertEquals("/v2/services?searchTerm=&includeInactive=false&hideSyntheticOrgnos=false&page=1&pageSize=25&sort=name",
                     takeRequestTo("/v2/services").getPath());
    }

    private RecordedRequest takeRequestTo(String pathPrefix) throws InterruptedException {
        while (true) {
            // Other test classes share this server, so skip requests that belong to them.
            RecordedRequest request = mockWebServer.takeRequest(1, TimeUnit.SECONDS);

            if (request == null) {
                throw new AssertionError("No request to " + pathPrefix + " was received");
            }
            if (request.getPath() != null && request.getPath().startsWith(pathPrefix)) {
                return request;
            }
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
            SearchRelyingPartyResource searchResource =
                ResourceGenerator.generateSearchForm().toResource();
            assertThrowsExactly(UnrecognizedErrorResponseException.class,
                                () -> relyingPartiesService.search(searchResource));
        }
    }
}
