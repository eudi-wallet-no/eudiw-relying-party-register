package no.idporten.eudiw.rp.admin.web;

import no.idporten.eudiw.rp.admin.integrations.registerservice.ServiceStatus;
import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.admin.web.controllers.DetailedViewController;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyEntitlementResource;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.admin.web.search.resultsview.RelyingPartyCertificateSummaryBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("junit")
@DisplayName("When using the RP detailed view controller")
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
public class DetailedViewControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RelyingPartyCertificateSummaryBuilder relyingPartyCertificateSummaryBuilder;

    @SuppressWarnings("unused")
    @MockitoBean
    private RelyingPartiesService mockRelyingPartiesService;

    @ParameterizedTest
    @ValueSource(strings = {"https://example.org", "//example.org", "javascript:alert(1)", "/search/other"})
    @DisplayName("Should return to search instead of an untrusted destination")
    void shouldReturnToSearchInsteadOfUntrustedDestination(String returnUrl) throws Exception {
        var relyingPartyResource = ResourceGenerator.generateRelyingPartyResource();
        when(mockRelyingPartiesService.get(relyingPartyResource.id())).thenReturn(relyingPartyResource);

        mockMvc.perform(get("/details/" + relyingPartyResource.id()).param("returnUrl", returnUrl))
            .andExpectAll(status().isOk(), content().string(containsString("href=\"/search\"")));
    }

    @Nested
    @DisplayName("when GET'ing the /details endpoint for a given RP ID ...")
    class DetailsEndpointGetTests {
        @Test
        @DisplayName("then the correct view with the correct RP and certificates is loaded")
        public void testCorrectViewAndModelAttributes()
            throws Exception {
            RelyingPartyResource relyingPartyResource =
                ResourceGenerator.generateRelyingPartyResource();
            UUID relyingPartyInstanceId = relyingPartyResource.id();

            when(mockRelyingPartiesService.get(relyingPartyInstanceId)).thenReturn(relyingPartyResource);

            var expectedAccessCerts =
                relyingPartyResource.accessCertificates()
                          .stream()
                          .map(relyingPartyCertificateSummaryBuilder::build)
                          .toList();
            var expectedIssuerCerts =
                relyingPartyResource.issuerCertificates()
                          .stream()
                          .map(relyingPartyCertificateSummaryBuilder::build)
                          .toList();

            mockMvc.perform(get("/details/" + relyingPartyInstanceId))
                   .andExpect(status().isOk())
                   .andExpect(view().name("details_view"))
                   .andExpect(content().string(containsString("href=\"/search\"")))
                   .andExpect(content().string(containsString("Ikkje registrert.")))
                   .andExpect(model().attribute(
                       DetailedViewController.DETAILED_VIEW_DATA_ATTR, relyingPartyResource))
                   .andExpect(model().attribute(DetailedViewController.ACCESS_CERTIFICATE_SUMMARIES_ATTR, expectedAccessCerts))
                   .andExpect(model().attribute(DetailedViewController.ISSUER_CERTIFICATE_SUMMARIES_ATTR, expectedIssuerCerts));

            verify(mockRelyingPartiesService).get(eq(relyingPartyInstanceId));
        }

        @Test
        @DisplayName("Should show unregistered for an issuer without a URL")
        void shouldShowUnregisteredForIssuerWithoutUrl() throws Exception {
            var relyingPartyResource = ResourceGenerator.generateRelyingPartyResource();
            var issuerWithoutUrl = new RelyingPartyEntitlementResource("urn:issuer", "Issuer", null);
            relyingPartyResource = relyingPartyResource.withRelyingPartyEntitlements(List.of(issuerWithoutUrl));
            when(mockRelyingPartiesService.get(relyingPartyResource.id())).thenReturn(relyingPartyResource);

            mockMvc.perform(get("/details/" + relyingPartyResource.id()))
                .andExpectAll(status().isOk(), content().string(org.hamcrest.Matchers.matchesPattern(
                    "(?s).*<td>Issuer</td>\\s*<td>Ikkje registrert\\.</td>.*")));
        }
    }

    @Nested
    @DisplayName("when viewing the administration hierarchy")
    class AdministrationHierarchyTests {

        private static final String RETURN_URL = "/search?name=MinID&page=2";

        @Test
        @DisplayName("Should show full relying party information with an edit button on the relying party overview")
        void shouldShowFullRelyingPartyInformationWithAnEditButtonOnTheRelyingPartyOverview() throws Exception {
            var registration = arrangeHierarchy();

            var overview = html(partyPath(registration));

            assertAll(
                () -> assertTrue(overview.contains(registration.orgno())),
                () -> assertTrue(overview.contains("Party trade name")),
                () -> assertTrue(overview.contains("https://example.test/info")),
                () -> assertTrue(overview.contains("EUID: NO-123")),
                () -> assertTrue(overview.contains("Datatilsynet")),
                () -> assertTrue(overview.contains("https://registry.example.test/wrp")),
                () -> assertTrue(overview.contains("/relying-party/edit/" + registration.relyingPartyId())),
                () -> assertFalse(overview.contains("<th scope=\"col\">Føremål</th>")),
                () -> assertFalse(overview.contains("Sjå detaljar")));
        }

        @Test
        @DisplayName("Should show service information under the correct tabs")
        void shouldShowServiceInformationUnderTheCorrectTabs() throws Exception {
            var registration = arrangeHierarchy();
            var servicePath = servicePath(registration);

            var overview = html(servicePath);
            int generalPanelStart = overview.indexOf("<div id=\"about\">");
            int configurationPanelStart = overview.indexOf("<div id=\"configuration\">");
            assertTrue(generalPanelStart >= 0 && configurationPanelStart > generalPanelStart);

            var generalPanel = overview.substring(generalPanelStart, configurationPanelStart);
            var configurationPanel = overview.substring(configurationPanelStart);
            assertAll(
                () -> assertTrue(overview.contains("href=\"#about\"")),
                () -> assertTrue(overview.contains(">Generelt</a>")),
                () -> assertTrue(overview.contains("href=\"#configuration\"")),
                () -> assertTrue(overview.contains(">Konfigurasjon</a>")),
                () -> assertTrue(overview.contains("/css/simple_tabs-")),
                () -> assertTrue(overview.contains("/js/simple_tabs-")),
                () -> assertTrue(generalPanel.contains("Om tenesta")),
                () -> assertTrue(generalPanel.contains("Instansar")),
                () -> assertFalse(generalPanel.contains("Roller og utstedar-URL-ar")),
                () -> assertFalse(generalPanel.contains("Føremål")),
                () -> assertTrue(configurationPanel.contains("Roller og utstedar-URL-ar")),
                () -> assertTrue(configurationPanel.contains("Føremål")),
                () -> assertFalse(configurationPanel.contains("Om tenesta")),
                () -> assertFalse(configurationPanel.contains("Instansar")),
                () -> assertTrue(overview.contains("service-1")),
                () -> assertTrue(overview.contains("en: Service description")),
                () -> assertTrue(overview.contains(servicePath + "/purposes/create")),
                () -> assertTrue(overview.contains("service@example.test")),
                () -> assertTrue(overview.matches(
                    "(?s).*Tenesta nyttar mellomledd</th>\\s*<td>\\s*<span>Nei</span>.*")),
                () -> assertFalse(overview.contains("Instansane vel mellom rollene til tenesta.")),
                () -> assertFalse(overview.contains("Føremåla gjeld alle instansane til tenesta.")),
                () -> assertFalse(overview.contains("Kvar instans har eigne roller og sertifikat.")),
                () -> assertTrue(overview.contains(servicePath + "/edit")),
                () -> assertTrue(overview.contains(servicePath + "/credential-issuer-urls/edit")));

            var flashHtml = mockMvc.perform(get(servicePath).param("returnUrl", RETURN_URL)
                    .flashAttr("intendedUseSuccess", "Føremålet er revokert."))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            assertTrue(flashHtml.contains(
                "class=\"ds-alert\" data-color=\"success\" role=\"status\">Føremålet er revokert.</p>"));
            assertFalse(flashHtml.contains("data-color=\"info\""));
        }

        @Test
        @DisplayName("Should let users review service purposes and open details without revoking them")
        void shouldLetUsersReviewServicePurposesAndOpenDetailsWithoutRevokingThem() throws Exception {
            var registration = arrangeHierarchy();
            var servicePath = servicePath(registration);
            var activePurpose = registration.intendedUses().getFirst();
            var revokedPurpose = registration.intendedUses().getLast();

            var overview = html(servicePath);

            assertAll(
                () -> assertTrue(overview.contains("Verify identity")),
                () -> assertFalse(overview.contains("Personal ID")),
                () -> assertTrue(overview.contains("Aktiv")),
                () -> assertFalse(overview.contains("en: Verify identity")),
                () -> assertFalse(overview.contains("https://example.test/intended-privacy")),
                () -> assertFalse(overview.contains("dc+sd-jwt")),
                () -> assertTrue(overview.contains("revoked-use")),
                () -> assertTrue(overview.contains("Vis detaljar")),
                () -> assertTrue(overview.contains("/purposes/" + activePurpose.id())),
                () -> assertFalse(overview.contains(servicePath + "/purposes/" + activePurpose.id() + "/revoke")),
                () -> assertFalse(overview.contains(servicePath + "/purposes/" + revokedPurpose.id() + "/revoke")),
                () -> assertFalse(overview.contains("aria-label=\"Revoker føremålet Verify identity\"")),
                () -> assertFalse(overview.contains("confirm-intended-use-revocation")));
        }

        @ParameterizedTest
        @ValueSource(booleans = {true, false})
        @DisplayName("Should hide purpose revocation when the relying party or service is inactive")
        void shouldHidePurposeRevocationWhenTheRelyingPartyOrServiceIsInactive(boolean partyRevoked) throws Exception {
            var registration = arrangeHierarchy();
            var partyId = registration.relyingPartyId();
            var serviceId = registration.relyingPartyServiceId();
            var party = mockRelyingPartiesService.getRelyingPartyInformation(partyId);
            when(mockRelyingPartiesService.getRelyingPartyInformation(partyId))
                .thenReturn(new V2RegisterClient.RelyingParty(
                    party.id(), party.orgno(), party.tradeName(), party.country(), party.isPSB(),
                    party.legalPerson(), party.postalAddress(), party.email(), party.phone(),
                    party.informationUri(), party.providerType(), party.identifier(), party.policy(),
                    party.x5c(), party.supervisoryAuthority(), party.registryUri(),
                    partyRevoked ? "2026-01-01" : null));
            when(mockRelyingPartiesService.getService(serviceId)).thenReturn(
                new V2RegisterClient.ServiceSummary(serviceId, partyId, "Service name", null, null, List.of(),
                    List.of(), null, null, List.of(), List.of(), List.of(), false,
                    List.of(), List.of(), partyRevoked ? ServiceStatus.ACTIVE : ServiceStatus.SUSPENDED));

            var overview = html(servicePath(registration));

            assertTrue(overview.contains("Verify identity"));
            assertFalse(overview.contains("confirm-intended-use-revocation"));
        }

        @Test
        @DisplayName("Should let users open services and instances by selecting their names")
        void shouldLetUsersOpenServicesAndInstancesBySelectingTheirNames() throws Exception {
            var registration = arrangeHierarchy();
            var servicePath = servicePath(registration);

            var partyOverview = html(partyPath(registration));
            var serviceOverview = html(servicePath);

            assertAll(
                () -> assertTrue(partyOverview.matches("(?s).*<td>\\s*<a class=\"ds-link\"\\s+href=\""
                    + servicePath + "\\?returnUrl=[^\"]*\">Service name</a>\\s*</td>.*")),
                () -> assertTrue(serviceOverview.matches("(?s).*<td><a class=\"ds-link\"\\s+href=\""
                    + instancePath(registration) + "\\?returnUrl=[^\"]*\">" + registration.id() + "</a></td>.*")));
        }

        @Test
        @DisplayName("Should reject an instance path that names the wrong relying party or service")
        void shouldRejectAnInstancePathThatNamesTheWrongRelyingPartyOrService() throws Exception {
            var registration = arrangeHierarchy();
            var mismatchedPath = "/relying-parties/" + UUID.randomUUID()
                + "/services/" + registration.relyingPartyServiceId() + "/instances/" + registration.id();

            mockMvc.perform(get(mismatchedPath))
                .andExpect(status().isNotFound());
        }

        private String html(String path) throws Exception {
            return mockMvc.perform(get(path).param("returnUrl", RETURN_URL))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        }

        private String partyPath(RelyingPartyResource registration) {
            return "/relying-parties/" + registration.relyingPartyId();
        }

        private String servicePath(RelyingPartyResource registration) {
            return partyPath(registration) + "/services/" + registration.relyingPartyServiceId();
        }

        private String instancePath(RelyingPartyResource registration) {
            return servicePath(registration) + "/instances/" + registration.id();
        }

        private RelyingPartyResource arrangeHierarchy() {
            var relyingPartyResource = ResourceGenerator.generateRelyingPartyResource()
                .withRelyingParty(new RelyingPartyResource.RelyingPartyDetails(
                    "Party trade name",
                    "NO",
                    "WalletRelyingParty",
                    new RelyingPartyResource.LegalPersonDetails(
                        List.of("Legal name"),
                        List.of(new RelyingPartyResource.LawDetails("law-1", "Act 1"))),
                    List.of(new RelyingPartyResource.IdentifierDetails("EUID", "NO-123")),
                    List.of(new RelyingPartyResource.PolicyDetails("PrivacyPolicy", "https://example.test/privacy")),
                    List.of("Street 1"),
                    List.of("party@example.test"),
                    List.of("+4712345678"),
                    List.of("https://example.test/info"),
                    List.of("certificate-chain"),
                    new RelyingPartyResource.SupervisoryAuthorityDetails(
                        "Datatilsynet", "NO", List.of(), List.of("postkasse@datatilsynet.no"), List.of()),
                    "https://registry.example.test/wrp",
                    null))
                .withRelyingPartyService(new RelyingPartyResource.RelyingPartyServiceDetails(
                    "service-1",
                    List.of(new RelyingPartyResource.MultiLangStringDetails("en", "Service description")),
                    "https://example.test/support",
                    "service@example.test",
                    "+4798765432",
                    List.of("urn:example:sub"),
                    List.of(new RelyingPartyResource.ProvidedAttestationDetails("jwt", "attestation")),
                    true,
                    List.of(),
                    List.of(new RelyingPartyResource.ServiceReferenceDetails(
                        List.of(new RelyingPartyResource.IdentifierDetails("EUID", "NO-456")),
                        "service-2", "https://registry.example.test/wrp")),
                    ServiceStatus.ACTIVE))
                .withIntendedUses(List.of(
                    new RelyingPartyResource.IntendedUseDetails(
                        UUID.randomUUID(),
                        "pid-verification",
                        "2026-01-01T00:00:00Z",
                        null,
                        List.of(new RelyingPartyResource.MultiLangStringDetails("en", "Verify identity")),
                        List.of(new RelyingPartyResource.PolicyDetails(
                            "PrivacyPolicy", "https://example.test/intended-privacy")),
                        List.of(new RelyingPartyResource.CredentialDetails(
                            "dc+sd-jwt",
                            Map.of("vct_values", List.of("urn:example:pid")),
                            List.of(Map.of("path", List.of("given_name"))),
                            "Personal ID"))),
                    new RelyingPartyResource.IntendedUseDetails(
                        UUID.randomUUID(), "revoked-use", "2025-01-01T00:00:00Z",
                        "2026-01-01T00:00:00Z", List.of(), List.of(), List.of())));
            var service = new V2RegisterClient.ServiceSummary(relyingPartyResource.relyingPartyServiceId(),
                relyingPartyResource.relyingPartyId(), "Service name", "service-1", "https://example.test/support",
                List.of(new RelyingPartyResource.MultiLangStringDetails("en", "Service description")),
                List.of(relyingPartyResource.id()), "service@example.test", "+4798765432",
                List.of(), List.of("urn:example:sub"),
                List.of(new RelyingPartyResource.ProvidedAttestationDetails("jwt", "attestation")),
                true, List.of(), List.of(new RelyingPartyResource.ServiceReferenceDetails(
                    List.of(new RelyingPartyResource.IdentifierDetails("EUID", "NO-456")),
                    "service-2", "https://registry.example.test/wrp")), ServiceStatus.ACTIVE);
            var relyingParty = relyingPartyResource.relyingParty();
            when(mockRelyingPartiesService.getRelyingPartyInformation(relyingPartyResource.relyingPartyId()))
                .thenReturn(new V2RegisterClient.RelyingParty(
                    relyingPartyResource.relyingPartyId(),
                    relyingPartyResource.orgno(),
                    relyingParty.tradeName(),
                    relyingParty.country(),
                    relyingPartyResource.publicSector(),
                    relyingParty.legalPerson(),
                    relyingParty.postalAddress(),
                    relyingParty.email(),
                    relyingParty.phone(),
                    relyingParty.infoUri(),
                    relyingParty.providerType(),
                    relyingParty.identifier(),
                    relyingParty.policy(),
                    relyingParty.x5c(),
                    relyingParty.supervisoryAuthority(),
                    relyingParty.registryUri(),
                    relyingParty.revokedAt()));
            when(mockRelyingPartiesService.get(relyingPartyResource.id())).thenReturn(relyingPartyResource);
            when(mockRelyingPartiesService.getServices(service.partyId())).thenReturn(List.of(service));
            when(mockRelyingPartiesService.getService(service.id())).thenReturn(service);
            when(mockRelyingPartiesService.getInstances(service.id())).thenReturn(
                List.of(new V2RegisterClient.InstanceSummary(relyingPartyResource.id(), service.id(),
                    relyingPartyResource.revokedAt(), relyingPartyResource.createdMs(), List.of())));
            when(mockRelyingPartiesService.getIntendedUses(service.id()))
                .thenReturn(relyingPartyResource.intendedUses());
            return relyingPartyResource;
        }
    }
}
