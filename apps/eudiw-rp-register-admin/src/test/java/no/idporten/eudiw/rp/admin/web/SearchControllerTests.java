package no.idporten.eudiw.rp.admin.web;

import no.idporten.eudiw.rp.admin.integrations.registerservice.ServiceStatus;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.admin.web.controllers.SearchController;
import no.idporten.eudiw.rp.admin.web.form.SearchForm;
import no.idporten.eudiw.rp.admin.web.resource.PagedResponse;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyEntitlementResource;
import no.idporten.eudiw.rp.admin.web.resource.SearchRelyingPartyResource;
import no.idporten.eudiw.rp.admin.web.resource.ServiceSearchResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest
@ActiveProfiles("junit")
@DisplayName("When using the search controller")
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
public class SearchControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @SuppressWarnings("unused")
    @MockitoBean
    private RelyingPartiesService mockRpService;

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("Should prevent non-administrators from searching registrations")
    void shouldPreventNonAdministratorsFromSearchingRegistrations() throws Exception {
        mockMvc.perform(get("/search"))
            .andExpectAll(status().isNotFound(), view().name("error/404"));
        verifyNoInteractions(mockRpService);
    }

    @Nested
    @DisplayName("when GET'ing the /search endpoint")
    class SearchEndpointGetTests {
        @BeforeEach
        void setupMockRelyingPartiesService() {
            when(mockRpService.search(any()))
                .thenAnswer(invocationOnMock -> {
                    SearchRelyingPartyResource searchResource = invocationOnMock.getArgument(0, SearchRelyingPartyResource.class);

                    var relyingPartyResource = ResourceGenerator.generateRelyingPartyResource();
                    return new PagedResponse<>(List.of(new ServiceSearchResult(
                        relyingPartyResource.relyingPartyId(), relyingPartyResource.relyingPartyServiceId(),
                        relyingPartyResource.orgno(), relyingPartyResource.orgName(),
                        searchResource.getSearchTerm(), relyingPartyResource.relyingPartyEntitlements().stream()
                            .map(RelyingPartyEntitlementResource::displayName).toList(),
                        ServiceStatus.ACTIVE, false)),
                        new PagedResponse.PageMetadata(25, 0, 1, 1));
                });
        }

        private void stubSearchResult(ServiceSearchResult searchResult) {
            doReturn(new PagedResponse<>(List.of(searchResult), new PagedResponse.PageMetadata(25, 0, 1, 1)))
                .when(mockRpService).search(any());
        }

        private ServiceSearchResult serviceSearchResult(ServiceStatus status, boolean relyingPartyRevoked) {
            return new ServiceSearchResult(
                new UUID(0, 4), new UUID(0, 3), "123456785", "Kommunen AS", "Innbyggjarportalen",
                List.of("Utstedar", "Tenesteytar"), status, relyingPartyRevoked);
        }

        private String renderSearchResult(ServiceSearchResult searchResult) throws Exception {
            stubSearchResult(searchResult);

            return mockMvc.perform(get("/search"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        }

        @Test
        @DisplayName("Should replace the certificate count columns with organization, relying party, service, roles and status")
        void shouldReplaceCertificateCountColumnsWithOrganizationRelyingPartyServiceRolesAndStatus() throws Exception {
            String html = renderSearchResult(serviceSearchResult(ServiceStatus.ACTIVE, false));

            assertThat(html).contains("Org.nr.", "Brukarstad", "Teneste", "Roller", "Status");
            assertThat(html).doesNotContain("Access-sertifikat", "Issuer-sertifikat");
        }

        @Test
        @DisplayName("Should sort the search result by status from the status header")
        void shouldSortSearchResultByStatusFromTheStatusHeader() throws Exception {
            String statusSorted = mockMvc.perform(get("/search").param("sort", "status"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            String nameSorted = renderSearchResult(serviceSearchResult(ServiceStatus.ACTIVE, false));

            assertThat(statusHeader(statusSorted)).contains("sort=status", "aria-sort=\"ascending\"");
            assertThat(statusHeader(nameSorted)).contains("sort=status").doesNotContain("aria-sort");
        }

        private String statusHeader(String html) {
            var matcher = Pattern.compile("<th[^>]*>\\s*<a[^>]*>\\s*Status\\s*</a>\\s*</th>", Pattern.DOTALL)
                .matcher(html);
            assertThat(matcher.find()).isTrue();

            return matcher.group();
        }

        @Test
        @DisplayName("Should show the relying party, the service and every role without the issuer URL")
        void shouldShowRelyingPartyServiceAndEveryRoleWithoutTheIssuerUrl() throws Exception {
            String html = renderSearchResult(serviceSearchResult(ServiceStatus.ACTIVE, false));

            assertThat(html).contains("Kommunen AS", "Innbyggjarportalen", "Utstedar", "Tenesteytar");
            assertThat(html).doesNotContain("https://issuer.test");
        }

        @ParameterizedTest
        @CsvSource({"ACTIVE, Aktiv, success",
            "SUSPENDED, Suspendert, warning",
            "REVOKED, Revokert, danger"})
        @DisplayName("Should show the status of the service as a badge")
        void shouldShowTheStatusOfTheServiceAsABadge(ServiceStatus status, String label, String color) throws Exception {
            String html = renderSearchResult(serviceSearchResult(status, false));

            assertThat(html).contains("class=\"ds-tag\"", "data-color=\"" + color + "\">" + label + "</span>");
        }

        @Test
        @DisplayName("Should show a service of a revoked relying party as revoked")
        void shouldShowServiceOfRevokedRelyingPartyAsRevoked() throws Exception {
            String html = renderSearchResult(serviceSearchResult(ServiceStatus.ACTIVE, true));

            assertThat(html).contains("class=\"ds-tag\"", "data-color=\"danger\">Revokert</span>");
        }

        @Test
        @DisplayName("Search with an empty resource when the search form is empty")
        public void testServiceCalledAndWithEmptyResource() throws Exception {
            SearchForm searchForm = SearchForm.empty();
            mockMvc.perform(get("/search")
                    .param("searchTerm", searchForm.getSearchTerm())
                    .param("includeInactive", Boolean.toString(searchForm.isIncludeInactive())))
                .andExpect(view().name("search_view"))
                .andExpect(model().attribute(SearchController.SEARCH_FORM_ATTR, searchForm));

            SearchRelyingPartyResource expectedSearchResource =
                searchForm.toResource();
            verify(mockRpService).search(eq(expectedSearchResource));
        }

        @Test
        @DisplayName("Search with the resource from the search form")
        public void testServiceCalledAndWithCorrectSearchResource() throws Exception {
            SearchForm testSearchForm = ResourceGenerator.generateSearchForm();
            String includeInactiveStr = Boolean.toString(testSearchForm.isIncludeInactive());

            mockMvc.perform(get("/search")
                                            .param("searchTerm", testSearchForm.getSearchTerm())
                                .param("includeInactive", includeInactiveStr))
                   .andExpect(view().name("search_view"))
                   .andExpect(model().attribute(SearchController.SEARCH_FORM_ATTR, testSearchForm));
            SearchRelyingPartyResource expectedSearchResource =
                testSearchForm.toResource();
            verify(mockRpService).search(eq(expectedSearchResource));
        }

        @ParameterizedTest
        @ValueSource(booleans = {false, true})
        @DisplayName("Should preserve the inactive filter without a hidden checkbox marker")
        void shouldPreserveTheInactiveFilterWithoutAHiddenCheckboxMarker(boolean includeInactive) throws Exception {
            var request = get("/search").param("searchTerm", "Thomas");
            if (includeInactive) {
                request.param("includeInactive", "true");
            }

            String html = mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            assertThat(html).contains("Ta med suspenderte og revokerte tenester");
            assertThat(html).doesNotContain("name=\"_includeInactive\"");
            var checkbox = Pattern.compile("<input\\b[^>]*id=\"includeInactive\"[^>]*>").matcher(html);
            assertThat(checkbox.find()).isTrue();
            assertThat(checkbox.group()).contains("name=\"includeInactive\"", "value=\"true\"");
            assertThat(checkbox.group().contains("checked")).isEqualTo(includeInactive);

            verify(mockRpService).search(argThat(resource -> resource.isIncludeInactive() == includeInactive));
        }

        @ParameterizedTest
        @ValueSource(strings = {"hideSyntheticOrgnos", "includeInactive"})
        @DisplayName("Should show an error when a search filter is invalid")
        void shouldShowErrorWhenASearchFilterIsInvalid(String invalidFilter) throws Exception {
            String html = mockMvc.perform(get("/search").param(invalidFilter, "invalid"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

            assertThat(html).contains("Søket kunne ikkje utførast. Kontroller søket og filtera, og prøv igjen.");
            verify(mockRpService, never()).search(any());
        }

        @Test
        @DisplayName("Reject an invalid search form")
        public void testInvalidSearchFormIsRejected() throws Exception {
            String invalidSearchTerm = "foobar$";
            mockMvc.perform(get("/search")
                                            .param("searchTerm", invalidSearchTerm)
                                .param("includeInactive", "true"))
                   .andExpect(view().name("search_view"))
                   .andExpect(model().attributeHasFieldErrors(SearchController.SEARCH_FORM_ATTR, "searchTerm"));

            verify(mockRpService, times(0)).search(any());
        }
    }
}
