package no.idporten.eudiw.rp.register.lookup.web;

import no.idporten.eudiw.rp.register.lookup.service.exception.RelyingPartyNotFoundException;
import no.idporten.eudiw.rp.register.lookup.service.RelyingPartiesService;
import no.idporten.eudiw.rp.register.lookup.service.credentialsservice.CredentialsService;
import no.idporten.eudiw.rp.register.lookup.testdata.RenderedPageRegions;
import no.idporten.eudiw.rp.register.lookup.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.register.lookup.web.controllers.DetailedViewController;
import no.idporten.eudiw.rp.register.lookup.web.resource.*;
import no.idporten.eudiw.rp.register.lookup.web.resource.credentials.CredentialMetadata;
import no.idporten.eudiw.rp.register.lookup.web.resource.credentials.CredentialsResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.credentials.Display;
import no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse.IntendedUseCredentialResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse.IntendedUseResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse.MultiLangStringResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse.PolicyResource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("local-test")
@DisplayName("When using the RP detailed view controller")
@AutoConfigureMockMvc
public class DetailedViewControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @SuppressWarnings("unused")
    @MockitoBean
    private RelyingPartiesService mockRpService;

    @SuppressWarnings("unused")
    @MockitoBean
    private CredentialsService mockCredentialsService;

    @Test
    @DisplayName("Should redirect an old detail link to its service without showing instances")
    void shouldRedirectAnOldDetailLinkToItsServiceWithoutShowingInstances() throws Exception {
        UUID instanceId = UUID.randomUUID();
        UUID serviceId = UUID.randomUUID();
        when(mockRpService.getRegistrationServiceId(instanceId)).thenReturn(serviceId);

        mockMvc.perform(get("/details/" + instanceId))
            .andExpect(status().isFound())
            .andExpect(redirectedUrl("/services/" + serviceId));

        verify(mockRpService, never()).get(any());
    }

    @Test
    @DisplayName("Should show not found for an old detail link whose registration does not exist")
    void shouldShowNotFoundForAnOldDetailLinkWhoseRegistrationDoesNotExist() throws Exception {
        UUID instanceId = UUID.randomUUID();
        when(mockRpService.getRegistrationServiceId(instanceId))
            .thenThrow(new RelyingPartyNotFoundException("Registration not found", instanceId.toString()));

        mockMvc.perform(get("/details/" + instanceId))
            .andExpect(status().isNotFound())
            .andExpect(view().name("error/relying_party_not_found"));
    }

    @Test
    @DisplayName("Should show a revoked party with its stored date and paginate all its services")
    void shouldShowARevokedPartyWithItsStoredDateAndPaginateAllItsServices() throws Exception {
        UUID partyId = UUID.randomUUID();
        var party = new PartyResource(partyId, "999888777", "Testorganisasjonen AS", false,
            "NO", LocalDate.of(2025, 3, 1), 1736899200000L, 1736899200000L, null);
        var service = ResourceGenerator.generateRelyingPartyResource().withStatus(ServiceStatus.ACTIVE).withPartyId(partyId);
        when(mockRpService.getParty(partyId)).thenReturn(party);
        when(mockRpService.searchWithEntitlementDisplayNames(any()))
            .thenReturn(new PagedResponse<>(List.of(service), new PagedResponse.PageMetadata(25, 1, 60, 3)));

        String page = mockMvc.perform(get("/relying-parties/" + partyId).param("page", "2"))
            .andExpect(status().isOk())
            .andExpect(view().name("party_details_view"))
            .andReturn().getResponse().getContentAsString();

        verify(mockRpService).searchWithEntitlementDisplayNames(argThat(search ->
            partyId.equals(search.partyId()) && search.includeInactive() && search.page() == 1));
        assertTrue(page.contains("datetime=\"2025-03-01\">2025-03-01</time>"));
        assertTrue(page.contains("href=\"/services/" + service.id() + "\""));
        assertTrue(page.contains("href=\"/relying-parties/" + partyId + "?page=3\""));
        assertTrue(page.contains("href=\"/relying-parties/" + partyId + "?page=1\""));
        assertTrue(page.contains(">Revokert</span>"));
        assertFalse(page.contains(">Aktiv</span>") || page.contains("/instances/"));

        String breadcrumbs = RenderedPageRegions.between(page, "<nav aria-label=\"Du er her\"", "</nav>");
        assertTrue(breadcrumbs.contains("<a href=\"/relying-parties\" class=\"ds-link\">Brukarstader og tenester</a>"));
        assertTrue(breadcrumbs.contains("<span aria-current=\"page\">Testorganisasjonen AS</span>"));
        assertFalse(breadcrumbs.contains("href=\"/relying-parties/" + partyId + "\""));
    }

    @Nested
    @DisplayName("when GET'ing the /services endpoint for a given RP ID ...")
    class DetailsEndpointGetTests {

        private static final String PRIVACY_STATEMENT_TYPE =
            "http://data.europa.eu/eudi/policy/privacy-statement";

        @BeforeEach
        void setupMockRelyingPartiesService() {
            when(mockRpService.withIntendedUses(any(RelyingPartyResource.class)))
                .thenAnswer(invocationOnMock -> invocationOnMock.getArgument(0));
            when(mockCredentialsService.getAvailableCredentials())
                .thenReturn(new CredentialsResource(List.of()));
        }

        @Test
        @DisplayName("Should show service details with navigation to its party and no link to the current page")
        void shouldShowServiceDetailsWithNavigationToItsPartyAndNoLinkToTheCurrentPage()
            throws Exception {
            RelyingPartyResource rpResource =
                ResourceGenerator.generateRelyingPartyResource();
            UUID id = rpResource.id();
            when(mockRpService.get(id)).thenReturn(rpResource);

            String page = mockMvc.perform(get("/services/" + id))
                .andExpect(status().isOk())
                .andExpect(view().name("details_view"))
                .andExpect(model().attribute(DetailedViewController.detailedViewDataAttrId, rpResource))
                .andReturn().getResponse().getContentAsString();

            String breadcrumbs = RenderedPageRegions.between(page, "<nav aria-label=\"Du er her\"", "</nav>");
            assertTrue(breadcrumbs.contains("<a href=\"/relying-parties/" + rpResource.partyId() + "\" class=\"ds-link\">"));
            assertTrue(breadcrumbs.contains(">Brukarstader og tenester</a>"));
            assertTrue(breadcrumbs.contains("<span aria-current=\"page\">" + rpResource.tradeName() + "</span>"));
            assertFalse(breadcrumbs.contains("href=\"/services/" + id + "\""));
            verify(mockRpService).get(eq(id));
        }

        @Test
        @DisplayName("Should show active and historical purposes, privacy policies and credentials")
        void shouldShowActiveAndHistoricalPurposesPrivacyPoliciesAndCredentials() throws Exception {
            RelyingPartyResource rpResource = ResourceGenerator.generateRelyingPartyResource()
                .withIntendedUses(List.of(intendedUseWithTwoCredentials(), historicalIntendedUse()));

            String purposeSection = purposeSectionOf(renderedDetailsView(rpResource));

            String cardStart = "<div class=\"ds-card lookup-intended-use\"";
            String[] cards = purposeSection.split(java.util.regex.Pattern.quote(cardStart));
            assertEquals(3, cards.length, "Expected one card for each intended use");
            assertTrue(cards[1].contains("Kontrollere alder") && cards[1].contains("https://example.test/personvern"));
            assertTrue(cards[1].contains("age_over_18") && cards[1].contains("given_name"));
            assertFalse(cards[1].contains("Marknadsføring") || cards[1].contains("birth_date"));
            assertTrue(cards[2].contains("Marknadsføring") && cards[2].contains("https://example.test/tidlegare-personvern"));
            assertTrue(cards[2].contains("birth_date"));
            assertFalse(cards[2].contains("Kontrollere alder") || cards[2].contains("age_over_18"));

            assertTrue(purposeSection.contains(">Føremål (2)<"));
            assertTrue(purposeSection.contains(">Tidlegare føremål (1)<"));
            assertTrue(purposeSection.contains("lang=\"nb\">Kontrollere alder</h3>"));
            assertTrue(purposeSection.contains("lang=\"en\">en: Check age</p>"));
            assertTrue(purposeSection.contains(">Personvernerklæring<"));
            assertFalse(purposeSection.contains("href=\"https://example.test/personvern\""));
            assertTrue(purposeSection.contains(">https://example.test/personvern<"));
            assertTrue(cards[1].contains("class=\"ds-tag\"")
                           && cards[1].contains("data-color=\"success\">Aktiv</span>"));
            assertTrue(cards[2].contains("class=\"ds-tag\"")
                           && cards[2].contains("data-color=\"danger\">Revokert</span>"));
            assertTrue(cards[2].contains("datetime=\"2025-03-01\">2025-03-01</time>"));
            assertTrue(cards[2].contains("datetime=\"2025-01-15\">2025-01-15</time>"));
            assertTrue(purposeSection.contains("lang=\"nb\">Marknadsføring</h3>"));
            assertTrue(purposeSection.contains(">https://example.test/tidlegare-personvern<"));
            assertFalse(purposeSection.contains("href=\"https://example.test/tidlegare-personvern\""));
            assertTrue(purposeSection.contains(">Tidlegare aldersbevis<"));
            assertTrue(purposeSection.contains(">Bevis og opplysningar</h4>")
                           && purposeSection.contains(">Format</dt>")
                           && purposeSection.contains(">Attributt</dt>"));
            assertTrue(purposeSection.contains(">Aldersbevis<"));
            assertTrue(purposeSection.contains(">[&quot;address.street&quot;]<"),
                "A single path segment containing a dot must remain distinct from nested segments");
            assertTrue(purposeSection.contains(">mso_mdoc<")
                           && purposeSection.contains(">eu.europa.ec.eudi.pid.1<")
                           && purposeSection.contains(">[&quot;age_over_18&quot;]<"));
            assertTrue(purposeSection.contains(">dc+sd-jwt<")
                           && purposeSection.contains(">urn:eudi:pid:1<")
                           && purposeSection.contains(">[&quot;given_name&quot;]<"));
            assertTrue(purposeSection.contains(">[&quot;address&quot;,&quot;street&quot;]<"));
            assertTrue(purposeSection.contains(">[&quot;addresses&quot;,null,0]<"));
            assertTrue(purposeSection.contains(">[&quot;addresses&quot;,&quot;null&quot;,&quot;0&quot;]<"));
            assertTrue(purposeSection.contains(">[&quot;&lt;tag&gt;\\&quot;\\\\\\n&quot;]<"));
        }

        @Test
        @DisplayName("Should show a script policy URI as text without a clickable link")
        void shouldShowAScriptPolicyUriAsTextWithoutAClickableLink() throws Exception {
            String policyUri = "javascript:alert(1)";
            RelyingPartyResource relyingParty = ResourceGenerator.generateRelyingPartyResource()
                .withIntendedUses(List.of(new IntendedUseResource(
                    null,
                    null,
                    List.of(new MultiLangStringResource("nb", "Kontrollere alder")),
                    List.of(new PolicyResource(PRIVACY_STATEMENT_TYPE, policyUri)),
                    List.of())));

            String purposeSection = purposeSectionOf(renderedDetailsView(relyingParty));

            assertTrue(purposeSection.contains(">Personvernerklæring<"));
            assertTrue(purposeSection.contains(">" + policyUri + "<"));
            assertFalse(purposeSection.contains("<a "));
        }

        @Test
        @DisplayName("Should show every accepted credential type with its catalog name or payload fallback")
        void shouldShowEveryAcceptedCredentialTypeWithItsCatalogNameOrPayloadFallback() throws Exception {
            when(mockCredentialsService.getAvailableCredentials())
                .thenReturn(new CredentialsResource(List.of(
                    ResourceGenerator.generateCredentialResource()
                                     .withCredentialType("urn:eudi:pid:1")
                                     .withMetadata(new CredentialMetadata(
                                         List.of(new Display("PID", "no", null)),
                                         List.of())),
                    ResourceGenerator.generateCredentialResource()
                                     .withCredentialType("urn:eudi:pid:2")
                                     .withMetadata(new CredentialMetadata(
                                         List.of(new Display("PID version 2", "no", null)),
                                         List.of())))));
            RelyingPartyResource rpResource = ResourceGenerator.generateRelyingPartyResource()
                .withIntendedUses(List.of(new IntendedUseResource(
                    null,
                    null,
                    List.of(new MultiLangStringResource("nb", "Kontrollere alder")),
                    List.of(),
                    List.of(new IntendedUseCredentialResource(
                        "dc+sd-jwt",
                        Map.of("vct_values", List.of("urn:eudi:pid:1", "urn:eudi:pid:2", "urn:eudi:pid:3")),
                        List.of(Map.of("path", List.of("given_name"))),
                        "Namn frå registertjenesten")))));

            String purposeSection = purposeSectionOf(renderedDetailsView(rpResource));

            assertTrue(purposeSection.contains(">PID<"));
            assertTrue(purposeSection.contains(">PID version 2<"));
            assertTrue(purposeSection.contains(">Namn frå registertjenesten<"));
            assertTrue(purposeSection.contains(">urn:eudi:pid:1<"));
            assertTrue(purposeSection.contains(">urn:eudi:pid:2<"));
            assertTrue(purposeSection.contains(">urn:eudi:pid:3<"));
            assertTrue(purposeSection.indexOf(">urn:eudi:pid:1<") < purposeSection.indexOf(">urn:eudi:pid:2<"));
            assertTrue(purposeSection.indexOf(">urn:eudi:pid:2<") < purposeSection.indexOf(">urn:eudi:pid:3<"));
            assertEquals(1, purposeSection.split(">dc\\+sd-jwt<", -1).length - 1);
            assertEquals(1, purposeSection.split(
                java.util.regex.Pattern.quote(">[&quot;given_name&quot;]<"), -1).length - 1);
        }

        @Test
        @DisplayName("Should show the payload name when the credential register has no display name")
        void shouldShowThePayloadNameWhenTheCredentialRegisterHasNoDisplayName() throws Exception {
            when(mockCredentialsService.getAvailableCredentials())
                .thenReturn(new CredentialsResource(List.of(
                    ResourceGenerator.generateCredentialResource()
                                     .withCredentialType("eu.europa.ec.eudi.pid.1")
                                     .withMetadata(new CredentialMetadata(List.of(), List.of())))));
            RelyingPartyResource rpResource = ResourceGenerator.generateRelyingPartyResource()
                .withIntendedUses(List.of(intendedUseWithTwoCredentials()));

            String purposeSection = purposeSectionOf(renderedDetailsView(rpResource));

            assertTrue(purposeSection.contains(">Aldersbevis<"));
            assertTrue(purposeSection.contains(">eu.europa.ec.eudi.pid.1<"));
        }

        @Test
        @DisplayName("Should show historical purposes and credentials when the service has no active intended use")
        void shouldShowHistoricalPurposesAndCredentialsWhenTheServiceHasNoActiveIntendedUse() throws Exception {
            RelyingPartyResource relyingParty = ResourceGenerator.generateRelyingPartyResource()
                .withIntendedUses(List.of(historicalIntendedUse()));

            String purposeSection = purposeSectionOf(renderedDetailsView(relyingParty));

            assertTrue(purposeSection.contains("data-color=\"danger\">Revokert</span>"));
            assertTrue(purposeSection.contains("datetime=\"2025-03-01\">2025-03-01</time>"));
            assertTrue(purposeSection.contains("lang=\"nb\">Marknadsføring</h3>"));
            assertTrue(purposeSection.contains(">Tidlegare aldersbevis<"));
            assertFalse(purposeSection.contains(">Aktiv</span>"));
            assertFalse(purposeSection.contains("har ikkje registrert noko føremål"));
        }

        @Test
        @DisplayName("Should explain that no purpose is registered when the service has no intended use")
        void shouldExplainTheMissingPurposeWhenTheServiceHasNoIntendedUse() throws Exception {
            RelyingPartyResource rpResource = ResourceGenerator.generateRelyingPartyResource()
                .withIntendedUses(List.of());

            String purposeSection = purposeSectionOf(renderedDetailsView(rpResource));

            assertTrue(purposeSection.contains("har ikkje registrert noko føremål for bruken av opplysningane dine"));
            assertFalse(purposeSection.contains("Føremåla kunne ikkje hentast no"));
            assertFalse(purposeSection.contains(">Bevis og opplysningar</h4>"));
        }

        @Test
        @DisplayName("Should explain that the purpose cannot be read when the register fails")
        void shouldExplainThatThePurposeCannotBeReadWhenTheRegisterFails() throws Exception {
            RelyingPartyResource rpResource = ResourceGenerator.generateRelyingPartyResource()
                .withIntendedUses(null);

            String page = renderedDetailsView(rpResource);
            String purposeSection = purposeSectionOf(page);

            assertTrue(purposeSection.contains("Føremåla kunne ikkje hentast no"));
            assertFalse(purposeSection.contains("har ikkje registrert noko føremål"));
            assertTrue(purposeSection.contains(">Føremål<"));
            assertTrue(page.contains(">Roller ("), "The rest of the page must still be rendered");
        }

        private IntendedUseResource intendedUseWithTwoCredentials() {
            return new IntendedUseResource(
                    null,
                null,
                List.of(new MultiLangStringResource("nb", "Kontrollere alder"),
                    new MultiLangStringResource("en", "Check age")),
                List.of(new PolicyResource(PRIVACY_STATEMENT_TYPE, "https://example.test/personvern")),
                List.of(
                    new IntendedUseCredentialResource(
                        "mso_mdoc",
                        Map.of("doctype", "eu.europa.ec.eudi.pid.1"),
                        List.of(Map.of("path", List.of("age_over_18"))),
                        "Aldersbevis"),
                    new IntendedUseCredentialResource(
                        "dc+sd-jwt",
                        Map.of("vct_values", List.of("urn:eudi:pid:1")),
                        List.of(
                            Map.of("path", List.of("given_name")),
                            Map.of("path", List.of("address.street")),
                            Map.of("path", List.of("address", "street")),
                            Map.of("path", java.util.Arrays.asList("addresses", null, 0)),
                            Map.of("path", List.of("addresses", "null", "0")),
                            Map.of("path", List.of("<tag>\"\\\n"))),
                        null)));
        }

        private IntendedUseResource historicalIntendedUse() {
            return new IntendedUseResource(
                "2025-01-15",
                "2025-03-01",
                List.of(new MultiLangStringResource("nb", "Marknadsføring")),
                List.of(new PolicyResource(PRIVACY_STATEMENT_TYPE, "https://example.test/tidlegare-personvern")),
                List.of(new IntendedUseCredentialResource(
                    "dc+sd-jwt",
                    Map.of("vct_values", List.of("urn:eudi:old:1")),
                    List.of(Map.of("path", List.of("birth_date"))),
                    "Tidlegare aldersbevis")));
        }

        private String renderedDetailsView(RelyingPartyResource relyingParty) throws Exception {
            UUID id = relyingParty.id();
            when(mockRpService.get(id)).thenReturn(relyingParty);

            return mockMvc.perform(get("/services/" + id))
                          .andExpect(status().isOk())
                          .andReturn()
                          .getResponse()
                          .getContentAsString();
        }

        private String purposeSectionOf(String page) {
            return RenderedPageRegions.between(page, "<details id=\"intended-use-information\"", "</details>");
        }
    }

}
