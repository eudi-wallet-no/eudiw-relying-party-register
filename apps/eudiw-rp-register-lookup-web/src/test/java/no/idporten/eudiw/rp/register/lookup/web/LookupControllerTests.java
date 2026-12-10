package no.idporten.eudiw.rp.register.lookup.web;

import no.idporten.eudiw.rp.register.lookup.service.RelyingPartiesService;
import no.idporten.eudiw.rp.register.lookup.service.credentialsservice.CredentialsService;
import no.idporten.eudiw.rp.register.lookup.testdata.RenderedPageRegions;
import no.idporten.eudiw.rp.register.lookup.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.register.lookup.web.controllers.SearchController;
import no.idporten.eudiw.rp.register.lookup.web.form.SearchForm;
import no.idporten.eudiw.rp.register.lookup.web.resource.*;
import no.idporten.eudiw.rp.register.lookup.web.resource.credentials.CredentialsResource;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;


@SpringBootTest
@ActiveProfiles("local-test")
@DisplayName("When using the search controller")
@AutoConfigureMockMvc
public class LookupControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @SuppressWarnings("unused")
    @MockitoBean
    private RelyingPartiesService lookupService;

    @SuppressWarnings("unused")
    @MockitoBean
    private CredentialsService mockCredentialsService;

    @Nested
    @DisplayName("when GET'ing the /relying-parties endpoint")
    class SearchEndpointGetTests {
        @BeforeEach
        void setupMockRelyingPartiesService() {
            when(lookupService.searchWithEntitlementDisplayNames(any()))
                .thenAnswer(invocationOnMock -> {
                    SearchRelyingPartyResource searchResource = invocationOnMock.getArgument(0, SearchRelyingPartyResource.class);

                    List<RelyingPartyResource> content =
                        List.of(ResourceGenerator.generateRelyingPartyResource()
                                                 .withTradeName(searchResource.searchTerm()));
                    return ResourceGenerator.generatePageResponse(content);
                });
            when(mockCredentialsService.getAvailableCredentials())
                .thenReturn(new CredentialsResource(List.of()));
        }

        @Test
        @DisplayName("Should omit purposes and purpose lookups from the search result")
        void shouldOmitPurposesAndPurposeLookupsFromTheSearchResult() throws Exception {
            RelyingPartyResource relyingParty = ResourceGenerator.generateRelyingPartyResource()
                .withIntendedUses(List.of(new IntendedUseResource(
                    null,
                    List.of(new MultiLangStringResource("nb", "Kontrollere alder")),
                    List.of(new PolicyResource(
                        "http://data.europa.eu/eudi/policy/privacy-statement",
                        "https://example.test/personvern")),
                    List.of())));

            String page = renderedSearchResult(relyingParty);
            String table = RenderedPageRegions.between(page, "<thead class=\"clickableHeaders\">", "</table>");

            assertFalse(table.contains("Føremål") || table.contains("intended-use-column"));
            assertFalse(table.contains("Kontrollere alder") || table.contains("example.test/personvern"));
            verify(lookupService, never()).withIntendedUses(any(RelyingPartyResource.class));
        }

        private String renderedSearchResult(RelyingPartyResource relyingParty) throws Exception {
            doReturn(ResourceGenerator.generatePageResponse(List.of(relyingParty)))
                .when(lookupService).searchWithEntitlementDisplayNames(any());

            return mockMvc.perform(get("/relying-parties"))
                          .andExpect(status().isOk())
                          .andReturn()
                          .getResponse()
                          .getContentAsString();
        }

        @Test
        public void testServiceCalledAndWithEmptyResource() throws Exception {
            mockMvc.perform(get("/relying-parties"))
                .andExpect(view().name("search_view"))
                .andExpect(model().attribute(SearchController.searchFormAttrId, SearchForm.empty()));

            SearchRelyingPartyResource expectedSearchResource =
                SearchForm.empty().toResource();
            verify(lookupService).searchWithEntitlementDisplayNames(eq(expectedSearchResource));
        }

        @Test
        public void testServiceCalledAndWithCorrectSearchResource() throws Exception {
            SearchForm testSearchForm = ResourceGenerator.generateSearchForm();

            mockMvc.perform(get("/relying-parties")
                                .param("searchTerm", testSearchForm.getSearchTerm()))
                   .andExpect(view().name("search_view"))
                   .andExpect(model().attribute(SearchController.searchFormAttrId, testSearchForm));
            SearchRelyingPartyResource expectedSearchResource =
                testSearchForm.toResource();
            verify(lookupService).searchWithEntitlementDisplayNames(eq(expectedSearchResource));
        }

        @Test
        public void testInvalidSearchFormIsRejected() throws Exception {
            String invalidSearchTerm = "foobar$";
            mockMvc.perform(get("/relying-parties")
                                .param("searchTerm", invalidSearchTerm))
                   .andExpect(view().name("search_view"))
                   .andExpect(model().attributeHasFieldErrors(SearchController.searchFormAttrId, "searchTerm"));

            verify(lookupService, never()).searchWithEntitlementDisplayNames(any());
        }

        @Test
        public void testSearchTermWithDoubleQuoteIsRejected() throws Exception {
            mockMvc.perform(get("/relying-parties")
                                .param("searchTerm", "\"onerror"))
                   .andExpect(view().name("search_view"))
                   .andExpect(model().attributeHasFieldErrors(SearchController.searchFormAttrId, "searchTerm"));

            verify(lookupService, never()).searchWithEntitlementDisplayNames(any());
        }
    }
}
