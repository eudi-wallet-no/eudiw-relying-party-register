package no.idporten.eudiw.rp.admin.web;

import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.testdata.ResourceGenerator;
import no.idporten.eudiw.rp.admin.web.controllers.CreateController;
import no.idporten.eudiw.rp.admin.web.form.RelyingPartyEntitlementFormField;
import no.idporten.eudiw.rp.admin.web.form.admin.AdminCreateRelyingPartyForm;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
import no.idporten.eudiw.rp.admin.web.utils.WebTestUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("junit")
@DisplayName("When using the admin create controller")
@AutoConfigureMockMvc
@WithMockUser(roles = "ADMIN")
public class CreateControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @SuppressWarnings("unused")
    @MockitoBean
    private RelyingPartiesService mockRpService;

    @Nested
    @DisplayName("When GET'ing the /create endpoint")
    class CreateEndpointGetTests {
        @Test
        @DisplayName("Should show the create form with search as the administrator breadcrumb parent")
        void shouldShowCreateFormWithSearchBreadcrumbForAdministrator() throws Exception {
            AdminCreateRelyingPartyForm createForm = new AdminCreateRelyingPartyForm();

            mockMvc.perform(get("/create"))
                .andExpectAll(
                    status().isOk(),
                    view().name("create_form_view"),
                    model().attribute(CreateController.CREATE_FORM_ATTR, createForm),
                    content().string(containsString("href=\"/search\"")));
        }
    }

    @Nested
    @DisplayName("When POST'ing create forms to the /admin/create endpoint")
    class AdminCreateEndpointPostTests {
        @Test
        @DisplayName("then form accepted if well-formed, and correct services called, view, and model")
        void testCreateFormAcceptedIfWellFormed() throws Exception {
            RelyingPartyResource rpResource =
                ResourceGenerator.generateRelyingPartyResource();

            AdminCreateRelyingPartyForm createForm = new AdminCreateRelyingPartyForm(
                rpResource.orgno(),
                rpResource.tradeName(),
                List.of(new RelyingPartyEntitlementFormField(
                    "urn:test:selected-role", null, "Selected role"))
            );
            var expectedRequest = new V2RegisterClient.CreateInstanceRequest(
                rpResource.orgno(),
                rpResource.tradeName(),
                List.of(new V2RegisterClient.RoleRequest("urn:test:selected-role")));

            when(mockRpService.createInstance(expectedRequest)).thenReturn(rpResource.id());
            var request = post("/admin/create").with(csrf());
            mockMvc.perform(WebTestUtils.withCreateForm(request, createForm))
                .andExpectAll(
                    status().is3xxRedirection(),
                    redirectedUrl("/details/" + rpResource.id()));

            verify(mockRpService).createInstance(expectedRequest);
        }
    }
}
