package no.idporten.eudiw.rp.admin.integrations.registerservice;

import no.idporten.eudiw.rp.admin.web.form.IntendedUseForm;
import no.idporten.eudiw.rp.admin.web.form.IntendedUseMapper;

import no.idporten.eudiw.rp.admin.integrations.registerservice.config.RelyingPartiesServiceConfig;
import no.idporten.eudiw.rp.admin.integrations.registerservice.config.RelyingPartiesServiceProperties;
import no.idporten.eudiw.rp.admin.integrations.registerservice.config.V2CertificateClientConfig;
import no.idporten.eudiw.rp.admin.service.exception.BadRequestException;
import no.idporten.eudiw.rp.admin.service.exception.NotFoundException;
import no.idporten.eudiw.rp.admin.service.exception.RelyingPartyNotFoundException;
import no.idporten.eudiw.rp.admin.service.exception.RevocationUnconfirmedException;
import no.idporten.eudiw.rp.admin.service.exception.UnauthorizedRequestException;
import no.idporten.eudiw.rp.admin.service.exception.UnrecognizedErrorResponseException;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyEntitlementResource;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyEaaResource;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.springframework.http.HttpMethod;
import org.springframework.test.json.JsonCompareMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import no.idporten.eudiw.rp.admin.web.resource.SearchRelyingPartyResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class V2RegisterClientTests {

    private MockRestServiceServer server;
    private V2RegisterClient client;

    @BeforeEach
    void setUp() {
        var properties = new RelyingPartiesServiceProperties(
            new RelyingPartiesServiceProperties.RegisterServiceApi("https://register.test", "X-API-KEY", "test-api-key"),
            new RelyingPartiesServiceProperties.RestClient(1000, 1000), null);
        RestClient.Builder builder = new RelyingPartiesServiceConfig(properties).v2RestClient(RestClient.builder()).mutate();
        server = MockRestServiceServer.bindTo(builder).build();
        var restClient = builder.build();
        client = new V2RegisterClient(restClient, restClient);
    }

    @AfterEach
    void verifyRequests() {
        server.verify();
    }

    @Test
    @DisplayName("Should revoke the selected IntendedUse")
    void shouldRevokeTheSelectedIntendedUse() throws Exception {
        try (var webServer = new MockWebServer()) {
            webServer.start();
            var config = revocationClientConfig(webServer);

            try (var httpClient = config.v2CertificateHttpClient()) {
                var revocationClient = new V2RegisterClient(mock(RestClient.class),
                    config.v2CertificateRestClient(RestClient.builder(), httpClient));
                webServer.enqueue(new MockResponse().setResponseCode(200).setBody("{}"));

                revocationClient.revokeIntendedUse(new UUID(0, 21), new UUID(0, 70));

                var request = webServer.takeRequest(1, TimeUnit.SECONDS);
                assertNotNull(request);
                assertEquals("PATCH", request.getMethod());
                assertEquals("/v2/services/00000000-0000-0000-0000-000000000015/intended-uses/00000000-0000-0000-0000-000000000046/revoke", request.getPath());
                assertEquals("test-api-key", request.getHeader("X-API-KEY"));
                assertEquals(0, request.getBodySize());
                assertEquals(1, webServer.getRequestCount());
            }
        }
    }

    private static final UUID RELYING_PARTY_INSTANCE_ID = new UUID(0, 1);
    private static final String REGISTRATION_URL = "https://register.test/v2/registrations/" + RELYING_PARTY_INSTANCE_ID;

    @Test
    @DisplayName("Should report a bad request when instance revocation is rejected")
    void shouldReportABadRequestWhenInstanceRevocationIsRejected() {
        server.expect(requestTo("https://register.test/v2/instances/" + RELYING_PARTY_INSTANCE_ID + "/revoke"))
            .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"bad_request\",\"error_description\":\"Invalid revocation\"}"));

        assertThrows(BadRequestException.class, () -> client.revokeInstance(RELYING_PARTY_INSTANCE_ID));
    }

    @Test
    @DisplayName("Should report not found when service revocation is rejected")
    void shouldReportNotFoundWhenServiceRevocationIsRejected() {
        server.expect(requestTo("https://register.test/v2/services/" + RELYING_PARTY_INSTANCE_ID + "/revoke"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"not_found\",\"error_description\":\"Service not found\"}"));

        assertThrows(NotFoundException.class, () -> client.revokeService(RELYING_PARTY_INSTANCE_ID));
    }

    @Test
    @DisplayName("Should report unauthorized when relying party revocation is rejected")
    void shouldReportUnauthorizedWhenRelyingPartyRevocationIsRejected() {
        server.expect(requestTo("https://register.test/v2/relying-parties/" + RELYING_PARTY_INSTANCE_ID + "/revoke"))
            .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThrows(UnauthorizedRequestException.class, () -> client.revokeRelyingParty(RELYING_PARTY_INSTANCE_ID));
    }

    @Test
    @DisplayName("Should report an unconfirmed revocation when the register returns a server error")
    void shouldReportAnUnconfirmedRevocationWhenTheRegisterReturnsAServerError() {
        server.expect(requestTo("https://register.test/v2/relying-parties/" + RELYING_PARTY_INSTANCE_ID + "/revoke"))
            .andRespond(withServerError()
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"bad_request\",\"error_description\":\"Unexpected failure\"}"));

        assertThrows(RevocationUnconfirmedException.class, () -> client.revokeRelyingParty(RELYING_PARTY_INSTANCE_ID));
    }

    @Test
    @DisplayName("Should report an unconfirmed revocation when the server error has no error code")
    void shouldReportAnUnconfirmedRevocationWhenTheServerErrorHasNoErrorCode() {
        server.expect(requestTo("https://register.test/v2/instances/" + RELYING_PARTY_INSTANCE_ID + "/revoke"))
            .andRespond(withServerError().contentType(MediaType.APPLICATION_JSON).body("{}"));

        assertThrows(RevocationUnconfirmedException.class, () -> client.revokeInstance(RELYING_PARTY_INSTANCE_ID));
    }

    @Test
    @DisplayName("Should report an unconfirmed revocation when the connection fails")
    void shouldReportAnUnconfirmedRevocationWhenTheConnectionFails() {
        server.expect(requestTo("https://register.test/v2/instances/" + RELYING_PARTY_INSTANCE_ID + "/revoke"))
            .andRespond(withException(new IOException("Connection failed")));

        assertThrows(RevocationUnconfirmedException.class, () -> client.revokeInstance(RELYING_PARTY_INSTANCE_ID));
    }

    @Test
    @DisplayName("Should retrieve all service pages for the relying party")
    void shouldRetrieveAllServicePagesForTheRelyingParty() {
        UUID partyId = new UUID(0, 10);
        UUID firstServiceId = new UUID(0, 11);
        UUID secondServiceId = new UUID(0, 12);
        server.expect(requestTo("https://register.test/v2/services?partyId=" + partyId
                + "&includeInactive=true&page=0&pageSize=100"))
            .andRespond(withSuccess("""
                {"content":[{"id":"%s","partyId":"%s","status":"active","instanceIds":[]}],
                 "page":{"size":100,"number":0,"totalElements":2,"totalPages":2}}
                """.formatted(firstServiceId, partyId), MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://register.test/v2/services?partyId=" + partyId
                + "&includeInactive=true&page=1&pageSize=100"))
            .andRespond(withSuccess("""
                {"content":[{"id":"%s","partyId":"%s","status":"active","instanceIds":[]}],
                 "page":{"size":100,"number":1,"totalElements":2,"totalPages":2}}
                """.formatted(secondServiceId, partyId), MediaType.APPLICATION_JSON));

        var services = client.getServices(partyId);

        assertEquals(List.of(firstServiceId, secondServiceId),
            services.stream().map(V2RegisterClient.ServiceSummary::id).toList());
    }

    @Test
    @DisplayName("Should retrieve active, suspended and revoked services for the relying party")
    void shouldRetrieveActiveSuspendedAndRevokedServicesForTheRelyingParty() {
        UUID partyId = new UUID(0, 10);
        UUID activeServiceId = new UUID(0, 11);
        UUID suspendedServiceId = new UUID(0, 12);
        UUID revokedServiceId = new UUID(0, 13);

        server.expect(requestTo("https://register.test/v2/services?partyId=" + partyId
                + "&includeInactive=true&page=0&pageSize=100"))
            .andRespond(withSuccess("""
                {"content":[
                    {"id":"%s","partyId":"%s","active":true,"status":"active","instanceIds":[]},
                    {"id":"%s","partyId":"%s","active":false,"status":"suspended","instanceIds":[]},
                    {"id":"%s","partyId":"%s","active":false,"status":"revoked","instanceIds":[]}],
                 "page":{"size":100,"number":0,"totalElements":3,"totalPages":1}}
                """.formatted(activeServiceId, partyId, suspendedServiceId, partyId, revokedServiceId, partyId),
                MediaType.APPLICATION_JSON));

        var services = client.getServices(partyId);

        assertEquals(List.of(activeServiceId, suspendedServiceId, revokedServiceId),
            services.stream().map(V2RegisterClient.ServiceSummary::id).toList());
        assertEquals(List.of(ServiceStatus.ACTIVE, ServiceStatus.SUSPENDED, ServiceStatus.REVOKED),
            services.stream().map(V2RegisterClient.ServiceSummary::status).toList());
    }

    @ParameterizedTest
    @CsvSource({"ACTIVE, active", "SUSPENDED, suspended", "REVOKED, revoked"})
    @DisplayName("Should keep lowercase service statuses in JSON")
    void shouldKeepLowercaseServiceStatusesInJson(ServiceStatus status, String jsonValue) {
        String json = JsonMapper.builder().build().writeValueAsString(status);

        assertEquals("\"" + jsonValue + "\"", json);
    }

    @Test
    @DisplayName("Should reject a service list with an unknown status")
    void shouldRejectServiceListWithUnknownStatus() {
        UUID partyId = new UUID(0, 10);
        server.expect(requestTo("https://register.test/v2/services?partyId=" + partyId
                + "&includeInactive=true&page=0&pageSize=100"))
            .andRespond(withSuccess("""
                {"content":[{"id":"%s","partyId":"%s","active":true,"status":"unknown","instanceIds":[]}],
                 "page":{"size":100,"number":0,"totalElements":1,"totalPages":1}}
                """.formatted(new UUID(0, 11), partyId), MediaType.APPLICATION_JSON));

        assertThrows(RestClientException.class, () -> client.getServices(partyId));
    }

    @Test
    @DisplayName("Should reject a service list belonging to another relying party")
    void shouldRejectAServiceListBelongingToAnotherRelyingParty() {
        UUID partyId = new UUID(0, 10);
        server.expect(requestTo("https://register.test/v2/services?partyId=" + partyId
                + "&includeInactive=true&page=0&pageSize=100"))
            .andRespond(withSuccess("""
                {"content":[{"id":"%s","partyId":"%s","status":"active","instanceIds":[]}],
                 "page":{"size":100,"number":0,"totalElements":1,"totalPages":1}}
                """.formatted(new UUID(0, 11), new UUID(0, 20)), MediaType.APPLICATION_JSON));

        assertThrows(UnrecognizedErrorResponseException.class, () -> client.getServices(partyId));
    }

    @Test
    @DisplayName("Should retrieve all instance pages for a service")
    void shouldRetrieveAllInstancePagesForAService() {
        UUID serviceId = new UUID(0, 11);
        UUID firstInstanceId = new UUID(0, 21);
        UUID secondInstanceId = new UUID(0, 22);
        server.expect(requestTo("https://register.test/v2/instances?serviceId=" + serviceId
                + "&includeInactive=true&page=0&pageSize=100"))
            .andRespond(withSuccess("""
                {"content":[{"id":"%s","serviceId":"%s","revokedAt":null,"createdMs":1,"relyingPartyEntitlements":[]}],
                 "page":{"size":100,"number":0,"totalElements":2,"totalPages":2}}
                """.formatted(firstInstanceId, serviceId), MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://register.test/v2/instances?serviceId=" + serviceId
                + "&includeInactive=true&page=1&pageSize=100"))
            .andRespond(withSuccess("""
                {"content":[{"id":"%s","serviceId":"%s","revokedAt":"2026-01-01","createdMs":2,"relyingPartyEntitlements":[]}],
                 "page":{"size":100,"number":1,"totalElements":2,"totalPages":2}}
                """.formatted(secondInstanceId, serviceId), MediaType.APPLICATION_JSON));

        var instances = client.getInstances(serviceId);

        assertEquals(List.of(firstInstanceId, secondInstanceId),
            instances.stream().map(V2RegisterClient.InstanceSummary::id).toList());
        assertNull(instances.getFirst().revokedAt());
        assertEquals("2026-01-01", instances.getLast().revokedAt());
    }

    @Test
    @DisplayName("Should reject an instance list belonging to another service")
    void shouldRejectAnInstanceListBelongingToAnotherService() {
        UUID serviceId = new UUID(0, 11);
        server.expect(requestTo("https://register.test/v2/instances?serviceId=" + serviceId
                + "&includeInactive=true&page=0&pageSize=100"))
            .andRespond(withSuccess("""
                {"content":[{"id":"%s","serviceId":"%s","revokedAt":null,"createdMs":1,"relyingPartyEntitlements":[]}],
                 "page":{"size":100,"number":0,"totalElements":1,"totalPages":1}}
                """.formatted(new UUID(0, 21), new UUID(0, 99)), MediaType.APPLICATION_JSON));

        assertThrows(UnrecognizedErrorResponseException.class, () -> client.getInstances(serviceId));
    }

    @Test
    @DisplayName("Should retrieve full service details without an instance")
    void shouldRetrieveFullServiceDetailsWithoutAnInstance() {
        var serviceId = new UUID(0, 11);
        server.expect(requestTo("https://register.test/v2/services/" + serviceId))
            .andRespond(withSuccess("""
                {"id":"%s","partyId":"%s","instanceIds":[],"status":"active",
                 "email":"service@example.test","phone":"123","entitlements":["urn:issuer"],
                 "subEntitlements":["urn:sub"],
                 "providesAttestations":[{"format":"jwt","type":"pid"}],
                 "isIntermediary":true,
                 "usesIntermediaries":[],
                 "servedWRPServices":[{"identifier":[{"type":"EUID","identifier":"NO-1"}],
                                       "serviceIdentifier":"service-2","registryURI":"https://registry.test"}]}
                """.formatted(serviceId, new UUID(0, 10)), MediaType.APPLICATION_JSON));

        var service = client.getService(serviceId);

        assertAll(
            () -> assertEquals("service@example.test", service.email()),
            () -> assertEquals("123", service.phone()),
            () -> assertEquals(List.of("urn:issuer"), service.entitlements()),
            () -> assertEquals(List.of("urn:sub"), service.subEntitlements()),
            () -> assertEquals("pid", service.providesAttestations().getFirst().type()),
            () -> assertTrue(service.isIntermediary()),
            () -> assertEquals(ServiceStatus.ACTIVE, service.status()),
            () -> assertEquals("https://registry.test", service.servedWRPServices().getFirst().registryUri()));
    }

    @Test
    @DisplayName("Should create an instance and return its ID")
    void shouldCreateInstanceAndReturnItsId() {
        server.expect(requestTo("https://register.test/v2/instances"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("X-API-KEY", "test-api-key"))
            .andExpect(content().json("""
                {"orgno":"123456785","serviceTradeName":"Test service",
                 "relyingPartyEntitlements":[{"entitlement":"urn:test"}]}
                """, JsonCompareMode.STRICT))
            .andRespond(withSuccess("{\"id\":\"" + RELYING_PARTY_INSTANCE_ID + "\"}", MediaType.APPLICATION_JSON));

        UUID instanceId = client.createInstance(new V2RegisterClient.CreateInstanceRequest(
            "123456785", "Test service", List.of(new V2RegisterClient.RoleRequest("urn:test"))));

        assertEquals(RELYING_PARTY_INSTANCE_ID, instanceId);
    }

    @Test
    @DisplayName("Should change instance roles without URLs or EAA values")
    void shouldChangeInstanceRolesWithoutUrlsOrEaaValues() {
        server.expect(requestTo("https://register.test/v2/instances/" + RELYING_PARTY_INSTANCE_ID + "/entitlements"))
            .andExpect(method(HttpMethod.PATCH))
            .andExpect(header("X-API-KEY", "test-api-key"))
            .andExpect(content().json("""
                {"relyingPartyEntitlements":[{"entitlement":"urn:issuer"}]}
                """, JsonCompareMode.STRICT))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        client.updateInstanceRoles(RELYING_PARTY_INSTANCE_ID, new V2RegisterClient.InstanceRolesRequest(
            List.of(new V2RegisterClient.RoleRequest("urn:issuer"))));
    }

    @Test
    @DisplayName("Should get service URLs for all stored roles")
    void shouldGetServiceUrlsForAllStoredRoles() {
        server.expect(requestTo("https://register.test/v2/services/" + RELYING_PARTY_INSTANCE_ID + "/credential-issuer-urls"))
            .andExpect(method(HttpMethod.GET))
            .andExpect(header("X-API-KEY", "test-api-key"))
            .andRespond(withSuccess("""
                [{"entitlement":"urn:issuer","credentialIssuerUrl":null},
                 {"entitlement":" urn:Retained/Role ","credentialIssuerUrl":"https://issuer.test/Case+Path"}]
                """, MediaType.APPLICATION_JSON));

        assertEquals(List.of(new V2RegisterClient.ServiceCredentialIssuerUrl("urn:issuer", null),
            new V2RegisterClient.ServiceCredentialIssuerUrl(" urn:Retained/Role ", "https://issuer.test/Case+Path")),
            client.getServiceCredentialIssuerUrls(RELYING_PARTY_INSTANCE_ID));
    }

    @Test
    @DisplayName("Should reject a service URL result with no response body")
    void shouldRejectServiceUrlResultWithNoResponseBody() {
        server.expect(requestTo("https://register.test/v2/services/" + RELYING_PARTY_INSTANCE_ID + "/credential-issuer-urls"))
            .andRespond(withSuccess());

        assertThrows(UnrecognizedErrorResponseException.class,
            () -> client.getServiceCredentialIssuerUrls(RELYING_PARTY_INSTANCE_ID));
    }

    @Test
    @DisplayName("Should change instance EAA types without sending roles or issuer URLs")
    void shouldChangeInstanceEaaTypesWithoutSendingRolesOrIssuerUrls() {
        server.expect(requestTo("https://register.test/v2/instances/" + RELYING_PARTY_INSTANCE_ID + "/eaas"))
            .andExpect(method(HttpMethod.PATCH))
            .andExpect(header("X-API-KEY", "test-api-key"))
            .andExpect(content().json("""
                {"relyingPartyEaas":[{"namespace":"eu.europa.ec.eudi.pid","intent":"login"}]}
                """, JsonCompareMode.STRICT))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        client.updateInstanceEaas(RELYING_PARTY_INSTANCE_ID, new V2RegisterClient.InstanceEaasRequest(
            List.of(new RelyingPartyEaaResource("eu.europa.ec.eudi.pid", "login"))));
    }

    @Test
    @DisplayName("Should preserve literal search text and all role filters when requesting a status-sorted search page")
    void shouldPreserveLiteralSearchTextAndAllRoleFiltersOnStatusSortedPage() {
        server.expect(requestTo("https://register.test/v2/services?searchTerm=Navn%20%2B%20teneste"
                + "&includeInactive=true&hideSyntheticOrgnos=true&page=1&pageSize=25&sort=status"
                + "&requiredEntitlements=urn%3Aissuer%2Bone&requiredEntitlements=urn%3Asecond"))
            .andExpect(header("X-API-KEY", "test-api-key"))
            .andRespond(withSuccess("""
                {"content":[],"page":{"size":25,"number":1,"totalElements":26,"totalPages":2}}
                """, MediaType.APPLICATION_JSON));

        var results = client.searchServices(new SearchRelyingPartyResource()
            .withSearchTerm("Navn + teneste").withIncludeInactive(true).withHideSyntheticOrgnos(true)
            .withPage(1).withOrdering("status")
            .withRequiredEntitlements(List.of("urn:issuer+one", "urn:second")));

        assertTrue(results.content().isEmpty());
        assertEquals(1, results.page().number());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "{\"content\":[]}"})
    @DisplayName("Should fail rather than show no services when search data is missing")
    void shouldFailWhenSearchDataIsMissing(String response) {
        server.expect(requestTo("https://register.test/v2/services?searchTerm=&includeInactive=false&hideSyntheticOrgnos=false&page=0&pageSize=25&sort=name"))
            .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        assertThrows(UnrecognizedErrorResponseException.class,
            () -> client.searchServices(new SearchRelyingPartyResource()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "{\"content\":[],\"page\":{}}"})
    @DisplayName("Should propagate an unreadable search response rather than show no services")
    void shouldPropagateUnreadableSearchResponse(String response) {
        server.expect(requestTo("https://register.test/v2/services?searchTerm=&includeInactive=false&hideSyntheticOrgnos=false&page=0&pageSize=25&sort=name"))
            .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        assertThrows(RestClientException.class, () -> client.searchServices(new SearchRelyingPartyResource()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{\"active\":true,\"partyRevoked\":false,\"status\":\"active\"}",
        "{\"id\":\"00000000-0000-0000-0000-000000000003\",\"orgno\":\"123456785\","
            + "\"active\":true,\"partyRevoked\":false,\"status\":\"active\",\"entitlements\":[]}"})
    @DisplayName("Should reject the whole search page when a service is missing required data")
    void shouldRejectSearchPageWithIncompleteService(String incompleteService) {
        server.expect(requestTo("https://register.test/v2/services?searchTerm=&includeInactive=false&hideSyntheticOrgnos=false&page=0&pageSize=25&sort=name"))
            .andRespond(withSuccess("""
                {"content":[
                    {"id":"00000000-0000-0000-0000-000000000001",
                     "partyId":"00000000-0000-0000-0000-000000000004","orgno":"123456785",
                     "active":true,"partyRevoked":false,"status":"active","entitlements":[]},
                    %s
                ],"page":{"size":25,"number":0,"totalElements":2,"totalPages":1}}
                """.formatted(incompleteService), MediaType.APPLICATION_JSON));

        assertThrows(UnrecognizedErrorResponseException.class,
            () -> client.searchServices(new SearchRelyingPartyResource()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "\"status\":null,"})
    @DisplayName("Should reject a search page when a service status is missing")
    void shouldRejectSearchPageWhenServiceStatusIsMissing(String statusField) {
        server.expect(requestTo("https://register.test/v2/services?searchTerm=&includeInactive=false&hideSyntheticOrgnos=false&page=0&pageSize=25&sort=name"))
            .andRespond(withSuccess("""
                {"content":[{"id":"00000000-0000-0000-0000-000000000001",
                  "partyId":"00000000-0000-0000-0000-000000000004","orgno":"123456785",
                  "organizationName":"Legal name","serviceTradeName":"Service name",
                  "active":true,"partyRevoked":false,%s"entitlements":[]}],
                 "page":{"size":25,"number":0,"totalElements":1,"totalPages":1}}
                """.formatted(statusField), MediaType.APPLICATION_JSON));

        assertThrows(UnrecognizedErrorResponseException.class,
            () -> client.searchServices(new SearchRelyingPartyResource()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "{\"entitlements\":[null]}",
        "{\"entitlements\":[{\"entitlement\":\"urn:first\",\"active\":true},{\"active\":true}]}"})
    @DisplayName("Should distinguish a missing or incomplete role catalog from a catalog with no roles")
    void shouldDistinguishMissingOrIncompleteCatalogFromNoRoles(String response) {
        String url = "https://register.test/v2/entitlements?includeInactive=false";
        server.expect(requestTo(url)).andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        server.expect(requestTo(url)).andRespond(withSuccess("{\"entitlements\":[]}", MediaType.APPLICATION_JSON));

        assertThrows(UnrecognizedErrorResponseException.class, () -> client.getEntitlements(false));
        assertTrue(client.getEntitlements(false).isEmpty());
    }

    @Test
    @DisplayName("Should retrieve relying party and relying party service details with the issuer role")
    void shouldRetrieveRelyingPartyAndRelyingPartyServiceDetailsWithIssuerRole() {
        UUID relyingPartyServiceId = new UUID(0, 2);
        server.expect(requestTo(REGISTRATION_URL))
            .andExpect(header("X-API-KEY", "test-api-key"))
            .andRespond(withSuccess("""
                {"id":"00000000-0000-0000-0000-000000000001","orgno":"123456785",
                 "relyingPartyServiceId":"00000000-0000-0000-0000-000000000002",
                 "relyingPartyId":"00000000-0000-0000-0000-000000000004",
                 "organizationName":"Legal name","serviceTradeName":"Service name","isPSB":true,
                 "relyingPartyEntitlements":[{"entitlement":"urn:issuer","displayName":"Issuer",
                                               "credentialIssuerUrl":"https://issuer.test"}],
                 "relyingPartyEaas":[],"accessCertificates":[],"issuerCertificates":[],
                 "createdMs":1700000000000,"lastUpdatedMs":1710000000000,"revokedAt":"2026-01-01",
                 "relyingParty":{"country":"NO"},
                 "relyingPartyService":{"serviceIdentifier":"service-1","isIntermediary":false}}
                """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://register.test/v2/services/" + relyingPartyServiceId + "/intended-uses"))
            .andExpect(header("X-API-KEY", "test-api-key"))
            .andRespond(withSuccess("""
                [{"id":"00000000-0000-0000-0000-000000000003","intendedUseIdentifier":"pid-verification",
                  "credentials":[
                    {"format":"dc+sd-jwt","meta":{"vct_values":["urn:example:pid"]},"claims":[],
                     "displayName":"Personal ID"},
                    {"format":"mso_mdoc","meta":{"doctype":"org.example.legacy"},"claims":[]}
                  ]}]
                """, MediaType.APPLICATION_JSON));

        var relyingPartyResource = client.getRelyingParty(RELYING_PARTY_INSTANCE_ID);

        assertAll(
            () -> assertEquals(new UUID(0, 4), relyingPartyResource.relyingPartyId()),
            () -> assertEquals(relyingPartyServiceId, relyingPartyResource.relyingPartyServiceId()),
            () -> assertEquals("Service name", relyingPartyResource.tradeName()),
            () -> assertEquals("Legal name", relyingPartyResource.orgName()),
            () -> assertTrue(relyingPartyResource.publicSector()),
            () -> assertEquals("NO", relyingPartyResource.relyingParty().country()),
            () -> assertEquals("service-1", relyingPartyResource.relyingPartyService().serviceIdentifier()),
            () -> assertEquals("2026-01-01", relyingPartyResource.revokedAt()),
            () -> assertEquals(
                "pid-verification",
                relyingPartyResource.intendedUses().getFirst().intendedUseIdentifier()),
            () -> assertEquals("Personal ID",
                relyingPartyResource.intendedUses().getFirst().credentials().getFirst().displayName()),
            () -> assertNull(
                relyingPartyResource.intendedUses().getFirst().credentials().getLast().displayName()),
            () -> assertEquals(Map.of("doctype", "org.example.legacy"),
                relyingPartyResource.intendedUses().getFirst().credentials().getLast().meta()),
            () -> assertEquals(
                List.of(new RelyingPartyEntitlementResource("urn:issuer", "Issuer", "https://issuer.test")),
                relyingPartyResource.relyingPartyEntitlements()));
    }

    @Test
    @DisplayName("Should read older registration details without relying party or relying party service properties")
    void shouldReadOlderRegistrationDetailsWithoutRelyingPartyOrRelyingPartyServiceFields() {
        UUID relyingPartyServiceId = new UUID(0, 2);
        server.expect(requestTo(REGISTRATION_URL))
            .andRespond(withSuccess("""
                {"id":"00000000-0000-0000-0000-000000000001","orgno":"123456785",
                 "relyingPartyServiceId":"00000000-0000-0000-0000-000000000002",
                 "organizationName":"Legal name","serviceTradeName":"Service name","isPSB":true,
                 "relyingPartyEntitlements":[],"relyingPartyEaas":[],"accessCertificates":[],
                 "issuerCertificates":[],"createdMs":1700000000000,"lastUpdatedMs":1710000000000,"revokedAt":null}
                """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://register.test/v2/services/" + relyingPartyServiceId + "/intended-uses"))
            .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        var relyingPartyResource = client.getRelyingParty(RELYING_PARTY_INSTANCE_ID);

        assertAll(
            () -> assertNull(relyingPartyResource.relyingParty()),
            () -> assertNull(relyingPartyResource.relyingPartyService()),
            () -> assertTrue(relyingPartyResource.intendedUses().isEmpty()));
    }

    @Test
    @DisplayName("Should identify the requested registration in a not-found error when it does not exist")
    void shouldIdentifyRequestedRegistrationWhenItDoesNotExist() {
        server.expect(requestTo(REGISTRATION_URL))
            .andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"error\":\"not_found\",\"error_description\":\"Missing resource\"}"));

        var failure = assertThrows(RelyingPartyNotFoundException.class, () -> client.getRelyingParty(RELYING_PARTY_INSTANCE_ID));

        assertEquals(RELYING_PARTY_INSTANCE_ID.toString(), failure.getRequested());
        assertInstanceOf(NotFoundException.class, failure.getCause());
    }

    @Test
    @DisplayName("Should fail to retrieve registration details when register service returns no details")
    void shouldFailToRetrieveRegistrationDetailsWhenResponseIsEmpty() {
        server.expect(requestTo(REGISTRATION_URL))
            .andRespond(withSuccess());

        assertThrows(UnrecognizedErrorResponseException.class, () -> client.getRelyingParty(RELYING_PARTY_INSTANCE_ID));
    }

    @Test
    @DisplayName("Should propagate the connection failure when register service is unreachable for registration details")
    void shouldPropagateConnectionFailureForRegistrationDetails() {
        var connectionFailure = new ResourceAccessException("Connection refused");
        server.expect(requestTo(REGISTRATION_URL))
            .andRespond(request -> {
                throw connectionFailure;
            });

        assertSame(connectionFailure,
            assertThrows(ResourceAccessException.class, () -> client.getRelyingParty(RELYING_PARTY_INSTANCE_ID)));
    }

    @Test
    @DisplayName("Retrieve all registrations for the selected organization")
    void shouldRetrieveAllRegistrationsForOrganization() {
        server.expect(requestTo("https://register.test/v2/registrations?orgno=123456785"))
            .andExpect(header("X-API-KEY", "test-api-key"))
            .andRespond(withSuccess("""
                [{"id":"00000000-0000-0000-0000-000000000001",
                  "partyId":"00000000-0000-0000-0000-000000000010",
                  "serviceId":"00000000-0000-0000-0000-000000000020",
                  "serviceTradeName":"Kontrollteneste",
                  "relyingPartyEntitlements":[{"displayName":"Utferdar"}],
                  "createdMs":1700000000000,"lastUpdatedMs":1710000000000}]
                """, MediaType.APPLICATION_JSON));

        assertEquals(List.of(new V2RegisterClient.Registration(new UUID(0, 1), new UUID(0, 0x10), new UUID(0, 0x20),
            "Kontrollteneste",
            List.of(new V2RegisterClient.Role("Utferdar")), 1700000000000L, 1710000000000L)),
            client.getRegistrations("123456785"));
    }

    @Test
    @DisplayName("Report a missing response rather than show that the organization has no registrations")
    void shouldDistinguishMissingResponseFromNoRegistrations() {
        server.expect(requestTo("https://register.test/v2/registrations?orgno=123456785"))
            .andRespond(withSuccess());
        server.expect(requestTo("https://register.test/v2/registrations?orgno=123456785"))
            .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        var exception = assertThrows(UnrecognizedErrorResponseException.class, () -> client.getRegistrations("123456785"));
        assertEquals("Unable to retrieve registrations from register service: response body is empty", exception.getMessage());
        assertEquals(List.of(), client.getRegistrations("123456785"));
    }

    @Test
    @DisplayName("Propagate the connection failure when register service cannot be reached to retrieve registrations")
    void shouldPropagateConnectionFailureForRegistrations() {
        IOException connectionFailure = new IOException("Connection refused");
        server.expect(requestTo("https://register.test/v2/registrations?orgno=123456785"))
            .andRespond(withException(connectionFailure));

        var exception = assertThrows(ResourceAccessException.class, () -> client.getRegistrations("123456785"));

        assertSame(connectionFailure, exception.getCause());
    }

    @Test
    @DisplayName("Report register service failure rather than show that the organization has no registrations")
    void shouldReportFailureToRetrieveRegistrations() {
        server.expect(requestTo("https://register.test/v2/registrations?orgno=123456785"))
            .andRespond(withServerError());

        assertThrows(UnrecognizedErrorResponseException.class, () -> client.getRegistrations("123456785"));
    }

    @Test
    @DisplayName("Should create an intended use with selected SD-JWT claims")
    void shouldCreateAnIntendedUseWithSelectedSdJwtClaims() {
        UUID serviceId = new UUID(0, 2);
        server.expect(requestTo("https://register.test/v2/services/" + serviceId + "/intended-uses"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("X-API-KEY", "test-api-key"))
            .andExpect(content().json("""
                {"purpose":[{"lang":"nb","content":"Purpose"}],
                 "privacyPolicy":[{"type":"http://data.europa.eu/eudi/policy/privacy-statement","policyURI":"https://example.org/privacy"}],
                 "credentials":[{"format":"dc+sd-jwt","meta":{"vct_values":["type"]},"claims":[{"path":["name"]}]}]}
                """, JsonCompareMode.STRICT))
            .andRespond(withSuccess());

        client.createIntendedUse(serviceId, new V2RegisterClient.CreateIntendedUseRequest(
            List.of(new V2RegisterClient.IntendedUsePurpose("nb", "Purpose")),
            List.of(new V2RegisterClient.IntendedUsePolicy(
                "http://data.europa.eu/eudi/policy/privacy-statement", "https://example.org/privacy")),
            List.of(new V2RegisterClient.IntendedUseCredential("dc+sd-jwt",
                Map.of("vct_values", List.of("type")), List.of(Map.of("path", List.of("name")))))));
    }

    @Test
    @DisplayName("Should send manual proofs without changing DCQL path values")
    void shouldSendManualProofsWithoutChangingDcqlPathValues() {
        UUID serviceId = new UUID(0, 2);
        var form = new IntendedUseForm();
        form.setPurpose(List.of(new IntendedUseForm.Purpose("nn", "Identifisere brukaren")));
        form.setPrivacyPolicyUri("https://example.org/privacy");
        form.getCredentials().add(new IntendedUseForm.Credential(
            "Norsk ID-bevis", "urn:example:norsk-id",
            "[\"items\",0,null,2147483648,9223372036854775808,\" name \u2028 \"]\n[\"age\"]",
            "dc+sd-jwt", null));
        form.getCredentials().add(new IntendedUseForm.Credential(
            "Driving licence",
            null,
            "[\"org.iso.18013.5.1\",\"given_name\"]",
            "mso_mdoc",
            "org.iso.18013.5.1.mDL"));
        var jsonMapper = JsonMapper.builder().build();
        var expectedClaims = jsonMapper.readTree("""
            [{"path":["items",0,null,2147483648,9223372036854775808," name \u2028 "]},
             {"path":["age"]}]
            """);

        server.expect(requestTo("https://register.test/v2/services/" + serviceId + "/intended-uses"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("X-API-KEY", "test-api-key"))
            .andExpect(request -> {
                var body = jsonMapper.readTree(((MockClientHttpRequest) request).getBodyAsString());
                assertEquals(2, body.get("credentials").size());
                assertEquals("mso_mdoc", body.at("/credentials/1/format").asString());
                assertEquals("Driving licence", body.at("/credentials/1/displayName").asString());
                assertEquals(jsonMapper.readTree("{\"doctype\":\"org.iso.18013.5.1.mDL\"}"),
                    body.at("/credentials/1/meta"));
                assertEquals(jsonMapper.readTree("[{\"path\":[\"org.iso.18013.5.1\",\"given_name\"]}]"),
                    body.at("/credentials/1/claims"));
                assertEquals("Norsk ID-bevis", body.at("/credentials/0/displayName").asString());
                assertEquals("dc+sd-jwt", body.at("/credentials/0/format").asString());
                assertEquals(jsonMapper.readTree("[\"urn:example:norsk-id\"]"),
                    body.at("/credentials/0/meta/vct_values"));
                assertEquals(expectedClaims, body.at("/credentials/0/claims"));
            })
            .andRespond(withSuccess());

        client.createIntendedUse(serviceId, IntendedUseMapper.toCreateRequest(form).request());
    }

    private V2CertificateClientConfig revocationClientConfig(MockWebServer webServer) {
        var properties = new RelyingPartiesServiceProperties(
            new RelyingPartiesServiceProperties.RegisterServiceApi(webServer.url("/").toString().replaceAll("/$", ""),
                "X-API-KEY", "test-api-key"), new RelyingPartiesServiceProperties.RestClient(1000, 200), null);

        return new V2CertificateClientConfig(properties);
    }

}
