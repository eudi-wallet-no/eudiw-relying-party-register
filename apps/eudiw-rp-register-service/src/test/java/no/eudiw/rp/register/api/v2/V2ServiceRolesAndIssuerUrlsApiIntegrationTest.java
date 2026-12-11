package no.eudiw.rp.register.api.v2;

import no.eudiw.rp.register.domain.Entitlement;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.certificates.AccessCertificate;
import no.eudiw.rp.register.domain.certificates.IssuerCertificate;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import no.eudiw.rp.register.testdata.CertificatesGenerator;
import no.eudiw.rp.register.testdata.EntityGenerator;
import no.eudiw.rp.register.testdata.TestDataGenerator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("Service roles and issuer URLs")
class V2ServiceRolesAndIssuerUrlsApiIntegrationTest extends V2ApiIntegrationTestSupport {

    @Nested
    @DisplayName("Update instance entitlements")
    class UpdateInstanceEntitlements {

        @Test
        @DisplayName("Should change instance entitlements without changing other instance data")
        void shouldChangeInstanceEntitlementsWithoutChangingOtherData() throws Exception {
            Registration registration = createRegistration();
            String firstRole = "urn:test:issuer:" + UUID.randomUUID();
            String secondRole = "urn:test:issuer:" + UUID.randomUUID();
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(firstRole, true, "Issuer"));
            secondTestEntitlement = entitlementRepository.saveAndFlush(new Entitlement(secondRole, true, "Issuer"));
            String firstUrl = "https://issuer.example.test/Issuer";
            String secondUrl = "https://second.example.test/Issuer";
            String roles = """
                {"relyingPartyEntitlements":[{"entitlement":"%s","credentialIssuerUrl":"%s"}]}
                """;
            String instancePath = registration.relyingPartyInstancePath();
            registerServiceEntitlements(registration, firstRole, secondRole);
            setServiceIssuerUrl(registration, firstRole, firstUrl);
            setServiceIssuerUrl(registration, secondRole, secondUrl);
            read(post(registration.relyingPartyServicePath() + "/instances"),
                roles.formatted(secondRole, secondUrl));
            JsonNode registered = read(patch(instancePath + "/entitlements"), roles.formatted(firstRole, firstUrl));
            assertEquals(firstUrl, registered.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());

            String changedUrl = "https://changed.example.test/Issuer";
            setServiceIssuerUrl(registration, firstRole, changedUrl);
            JsonNode updated = read(patch(instancePath + "/entitlements"), roles.formatted(firstRole, changedUrl));
            assertEquals(changedUrl, updated.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());

            JsonNode persisted = read(get(instancePath));
            assertEquals(firstRole, persisted.at("/relyingPartyEntitlements/0/entitlement").asString());
            assertEquals(changedUrl, persisted.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
            JsonNode details = read(get("/v2/registrations/" + registration.relyingPartyInstanceId()));
            assertEquals(firstRole, details.at("/relyingPartyEntitlements/0/entitlement").asString());
            assertEquals(changedUrl, details.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());

            String siblingPath = siblingInstancePath(registration);
            assertEquals(secondRole, read(get(siblingPath)).at("/relyingPartyEntitlements/0/entitlement").asString());
            assertEquals(secondUrl, read(get(siblingPath)).at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());

            read(patch(instancePath + "/entitlements"), "{\"relyingPartyEntitlements\":[]}");
            assertTrue(read(get(instancePath)).get("relyingPartyEntitlements").isEmpty());
            assertEquals(secondRole, read(get(siblingPath)).at("/relyingPartyEntitlements/0/entitlement").asString());
            assertEquals(secondUrl, read(get(siblingPath)).at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
            request(get(registration.relyingPartyServicePath()))
                .andExpect(jsonPath("$.entitlements.length()").value(2));
        }

        private String siblingInstancePath(Registration registration) throws Exception {
            for (JsonNode instanceId : read(get(registration.relyingPartyServicePath())).get("instanceIds")) {
                if (!instanceId.asString().equals(registration.relyingPartyInstanceId())) {
                    return "/v2/instances/" + instanceId.asString();
                }
            }
            throw new IllegalStateException("No sibling instance found");
        }

        @Test
        @DisplayName("Should keep inactive roles but reject changes to their issuer URLs")
        void shouldKeepInactiveRolesButRejectChangesToTheirIssuerUrls() throws Exception {
            Registration registration = createRegistration();
            String entitlementValue = "urn:test:issuer:" + UUID.randomUUID();
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer"));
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
            request(patch(instancePath + "/entitlements"),
                roles.replace("https://issuer.example.test", "https://changed.example.test"))
                .andExpect(status().isBadRequest());

            JsonNode persisted = read(get(instancePath));
            assertEquals("https://issuer.example.test", persisted.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
            assertEquals(entitlementValue, persisted.at("/relyingPartyEntitlements/0/entitlement").asString());
        }

        @Test
        @DisplayName("Should reject missing or null instance lists without deleting data")
        void shouldRejectMissingOrNullInstanceListsWithoutDeletingData() throws Exception {
            Registration registration = createRegistration();
            String entitlementValue = "urn:test:issuer:" + UUID.randomUUID();
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer"));
            registerServiceEntitlements(registration, entitlementValue);
            setServiceIssuerUrl(registration, entitlementValue, "https://issuer.example.test/Issuer");
            read(patch(registration.relyingPartyInstancePath() + "/entitlements"),
                "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + entitlementValue + "\"}]}");
            JsonNode before = read(get(registration.relyingPartyInstancePath()));

            for (String content : List.of("{}", "{\"relyingPartyEntitlements\":null}", "{\"relyingPartyEntitlements\":[null]}")) {
                request(patch(registration.relyingPartyInstancePath() + "/entitlements"), content)
                    .andExpect(status().isBadRequest());
            }
            assertEquals(before, read(get(registration.relyingPartyInstancePath())));
        }

        @Test
        @DisplayName("Should reject instance changes without authentication and changes for a missing instance")
        void shouldRejectInstanceChangesWithoutAuthenticationAndChangesForMissingInstance() throws Exception {
            Registration registration = createRegistration();
            String content = "{\"relyingPartyEntitlements\":[]}";
            String path = registration.relyingPartyInstancePath() + "/entitlements";
            JsonNode before = read(get(registration.relyingPartyInstancePath()));

            mockMvc.perform(patch(path)
                .contentType(MediaType.APPLICATION_JSON).content(content)).andExpect(status().isUnauthorized());
            mockMvc.perform(patch(path)
                .header("X-API-KEY", "invalid-api-key").contentType(MediaType.APPLICATION_JSON).content(content))
                .andExpect(status().isUnauthorized());
            request(patch("/v2/instances/" + UUID.randomUUID() + "/entitlements"), content)
                .andExpect(status().isNotFound());
            assertEquals(before, read(get(registration.relyingPartyInstancePath())));
        }

        @Test
        @DisplayName("Should edit instance entitlements under a suspended service")
        void shouldEditInstanceEntitlementsUnderASuspendedService() throws Exception {
            Registration registration = createRegistration();
            String entitlementValue = "urn:test:issuer:" + UUID.randomUUID();
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer"));
            registerServiceEntitlements(registration, entitlementValue);
            setServiceIssuerUrl(registration, entitlementValue, "https://issuer.example.test/Issuer");
            suspendService(registration.relyingPartyServiceId());
            read(patch(registration.relyingPartyInstancePath() + "/entitlements"),
                "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + entitlementValue + "\"}]}");

            JsonNode instance = read(get(registration.relyingPartyInstancePath()));
            assertTrue(instance.get("revokedAt").isNull());
            assertEquals(entitlementValue, instance.at("/relyingPartyEntitlements/0/entitlement").asString());
            assertEquals("suspended", read(get(registration.relyingPartyServicePath())).get("status").asString());
        }

        @ParameterizedTest
        @ValueSource(strings = {"http://issuer.example.test", "urn:example:issuer", "https:///issuer", "https://bad host", "issuer.example.test", "HTTPS://issuer.example.test", ""})
        @DisplayName("Should reject issuer addresses that are not HTTPS addresses with a host without changing the registration")
        void shouldRejectIssuerAddressesThatAreNotHttpsAddressesWithAHostWithoutChangingTheRegistration(String issuerUrl) throws Exception {
            Registration registration = createRegistration();
            String entitlementValue = "urn:test:issuer:" + UUID.randomUUID();
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer"));
            registerServiceEntitlements(registration, entitlementValue);
            setServiceIssuerUrl(registration, entitlementValue, "https://issuer.example.test/original");
            String content = objectMapper.writeValueAsString(Map.of(
                "relyingPartyEntitlements", List.of(Map.of("entitlement", entitlementValue, "credentialIssuerUrl", issuerUrl))));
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
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer"));
            String content = """
                {"relyingPartyEntitlements":[{"entitlement":"%s","credentialIssuerUrl":"https://issuer.example.test/Issuer"}]}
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
                "Legacy issuer", List.of(new RelyingPartyEntitlement(role)), List.of());
            var service = instance.getWalletRelyingPartyService();
            service.setCredentialIssuerUrl(role, "http://issuer.example.test");
            relyingPartyRepository.saveAndFlush(new WalletRelyingParty(
                "Legacy issuer", TestDataGenerator.generateValidOrgno(), true, List.of(service)));

            assertEquals("http://issuer.example.test", read(get("/v2/instances/" + instance.getId()))
                .at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
        }

        @ParameterizedTest
        @ValueSource(booleans = {false, true})
        @DisplayName("Should preserve certificates and their entitlement when issuer URLs change")
        void shouldPreserveCertificatesAndTheirEntitlementWhenIssuerUrlsChange(boolean revoked) throws Exception {
            Registration registration = createRegistration();
            String entitlementValue = "urn:test:issuer:" + UUID.randomUUID();
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlementValue, true, "Issuer"));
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
                {"relyingPartyEntitlements":[{"entitlement":"%s","credentialIssuerUrl":"https://issuer.example.test"}]}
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
            assertEquals(entitlementValue, persisted.at("/relyingPartyEntitlements/0/entitlement").asString());
            assertTrue(persisted.at("/relyingPartyEntitlements/0/credentialIssuerUrl").isNull());
            var persistedInstance = relyingPartyInstanceRepository.findById(instance.getId()).orElseThrow();
            var persistedEntitlement = persistedInstance.getRelyingPartyEntitlement(entitlementValue).orElseThrow();
            assertEquals(entitlementId, persistedEntitlement.getId());
            assertEquals(instance.getId(), persistedInstance.getIssuerCertificates().getFirst().getRelyingPartyInstance().getId());
            assertEquals(entitlementId, persistedInstance.getIssuerCertificates().getFirst().getEntitlement().getId());
            assertEquals(issuerCertificates, read(get(registration.relyingPartyInstancePath() + "/certificates/issuer")));
            assertEquals(accessCertificates, read(get(registration.relyingPartyInstancePath() + "/certificates/access")));
        }
    }

    @Nested
    @DisplayName("Update service roles and issuer URLs")
    class UpdateServiceRolesAndIssuerUrls {

        @Test
        @DisplayName("Should keep service URLs on instance updates and reject URL changes without other registration changes")
        void shouldKeepServiceUrlsAndRejectInstanceUrlChangesWithoutStoringOtherChanges() throws Exception {
            Registration registration = createRegistration();
            String entitlement = "urn:test:issuer:" + UUID.randomUUID();
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlement, true, "Issuer"));
            String addedRole = entitlement + ":added";
            Entitlement addedEntitlement = entitlementRepository.saveAndFlush(
                new Entitlement(addedRole, true, "Reader"));
            registerServiceEntitlements(registration, entitlement, addedRole);
            setServiceIssuerUrl(registration, entitlement, "https://issuer.example.test");

            String path = registration.relyingPartyInstancePath();
            String update = """
                {"relyingPartyEntitlements":[{"entitlement":"%s"%s}]}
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
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(entitlement, true, "Issuer"));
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
            JsonNode second = read(post(registration.relyingPartyServicePath() + "/instances"), roles);
            String secondPath = "/v2/instances/" + second.get("id").asString();
            assertEquals(issuerUrl, second.at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());
            JsonNode registry = read(get("/v2/credential-issuers"));
            assertTrue(registry.get("credential_issuer_urls").toString().contains(issuerUrl));
            assertFalse(registry.toString().contains("case.example.test"));
            assertFalse(registry.toString().contains("space.example.test"));
            request(post(registration.relyingPartyServicePath() + "/instances"),
                "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + entitlement
                    + "\",\"credentialIssuerUrl\":\"https://stale.example.test\"}]}")
                .andExpect(status().isBadRequest());
            assertEquals(2, read(get(registration.relyingPartyServicePath())).get("instanceIds").size());
            request(patch(registration.relyingPartyInstancePath() + "/revoke")).andExpect(status().isNoContent());
            assertTrue(read(get("/v2/credential-issuers")).toString().contains(issuerUrl));
            request(patch(secondPath + "/revoke")).andExpect(status().isNoContent());
            assertFalse(read(get("/v2/credential-issuers")).toString().contains(issuerUrl));
            setServiceIssuerUrl(registration, entitlement, "https://changed.example.test/Issuer");
            assertEquals("https://changed.example.test/Issuer", read(get(secondPath))
                .at("/relyingPartyEntitlements/0/credentialIssuerUrl").asString());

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
                new Entitlement("urn:test:retained", true, "Issuer"));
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
            testEntitlement = entitlementRepository.saveAndFlush(new Entitlement(role, true, "Issuer"));
            request(patch(registration.relyingPartyServicePath() + "/credential-issuer-urls"),
                "[{\"entitlement\":\"" + role + "\",\"credentialIssuerUrl\":\"https://issuer.example.test\"}]")
                .andExpect(status().isBadRequest());
            JsonNode serviceBefore = read(get(registration.relyingPartyServicePath()));
            JsonNode instanceBefore = read(get(registration.relyingPartyInstancePath()));
            assertTrue(serviceBefore.get("entitlements").isEmpty());
            String roles = "{\"relyingPartyEntitlements\":[{\"entitlement\":\"" + role + "\"}]}";

            for (var write : List.of(post(registration.relyingPartyServicePath() + "/instances"),
                put(registration.relyingPartyInstancePath()))) {
                request(write, roles).andExpect(status().isBadRequest())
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
                new Entitlement("urn:test:issuer", true, "Issuer"));

            request(patch(registration.relyingPartyServicePath() + "/entitlements"), body)
                .andExpect(status().isBadRequest());
        }
    }
}
