package no.eudiw.rp.register.api.v2;

import no.eudiw.rp.register.domain.Entitlement;
import no.eudiw.rp.register.domain.certificates.AccessCertificate;
import no.eudiw.rp.register.testdata.CertificatesGenerator;
import no.eudiw.rp.register.testdata.TestDataGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("Relying party registration")
class RegistrationApiIntegrationTest extends ApiIntegrationTestSupport {

    @Nested
    @DisplayName("Register relying party and services")
    class RegisterRelyingPartyAndServices {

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
        @DisplayName("Should create instances for a new or existing organization")
        void shouldCreateInstancesForNewOrExistingOrganization() throws Exception {
            String orgno = TestDataGenerator.generateValidOrgno();
            String entitlement = "urn:test:registration";
            testEntitlement = entitlementRepository.saveAndFlush(
                new Entitlement(entitlement, true, "Registration"));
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
    }

    @Nested
    @DisplayName("Update registration data")
    class UpdateRegistrationData {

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
        @DisplayName("Should replace registration data without changing the identity hierarchy or status")
        void shouldReplaceRegistrationDataWithoutChangingIdentityHierarchyOrStatus() throws Exception {
            Registration registration = createRegistration();
            JsonNode intendedUse = read(post(registration.intendedUsesPath()), INTENDED_USE);
            read(put(registration.relyingPartyPath()), RELYING_PARTY);
            read(put(registration.relyingPartyPath()), RELYING_PARTY.replace("Legal name", "Changed legal name"));
            read(put(registration.relyingPartyServicePath()), RELYING_PARTY_SERVICE.replace("service-1", "service-2"));
            read(put(registration.relyingPartyInstancePath()), RELYING_PARTY_INSTANCE);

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
            assertTrue(relyingPartyInstance.get("relyingPartyEntitlements").isEmpty());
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
            assertTrue(read(get(registration.relyingPartyInstancePath())).get("relyingPartyEntitlements").isEmpty());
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

            request(patch(registration.relyingPartyPath()), """
                {"tradeName":" Digdir ","country":"SE","isPSB":true,
                 "legalPerson":{"legalName":["Overposted name"]},"active":true}
                """).andExpect(status().isBadRequest());
            read(patch(registration.relyingPartyPath()),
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
            assertTrue(read(patch(registration.relyingPartyPath()),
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

            JsonNode updated = read(patch(registration.relyingPartyPath()), """
                {"tradeName":"Digdir","country":"SE","postalAddress":null,"email":["post@example.test"],
                 "phone":["+4711111111"],"infoURI":["https://example.test/info"]}
                """);
            assertEquals("Digdir", updated.get("tradeName").asString());
            assertEquals("SE", updated.get("country").asString());
            assertEquals("post@example.test", updated.at("/email/0").asString());
            assertEquals(2, updated.get("postalAddress").size());
            assertEquals("Street 1", updated.at("/postalAddress/0").asString());
            assertEquals("Street 2", updated.at("/postalAddress/1").asString());

            read(patch(registration.relyingPartyPath()), "{\"tradeName\":\"Digdir\",\"country\":\"SE\",\"phone\":[]}");
            JsonNode after = read(get(registration.relyingPartyPath()));
            assertEquals(2, after.get("postalAddress").size());
            assertEquals("Street 1", after.at("/postalAddress/0").asString());
            assertEquals("Street 2", after.at("/postalAddress/1").asString());
            assertEquals("post@example.test", after.at("/email/0").asString());
            assertEquals("https://example.test/info", after.at("/infoURI/0").asString());
            assertEquals(0, after.get("phone").size());
            request(patch(registration.relyingPartyPath()),
                "{\"tradeName\":\"Digdir\",\"country\":\"SE\",\"infoURI\":[\"not-a-uri\"]}")
                .andExpect(status().isBadRequest());
            request(patch(registration.relyingPartyPath()),
                "{\"tradeName\":\"Digdir\",\"country\":\"SE\",\"email\":[\" \"]}")
                .andExpect(status().isBadRequest());
            assertEquals(after, read(get(registration.relyingPartyPath())));
        }
    }

    @Nested
    @DisplayName("Reject invalid or unauthenticated requests")
    class RejectInvalidOrUnauthenticatedRequests {

        @Test
        @DisplayName("Should reject invalid requests and unknown resources without persisting changes")
        void shouldRejectInvalidRequestsAndUnknownResourcesWithoutPersistingChanges() throws Exception {
            Registration registration = createRegistration();
            read(put(registration.relyingPartyPath()), RELYING_PARTY);
            List<JsonNode> before = List.of(read(get(registration.relyingPartyPath())),
                read(get(registration.relyingPartyServicePath())), read(get(registration.relyingPartyInstancePath())));

            for (String content : List.of("{", "{}", RELYING_PARTY.replace("\"identifier\":[{\"type\":\"EUID\",\"identifier\":\"NO-123\"}]", "\"identifier\":[]"),
                RELYING_PARTY.replace("\"establishedByLaw\":[]", "\"establishedByLaw\":[null]"),
                RELYING_PARTY.replace("\"country\":\"NO\"", "\"country\":\"Noreg\""))) {
                request(put(registration.relyingPartyPath()), content).andExpect(status().isBadRequest());
            }
            request(patch(registration.relyingPartyPath()), "{\"country\":\"Noreg\"}")
                .andExpect(status().isBadRequest());
            request(put(registration.relyingPartyServicePath()),
                RELYING_PARTY_SERVICE.replace("https://example.test/support", "invalid URI"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error_description").isNotEmpty());
            for (String content : List.of(
                "{\"relyingPartyEntitlements\":null}",
                "{\"relyingPartyEntitlements\":[{\"entitlement\":\"unknown\"},{\"entitlement\":\"unknown\"}]}",
                "{\"relyingPartyEntitlements\":[{\"entitlement\":\"unknown\"}]}",
                "{\"relyingPartyEntitlements\":[],\"active\":false}",
                "{\"relyingPartyEntitlements\":[],\"relyingPartyEaas\":[]}")) {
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
        @DisplayName("Should reject reads and writes with a missing or invalid API key")
        void shouldRejectV2ReadsAndWritesWithMissingOrInvalidApiKeys(String apiKey) throws Exception {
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
    }

    @Nested
    @DisplayName("Removed routes")
    class RemovedRoutes {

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
        @DisplayName("Should return 404 for the removed EAA instance route")
        void shouldReturnNotFoundForRemovedEaaInstanceRoute() throws Exception {
            String path = "/v2/instances/" + UUID.randomUUID() + "/eaas";

            request(patch(path)).andExpect(status().isNotFound())
                .andExpect(result -> assertInstanceOf(NoResourceFoundException.class, result.getResolvedException()));
        }
    }

    @Nested
    @DisplayName("Service references")
    class ServiceReferences {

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
    }
}
