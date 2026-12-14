package no.eudiw.rp.register.api.v2;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("Intended use")
class IntendedUseApiIntegrationTest extends ApiIntegrationTestSupport {

    private static final String PRIVACY_STATEMENT_TYPE = "http://data.europa.eu/eudi/policy/privacy-statement";
    private static final String MDOC_INTENDED_USE = """
        {"purpose":[{"lang":"en","content":"Verify identity"}],
         "privacyPolicy":[{"type":"http://data.europa.eu/eudi/policy/privacy-statement","policyURI":"https://example.test/privacy"}],
         "credentials":[{"format":"mso_mdoc","displayName":"Driving licence",
                         "meta":{"doctype":"org.iso.18013.5.1.mDL"},
                         "claims":[{"path":["org.iso.18013.5.1","given_name"]}]}]}
        """;

    @Nested
    @DisplayName("Create intended use")
    class CreateIntendedUse {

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
    }

    @Nested
    @DisplayName("Revoke intended use")
    class RevokeIntendedUse {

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

        @Test
        @DisplayName("Should revoke an IntendedUse while the service is suspended")
        void shouldRevokeAnIntendedUseWhileTheServiceIsSuspended() throws Exception {
            Registration registration = createRegistration();
            JsonNode intendedUse = read(post(registration.intendedUsesPath()), INTENDED_USE);
            String intendedUsePath = registration.intendedUsesPath() + "/" + intendedUse.get("id").asString();
            suspendService(registration.relyingPartyServiceId());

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
    }

    @Nested
    @DisplayName("Remove intended use")
    class RemoveIntendedUse {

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
    }

    private void clearIntendedUseRevocation(Registration registration, String intendedUseId) {
        jdbcTemplate.update(
            "UPDATE wallet_relying_party_service_intended_use SET revoked_at = NULL "
                + "WHERE id = ? AND wallet_relying_party_service_id = ?",
            intendedUseId, registration.relyingPartyServiceId());
    }
}
