package no.idporten.eudiw.rp.admin.web;

import no.idporten.eudiw.rp.admin.integrations.registerservice.ServiceStatus;
import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.service.exception.BadRequestException;
import no.idporten.eudiw.rp.admin.service.exception.NotFoundException;
import no.idporten.eudiw.rp.admin.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.admin.web.form.IntendedUseForm;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.admin.web.security.oidcusers.AuthorizedPartyAuthority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.validation.BindingResult;
import org.springframework.web.client.ResourceAccessException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@ActiveProfiles("junit")
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
@DisplayName("When managing IntendedUses")
class IntendedUseControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RelyingPartiesService relyingPartiesService;

    private RelyingPartyResource registration;

    @BeforeEach
    void setUpRegistration() {
        registration = ResourceGenerator.sampleRelyingPartyResource();
        setParents(null, ServiceStatus.ACTIVE, List.of());
    }

    private void setParents(String revokedAt, ServiceStatus serviceStatus,
                            List<RelyingPartyResource.IntendedUseDetails> intendedUses) {
        var relyingParty = new V2RegisterClient.RelyingParty(
            registration.relyingPartyId(), registration.orgno(), "Test organization", "NO",
            registration.publicSector(), null, List.of(), List.of(), List.of(), List.of(),
            null, List.of(), List.of(), List.of(), null, null, revokedAt);
        var service = new V2RegisterClient.ServiceSummary(
            registration.relyingPartyServiceId(), registration.relyingPartyId(), registration.tradeName(),
            "urn:test:service", null, List.of(), List.of(), null, null,
            List.of(), List.of(), List.of(), false, List.of(), List.of(), serviceStatus);
        when(relyingPartiesService.getRelyingPartyInformation(registration.relyingPartyId())).thenReturn(relyingParty);
        when(relyingPartiesService.getService(registration.relyingPartyServiceId())).thenReturn(service);
        when(relyingPartiesService.getIntendedUses(registration.relyingPartyServiceId())).thenReturn(intendedUses);
    }

    private String createPath() {
        return "/relying-parties/" + registration.relyingPartyId() + "/services/"
            + registration.relyingPartyServiceId() + "/purposes/create";
    }

    private String detailsPath(UUID intendedUseId) {
        return "/relying-parties/" + registration.relyingPartyId() + "/services/"
            + registration.relyingPartyServiceId() + "/purposes/" + intendedUseId;
    }

    private String revokePath(UUID intendedUseId) {
        return "/relying-parties/" + registration.relyingPartyId() + "/services/"
            + registration.relyingPartyServiceId() + "/purposes/" + intendedUseId + "/revoke";
    }

    private RelyingPartyResource.IntendedUseDetails intendedUse(UUID id, String revokedAt) {
        return new RelyingPartyResource.IntendedUseDetails(id, "urn:test:age-verification", null,
            revokedAt, List.of(), List.of(),
            List.of(new RelyingPartyResource.CredentialDetails("dc+sd-jwt", Map.of(), List.of(), "Test")));
    }

    @Nested
    @DisplayName("Viewing an IntendedUse")
    class Details {

        @Test
        @DisplayName("Should show purpose details before revocation for an active purpose")
        void shouldShowPurposeDetailsBeforeRevocationForAnActivePurpose() throws Exception {
            UUID intendedUseId = UUID.randomUUID();
            String returnUrl = "/search?orgno=" + registration.orgno();
            setParents(null, ServiceStatus.ACTIVE, List.of(intendedUse(intendedUseId, null)));

            MvcResult result = mockMvc.perform(get(detailsPath(intendedUseId)).param("returnUrl", returnUrl))
                .andExpectAll(status().isOk(),
                    view().name("intended_use_detail_view"),
                    model().attribute("searchUrlAttr", returnUrl))
                .andReturn();
            String html = result.getResponse().getContentAsString();
            int detailsHeadingIndex = html.indexOf("Om føremålet");
            int revocationHeadingIndex = html.indexOf("Revokasjon av føremålet");

            assertAll(
                () -> assertTrue(detailsHeadingIndex >= 0),
                () -> assertTrue(revocationHeadingIndex > detailsHeadingIndex),
                () -> assertFalse(html.contains("<div class=\"ds-alert\" data-color=\"info\">")),
                () -> assertTrue(html.contains(
                    "Føremålet gjeld alle instansane til tenesta. Når du revokerer det, kan ingen av dei bruke det.")),
                () -> assertTrue(html.contains("Revoker føremålet")),
                () -> assertTrue(html.contains(revokePath(intendedUseId))),
                () -> assertTrue(html.contains("confirm_revocation-")));
        }

        @Test
        @DisplayName("Should hide the revocation section for an already revoked purpose")
        void shouldHideTheRevocationSectionForAnAlreadyRevokedPurpose() throws Exception {
            UUID intendedUseId = UUID.randomUUID();
            setParents(null, ServiceStatus.ACTIVE, List.of(intendedUse(intendedUseId, "2026-01-01")));

            MvcResult result = mockMvc.perform(get(detailsPath(intendedUseId)))
                .andExpect(status().isOk())
                .andReturn();
            String html = result.getResponse().getContentAsString();

            assertAll(
                () -> assertTrue(html.contains("Revokert")),
                () -> assertFalse(html.contains("Revokasjon av føremålet")),
                () -> assertFalse(html.contains("Føremålet er allereie revokert.")),
                () -> assertFalse(html.contains("Revoker føremålet")));
        }

        @ParameterizedTest
        @CsvSource({"2026-01-01,ACTIVE", ",REVOKED"})
        @DisplayName("Should offer revocation for an active purpose under a revoked relying party or service")
        void shouldOfferRevocationForAnActivePurposeUnderARevokedRelyingPartyOrService(
            String revokedAt, ServiceStatus serviceStatus
        ) throws Exception {
            UUID intendedUseId = UUID.randomUUID();
            setParents(revokedAt, serviceStatus, List.of(intendedUse(intendedUseId, null)));

            MvcResult result = mockMvc.perform(get(detailsPath(intendedUseId)))
                .andExpect(status().isOk())
                .andReturn();
            String html = result.getResponse().getContentAsString();

            assertAll(
                () -> assertTrue(html.contains("Revokasjon av føremålet")),
                () -> assertTrue(html.contains("Revoker føremålet")),
                () -> assertTrue(html.contains(revokePath(intendedUseId))),
                () -> assertFalse(html.contains("Du kan ikkje revokera føremålet")));
        }

        @Test
        @DisplayName("Should show the revocation action for a suspended service")
        void shouldShowTheRevocationActionForASuspendedService() throws Exception {
            UUID intendedUseId = UUID.randomUUID();
            setParents(null, ServiceStatus.SUSPENDED, List.of(intendedUse(intendedUseId, null)));

            MvcResult result = mockMvc.perform(get(detailsPath(intendedUseId)))
                .andExpect(status().isOk())
                .andReturn();
            String html = result.getResponse().getContentAsString();

            assertAll(
                () -> assertTrue(html.contains("Revokasjon av føremålet")),
                () -> assertTrue(html.contains("Revoker føremålet")),
                () -> assertFalse(html.contains("Du kan ikkje revokera føremålet")));
        }

        @Test
        @DisplayName("Should reject a purpose that does not belong to the selected service")
        void shouldRejectAPurposeThatDoesNotBelongToTheSelectedService() throws Exception {
            mockMvc.perform(get(detailsPath(UUID.randomUUID())))
                .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("Should deny purpose details to another organisation")
        void shouldDenyPurposeDetailsToAnotherOrganisation() throws Exception {
            UUID intendedUseId = UUID.randomUUID();
            String otherOrgno = "991825827".equals(registration.orgno()) ? "123456785" : "991825827";
            var unauthorizedUser = user("employee").authorities(
                new SimpleGrantedAuthority("ROLE_USER"),
                new AuthorizedPartyAuthority(otherOrgno, "Other organisation", false));

            mockMvc.perform(get(detailsPath(intendedUseId)).with(unauthorizedUser))
                .andExpect(status().isNotFound());

            verify(relyingPartiesService, never()).getIntendedUses(any());
        }
    }

    @Nested
    @DisplayName("Revoking an IntendedUse")
    class Revocation {
        private final UUID intendedUseId = new UUID(0, 2170);
        private final RelyingPartyResource.IntendedUseDetails intendedUse =
            new RelyingPartyResource.IntendedUseDetails(intendedUseId, "urn:test:age-verification",
                "2026-01-01", null,
                List.of(new RelyingPartyResource.MultiLangStringDetails("en", "Verify age")), List.of(),
                List.of(new RelyingPartyResource.CredentialDetails("dc+sd-jwt", Map.of(), List.of(), "Test")));

        @BeforeEach
        void setUpActiveParents() {
            setParents(null, ServiceStatus.ACTIVE, List.of(intendedUse));
        }

        @ParameterizedTest
        @ValueSource(booleans = {false, true})
        @DisplayName("Should revoke the selected IntendedUse and show its name for an admin or the owning organisation")
        void shouldRevokeTheSelectedIntendedUseAndShowItsNameForAnAdminOrTheOwningOrganisation(boolean selfService) throws Exception {
            var request = revokeRequest().param("returnUrl", "/search?orgno=" + registration.orgno());

            if (selfService) {
                request.with(user("employee").authorities(new SimpleGrantedAuthority("ROLE_USER"),
                    new AuthorizedPartyAuthority(registration.orgno(), "Owner", false)));
            }

            mockMvc.perform(request).andExpectAll(status().is3xxRedirection(),
                redirectedUrl("/relying-parties/" + registration.relyingPartyId() + "/services/"
                    + registration.relyingPartyServiceId() + "?returnUrl=%2Fsearch%3Forgno%3D" + registration.orgno()),
                flash().attribute("intendedUseSuccess", "Føremålet «Verify age» er revokert."));
            verify(relyingPartiesService).revokeIntendedUse(registration.relyingPartyServiceId(), intendedUseId);
        }

        @ParameterizedTest
        @ValueSource(booleans = {false, true})
        @DisplayName("Should reject revocation outside the authorised organisation or without organisation authority")
        void shouldRejectRevocationOutsideTheAuthorisedOrganisationOrWithoutOrganisationAuthority(boolean wrongOrganisation) throws Exception {
            var employee = wrongOrganisation
                ? user("employee").authorities(new SimpleGrantedAuthority("ROLE_USER"),
                    new AuthorizedPartyAuthority("000000000", "Other organisation", false))
                : user("employee").roles("USER");

            mockMvc.perform(revokeRequest().with(employee)).andExpect(status().isNotFound());
            verify(relyingPartiesService, never()).revokeIntendedUse(any(), any());
        }

        @Test
        @DisplayName("Should reject an IntendedUse that does not belong to the selected service")
        void shouldRejectAnIntendedUseThatDoesNotBelongToTheSelectedService() throws Exception {
            mockMvc.perform(post(revokePath(new UUID(0, 42)))
                .with(csrf())).andExpect(status().isNotFound());
            verify(relyingPartiesService, never()).revokeIntendedUse(any(), any());
        }

        @ParameterizedTest
        @CsvSource({"2026-01-02,ACTIVE", ",REVOKED"})
        @DisplayName("Should revoke an IntendedUse that is still active under a revoked relying party or service")
        void shouldRevokeAnIntendedUseThatIsStillActiveUnderARevokedRelyingPartyOrService(
            String revokedAt, ServiceStatus serviceStatus
        ) throws Exception {
            setParents(revokedAt, serviceStatus, List.of(intendedUse));

            mockMvc.perform(revokeRequest()).andExpectAll(status().is3xxRedirection(),
                flash().attribute("intendedUseSuccess", "Føremålet «Verify age» er revokert."));
            verify(relyingPartiesService).revokeIntendedUse(registration.relyingPartyServiceId(), intendedUseId);
        }

        @Test
        @DisplayName("Should revoke the selected IntendedUse when the service is suspended")
        void shouldRevokeTheSelectedIntendedUseWhenTheServiceIsSuspended() throws Exception {
            setParents(null, ServiceStatus.SUSPENDED, List.of(intendedUse));

            mockMvc.perform(revokeRequest()).andExpect(status().is3xxRedirection());
            verify(relyingPartiesService).revokeIntendedUse(registration.relyingPartyServiceId(), intendedUseId);
        }

        @Test
        @DisplayName("Should require authentication for revocation")
        void shouldRequireAuthenticationForRevocation() throws Exception {
            mockMvc.perform(revokeRequest().with(anonymous())).andExpect(status().is3xxRedirection());
            verify(relyingPartiesService, never()).revokeIntendedUse(any(), any());
        }

        @Test
        @DisplayName("Should show rejection without success when the register rejects a stale revocation")
        void shouldShowRejectionWithoutSuccessWhenTheRegisterRejectsAStaleRevocation() throws Exception {
            doThrow(new BadRequestException("IntendedUse is already revoked"))
                .when(relyingPartiesService).revokeIntendedUse(any(), any());

            mockMvc.perform(revokeRequest()).andExpectAll(status().isBadRequest(), view().name("error/bad_request"),
                flash().attributeCount(0), model().attributeDoesNotExist("intendedUseSuccess"));
            verify(relyingPartiesService).revokeIntendedUse(registration.relyingPartyServiceId(), intendedUseId);
        }

        @Test
        @DisplayName("Should ask the user to check status without showing success when revocation is unconfirmed")
        void shouldAskTheUserToCheckStatusWithoutShowingSuccessWhenRevocationIsUnconfirmed() throws Exception {
            doThrow(new ResourceAccessException("Response lost"))
                .when(relyingPartiesService).revokeIntendedUse(any(), any());

            mockMvc.perform(revokeRequest()).andExpectAll(status().isInternalServerError(),
                view().name("error/5xx"), flash().attributeCount(0),
                model().attributeDoesNotExist("intendedUseSuccess"),
                model().attribute("writeOutcomeMessage",
                    "Vi kan ikkje stadfeste om føremålet er revokert. Kontroller statusen på føremålet før du prøver igjen."));
        }

        private MockHttpServletRequestBuilder revokeRequest() {
            return post(revokePath(intendedUseId)).with(csrf());
        }
    }

    @Test
    @DisplayName("Should return one empty manual proof when the user has access to the registration")
    void shouldReturnOneEmptyManualProofWhenTheUserHasAccessToTheRegistration() throws Exception {
        var result = mockMvc.perform(get(createPath()))
            .andExpectAll(status().isOk(), view().name("intended_use_form_view"),
                model().attribute("relyingPartyId", registration.relyingPartyId()),
                model().attribute("serviceId", registration.relyingPartyServiceId()),
                model().attributeHasNoErrors("intendedUseForm"))
            .andReturn();

        var form = submittedForm(result);
        String html = result.getResponse().getContentAsString();
        assertEquals(1, form.getCredentials().size());
        assertCredentialValues(form.getCredentials().getFirst(), null, null, null);
        assertTrue(html.contains("<div class=\"ds-alert\" data-color=\"info\">"));
        assertTrue(html.contains("Føremålet gjeld tenesta og alle instansane hennar."));
        verify(relyingPartiesService, never()).createIntendedUse(any(), any());
    }

    @Test
    @DisplayName("Should display the privacy statement as the selected policy type")
    void shouldDisplayThePrivacyStatementAsTheSelectedPolicyType() throws Exception {
        var result = mockMvc.perform(get(createPath()))
            .andExpect(status().isOk())
            .andReturn();

        assertEquals(1, submittedForm(result).getPrivacyPolicyTypes().size());
        String html = result.getResponse().getContentAsString();
        assertTrue(html.contains("id=\"privacyPolicyType\""));
        assertTrue(html.contains("value=\"http://data.europa.eu/eudi/policy/privacy-statement\" selected=\"selected\""));
        assertTrue(html.contains(">Personvernerklæring</option>"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "PrivacyPolicy", "http://data.europa.eu/eudi/policy/privacy-policy"})
    @DisplayName("Should reject an unsupported policy type without saving the intended use")
    void shouldRejectAnUnsupportedPolicyTypeWithoutSavingTheIntendedUse(String invalidType) throws Exception {
        mockMvc.perform(manualSubmission().with(submission -> {
                submission.setParameter("privacyPolicyType", invalidType);
                return submission;
            }))
            .andExpectAll(status().isOk(), view().name("intended_use_form_view"),
                model().attributeHasFieldErrors("intendedUseForm", "privacyPolicyType"));

        verify(relyingPartiesService, never()).createIntendedUse(any(), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("Should deny access when the user lacks access to the registration organization")
    void shouldDenyAccessWhenTheUserLacksAccessToTheRegistrationOrganization(boolean hasOtherOrganization) throws Exception {
        var unauthorizedUser = user("employee").roles("USER");
        if (hasOtherOrganization) {
            String otherOrgno = "991825827".equals(registration.orgno()) ? "123456785" : "991825827";
            unauthorizedUser.authorities(new SimpleGrantedAuthority("ROLE_USER"),
                new AuthorizedPartyAuthority(otherOrgno, "Other organization", false));
        }

        mockMvc.perform(get(createPath()).with(unauthorizedUser))
            .andExpect(status().isNotFound());
        mockMvc.perform(manualSubmission().with(unauthorizedUser))
            .andExpect(status().isNotFound());

        verify(relyingPartiesService, never()).createIntendedUse(any(), any());
    }

    @Test
    @DisplayName("Should reject creating an IntendedUse when the service belongs to another relying party")
    void shouldRejectCreatingAnIntendedUseWhenTheServiceBelongsToAnotherRelyingParty() throws Exception {
        var otherPartyId = UUID.randomUUID();
        when(relyingPartiesService.getRelyingPartyInformation(otherPartyId)).thenReturn(
            new V2RegisterClient.RelyingParty(otherPartyId, registration.orgno(), "Other", "NO",
                false, null, List.of(), List.of(), List.of(), List.of()));

        mockMvc.perform(get("/relying-parties/" + otherPartyId + "/services/"
                + registration.relyingPartyServiceId() + "/purposes/create"))
            .andExpect(status().isNotFound());
        verify(relyingPartiesService, never()).createIntendedUse(any(), any());
    }

    @Test
    @DisplayName("Should save all manual proofs using only permitted fields")
    void shouldSaveAllManualProofsUsingOnlyPermittedFields() throws Exception {
        mockMvc.perform(manualSubmission()
                .param("returnUrl", "/search?orgno=991825827")
                .with(submission -> {
                    submission.setParameter("credentials[0].name", " Norsk ID-bevis ");
                    submission.setParameter("credentials[0].vct", " urn:example:norsk-id ");
                    submission.setParameter("credentials[0].claimPaths", "[\"given_name\"]\r\n[\"family_name\"]");
                    return submission;
                })
                .param("credentials[0].format", "dc+sd-jwt")
                .param("credentials[0].definitionId", "urn:test:ignored")
                .param("credentials[1].name", "Aldersbevis")
                .param("credentials[1].vct", "urn:example:age")
                .param("credentials[1].claimPaths", "[\"age_over_18\"]"))
            .andExpectAll(status().is3xxRedirection(),
                redirectedUrl("/relying-parties/" + registration.relyingPartyId() + "/services/"
                    + registration.relyingPartyServiceId() + "?returnUrl=%2Fsearch%3Forgno%3D991825827"));

        var requestCaptor = ArgumentCaptor.forClass(V2RegisterClient.CreateIntendedUseRequest.class);
        verify(relyingPartiesService).createIntendedUse(eq(registration.relyingPartyServiceId()), requestCaptor.capture());
        var request = requestCaptor.getValue();
        assertEquals(List.of(new V2RegisterClient.IntendedUsePurpose("nn", "Identifisere brukaren")), request.purpose());
        assertEquals(List.of(new V2RegisterClient.IntendedUsePolicy(
            "http://data.europa.eu/eudi/policy/privacy-statement", "https://example.test/privacy")), request.privacyPolicy());
        assertEquals(2, request.credentials().size());
        assertEquals("Norsk ID-bevis", request.credentials().getFirst().displayName());
        assertEquals(Map.of("vct_values", List.of("urn:example:norsk-id")), request.credentials().getFirst().meta());
        assertEquals(List.of(Map.of("path", List.of("given_name")), Map.of("path", List.of("family_name"))),
            request.credentials().getFirst().claims());
        assertEquals("Aldersbevis", request.credentials().get(1).displayName());
        assertEquals(Map.of("vct_values", List.of("urn:example:age")), request.credentials().get(1).meta());
        assertEquals(List.of(Map.of("path", List.of("age_over_18"))), request.credentials().get(1).claims());
        assertTrue(request.credentials().stream().allMatch(credential -> "dc+sd-jwt".equals(credential.format())));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "not json", "[]", "{}", "null", "[true]", "[{}]", "[[]]", "[-1]", "[1.0]", "[1e0]", "[\" \"]",
        "[\"name\"] []", "[\"name\"]\n\n[\"age\"]"
    })
    @DisplayName("Should keep all manual proofs without saving when a later DCQL path is invalid")
    void shouldKeepAllManualProofsWithoutSavingWhenALaterDcqlPathIsInvalid(String invalidPath) throws Exception {
        var result = mockMvc.perform(manualSubmission()
                .param("credentials[1].name", "Aldersbevis")
                .param("credentials[1].vct", "urn:example:age")
                .param("credentials[1].claimPaths", invalidPath)
                .param("credentials[1].definitionId", "urn:test:ignored"))
            .andExpectAll(status().isOk(), view().name("intended_use_form_view"),
                model().attributeHasFieldErrors("intendedUseForm", "credentials[1].claimPaths"))
            .andReturn();

        var form = submittedForm(result);
        assertEquals(2, form.getCredentials().size());
        assertCredentialValues(form.getCredentials().getFirst(), "Norsk ID-bevis", "urn:example:norsk-id", "[\"given_name\"]");
        assertCredentialValues(form.getCredentials().get(1), "Aldersbevis", "urn:example:age", invalidPath);
        assertPurposeAndPrivacyPolicy(form);
        var errors = bindingResult(result);
        assertFalse(errors.getFieldError("credentials[1].claimPaths").getDefaultMessage().isBlank());
        assertTrue(List.of(errors.getSuppressedFields()).containsAll(
            List.of("credentials[1].definitionId")));
        verify(relyingPartiesService, never()).createIntendedUse(any(), any());
    }

    @ParameterizedTest
    @CsvSource({"notFound,inactive", "badRequest,rejected"})
    @DisplayName("Should keep manual input with an error when the register rejects saving")
    void shouldKeepManualInputWithAnErrorWhenTheRegisterRejectsSaving(String rejection, String errorCode) throws Exception {
        RuntimeException serviceException = "notFound".equals(rejection)
            ? new NotFoundException("not found") : new BadRequestException("rejected");
        doThrow(serviceException)
            .when(relyingPartiesService).createIntendedUse(eq(registration.relyingPartyServiceId()), any());

        var result = mockMvc.perform(manualSubmission())
            .andExpectAll(status().isOk(), view().name("intended_use_form_view"))
            .andReturn();

        var error = bindingResult(result).getGlobalError();
        assertNotNull(error);
        assertEquals(errorCode, error.getCode());
        assertFalse(error.getDefaultMessage().isBlank());
        var form = submittedForm(result);
        assertCredentialValues(form.getCredentials().getFirst(), "Norsk ID-bevis", "urn:example:norsk-id", "[\"given_name\"]");
        assertPurposeAndPrivacyPolicy(form);
        verify(relyingPartiesService).createIntendedUse(eq(registration.relyingPartyServiceId()), any());
    }

    @ParameterizedTest
    @CsvSource({
        "credentials[0].name,credentials[0].name", "credentials[0].vct,credentials[0].vct",
        "credentials[0].claimPaths,credentials[0].claimPaths", "purpose[0].lang,purpose",
        "purpose[0].content,purpose", "privacyPolicyUri,privacyPolicyUri"
    })
    @DisplayName("Should identify a missing value without saving")
    void shouldIdentifyAMissingValueWithoutSaving(String field, String errorField) throws Exception {
        mockMvc.perform(manualSubmission().with(submission -> {
                submission.setParameter(field, " ");
                return submission;
            }))
            .andExpectAll(status().isOk(), view().name("intended_use_form_view"),
                model().attributeHasFieldErrors("intendedUseForm", errorField));

        verify(relyingPartiesService, never()).createIntendedUse(any(), any());
    }

    @Test
    @DisplayName("Should reject a request without a manual proof")
    void shouldRejectARequestWithoutAManualProof() throws Exception {
        mockMvc.perform(post(createPath()).with(csrf())
                .param("purpose[0].lang", "nn")
                .param("purpose[0].content", "Identifisere brukaren")
                .param("privacyPolicyUri", "https://example.test/privacy"))
            .andExpectAll(status().isOk(), view().name("intended_use_form_view"),
                model().attributeHasFieldErrors("intendedUseForm", "credentials"));

        verify(relyingPartiesService, never()).createIntendedUse(any(), any());
    }

    @Test
    @DisplayName("Should save mdoc and SD-JWT credentials with their selected formats and metadata")
    void shouldSaveMdocAndSdJwtCredentialsWithTheirSelectedFormatsAndMetadata() throws Exception {
        mockMvc.perform(manualSubmission()
                .param("credentials[1].format", "mso_mdoc")
                .param("credentials[1].name", "Driving licence")
                .param("credentials[1].doctype", " org.iso.18013.5.1.mDL ")
                .param("credentials[1].claimPaths",
                    "[\"org.iso.18013.5.1\", \"given_name\"]\n[\"org.iso.18013.5.1\", \"family_name\"]"))
            .andExpectAll(
                status().is3xxRedirection(),
                redirectedUrl("/relying-parties/" + registration.relyingPartyId() + "/services/"
                    + registration.relyingPartyServiceId() + "?returnUrl=%2Fsearch"));

        var requestCaptor = ArgumentCaptor.forClass(V2RegisterClient.CreateIntendedUseRequest.class);
        verify(relyingPartiesService).createIntendedUse(eq(registration.relyingPartyServiceId()), requestCaptor.capture());
        var credentials = requestCaptor.getValue().credentials();
        assertEquals(2, credentials.size());
        assertEquals("dc+sd-jwt", credentials.getFirst().format());
        assertEquals(Map.of("vct_values", List.of("urn:example:norsk-id")), credentials.getFirst().meta());
        assertEquals(List.of(Map.of("path", List.of("given_name"))), credentials.getFirst().claims());
        assertEquals("mso_mdoc", credentials.get(1).format());
        assertEquals("Driving licence", credentials.get(1).displayName());
        assertEquals(Map.of("doctype", "org.iso.18013.5.1.mDL"), credentials.get(1).meta());
        assertEquals(List.of(Map.of("path", List.of("org.iso.18013.5.1", "given_name")),
            Map.of("path", List.of("org.iso.18013.5.1", "family_name"))), credentials.get(1).claims());
    }

    @ParameterizedTest
    @CsvSource(value = {
        "doctype| |doctype", "format|forged|format",
        "claimPaths|[\"namespace\"]|claimPaths",
        "claimPaths|[\"namespace\",\"name\",\"extra\"]|claimPaths",
        "claimPaths|[\"namespace\",0]|claimPaths",
        "claimPaths|[null,\"name\"]|claimPaths",
        "claimPaths|[\"namespace\",\" \"]|claimPaths",
        "claimPaths|[\" \",\"name\"]|claimPaths"
    }, delimiter = '|')
    @DisplayName("Should retain all submitted values with a field error and not save invalid mdoc input")
    void shouldRetainAllSubmittedValuesWithAFieldErrorAndNotSaveInvalidMdocInput(
        String field, String invalidValue, String errorField
    ) throws Exception {
        var result = mockMvc.perform(manualSubmission()
                .param("credentials[1].format", "mso_mdoc")
                .param("credentials[1].name", "Driving licence")
                .param("credentials[1].vct", "urn:example:retained")
                .param("credentials[1].doctype", "org.iso.18013.5.1.mDL")
                .param("credentials[1].claimPaths", "[\"org.iso.18013.5.1\",\"given_name\"]")
                .with(submission -> {
                    submission.setParameter("credentials[1]." + field, invalidValue == null ? "" : invalidValue);
                    return submission;
                }))
            .andExpectAll(status().isOk(), view().name("intended_use_form_view"),
                model().attributeHasFieldErrors("intendedUseForm", "credentials[1]." + errorField))
            .andReturn();

        var form = submittedForm(result);
        var credential = form.getCredentials().get(1);
        assertEquals(2, form.getCredentials().size());
        assertCredentialValues(form.getCredentials().getFirst(), "Norsk ID-bevis", "urn:example:norsk-id", "[\"given_name\"]");
        assertEquals("Driving licence", credential.getName());
        assertEquals("urn:example:retained", credential.getVct());
        assertEquals("format".equals(field) ? invalidValue : "mso_mdoc", credential.getFormat());
        assertEquals("doctype".equals(field) ? null : "org.iso.18013.5.1.mDL", credential.getDoctype());
        assertEquals("claimPaths".equals(field) ? invalidValue : "[\"org.iso.18013.5.1\",\"given_name\"]",
            credential.getClaimPaths());
        assertPurposeAndPrivacyPolicy(form);
        assertFalse(bindingResult(result)
            .getFieldError("credentials[1]." + errorField)
            .getDefaultMessage()
            .isBlank());
        verify(relyingPartiesService, never()).createIntendedUse(any(), any());
    }

    private MockHttpServletRequestBuilder manualSubmission() {
        return post(createPath()).with(csrf())
            .param("purpose[0].lang", "nn")
            .param("purpose[0].content", "Identifisere brukaren")
            .param("privacyPolicyType", "http://data.europa.eu/eudi/policy/privacy-statement")
            .param("privacyPolicyUri", "https://example.test/privacy")
            .param("credentials[0].name", "Norsk ID-bevis")
            .param("credentials[0].vct", "urn:example:norsk-id")
            .param("credentials[0].claimPaths", "[\"given_name\"]");
    }

    private static void assertCredentialValues(IntendedUseForm.Credential credential, String name, String vct, String paths) {
        assertEquals(name, credential.getName());
        assertEquals(vct, credential.getVct());
        assertEquals(paths, credential.getClaimPaths());
    }

    private static void assertPurposeAndPrivacyPolicy(IntendedUseForm form) {
        assertEquals(1, form.getPurpose().size());
        assertEquals("nn", form.getPurpose().getFirst().getLang());
        assertEquals("Identifisere brukaren", form.getPurpose().getFirst().getContent());
        assertEquals("https://example.test/privacy", form.getPrivacyPolicyUri());
    }

    private static BindingResult bindingResult(MvcResult result) {
        return (BindingResult) result.getModelAndView().getModel()
            .get(BindingResult.MODEL_KEY_PREFIX + "intendedUseForm");
    }

    private static IntendedUseForm submittedForm(MvcResult result) {
        return (IntendedUseForm) result.getModelAndView().getModel().get("intendedUseForm");
    }
}
