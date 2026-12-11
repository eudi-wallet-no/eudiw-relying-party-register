package no.eudiw.rp.register.api.v2;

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
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import no.eudiw.rp.register.testdata.CertificatesGenerator;
import no.eudiw.rp.register.testdata.EntityGenerator;
import no.eudiw.rp.register.testdata.TestDataGenerator;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("Registration details")
class V2RegistrationDetailsApiIntegrationTest extends V2ApiIntegrationTestSupport {

    @Nested
    @DisplayName("Retrieve registrations")
    class RetrieveRegistrations {

        @Test
        @DisplayName("Should require authentication and an organization number to retrieve registrations")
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
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementUri, false, "Issuer"));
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
    }

    @Nested
    @DisplayName("Search instances and services")
    class SearchInstancesAndServices {

        @Test
        @DisplayName("Should return issuer URLs with batched queries for instance search")
        void shouldReturnIssuerUrlsWithBatchedQueriesForInstanceSearch() throws Exception {
            String role = " urn:example:Issuer ";
            List<WalletRelyingPartyService> services = new ArrayList<>();
            for (int index = 0; index < 100; index++) {
                var instance = EntityGenerator.generateRelyingPartyInstance(
                    "Batch service " + index, List.of(new RelyingPartyEntitlement(role)), List.of());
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
            suspendService(suspendedService.relyingPartyServiceId());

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
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(role, true, "Issuer"));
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
            suspendService(registration.relyingPartyServiceId());

            JsonNode defaultServices = read(get("/v2/services"));
            JsonNode allServices = read(get("/v2/services").param("includeInactive", "true"));

            assertTrue(defaultServices.get("content").isEmpty());
            assertEquals(registration.relyingPartyServiceId(), allServices.at("/content/0/id").asString());
        }

        @Test
        @DisplayName("Should include suspended services when the party filter omits the inactive filter")
        void shouldIncludeSuspendedServicesWhenThePartyFilterOmitsTheInactiveFilter() throws Exception {
            Registration registration = createRegistration();
            suspendService(registration.relyingPartyServiceId());

            JsonNode services = read(get("/v2/services").param("partyId", registration.relyingPartyId()));

            assertEquals(1, services.get("content").size());
            assertEquals(registration.relyingPartyServiceId(), services.at("/content/0/id").asString());
        }

        @Test
        @DisplayName("Should exclude suspended services when the party filter requests active services")
        void shouldExcludeSuspendedServicesWhenThePartyFilterRequestsActiveServices() throws Exception {
            Registration registration = createRegistration();
            suspendService(registration.relyingPartyServiceId());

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
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(firstRole, true, "Issuer"));
            Entitlement secondEntitlement = entitlementRepository.saveAndFlush(
                new Entitlement(secondRole, true, "Reader"));
            registerServiceEntitlements(bothRoles, firstRole, secondRole);
            Registration oneRole = createRegistration();
            registerServiceEntitlements(oneRole, firstRole);

            JsonNode searchResult = read(get("/v2/services").param("requiredEntitlements", firstRole, secondRole));

            assertEquals(1, searchResult.get("content").size());
            assertEquals(bothRoles.relyingPartyServiceId(), searchResult.at("/content/0/id").asString());
            entitlementRepository.delete(secondEntitlement);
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
