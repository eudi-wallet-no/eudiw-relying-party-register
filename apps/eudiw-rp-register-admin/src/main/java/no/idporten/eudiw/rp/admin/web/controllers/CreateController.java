package no.idporten.eudiw.rp.admin.web.controllers;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.web.form.BaseCreateRelyingPartyForm;
import no.idporten.eudiw.rp.admin.web.form.admin.AdminCreateRelyingPartyForm;
import no.idporten.eudiw.rp.admin.web.security.UserAuthorityService;
import no.idporten.eudiw.rp.admin.web.security.oidcusers.AuthorizedPartyAuthority;
import no.idporten.logging.audit.Audit;
import no.idporten.logging.audit.AuditIgnore;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.ModelAndView;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Controller
@RequiredArgsConstructor
public class CreateController {

    public static final String CREATE_FORM_ATTR = "createFormAttr";
    public static final String REPORTEE_AUTHORITY_ATTR = "reporteeAuthorityAttr";

    private static final String LOMMEBOK_10_CREATE_RP_REQUEST = "LOMMEBOK-10-CREATE-RP-REQUEST";

    private final RelyingPartiesService relyingPartiesService;
    private final UserAuthorityService userAuthorityService;

    @GetMapping("/create")
    public ModelAndView createGet() {
        if (userAuthorityService.userHasAdminAuthority()) {
            return new ModelAndView("create_form_view",
                CREATE_FORM_ATTR, new AdminCreateRelyingPartyForm())
                .addObject("breadcrumbs", createBreadcrumbs());
        }

        // if user does not have admin authority, they must have a reportee authority.
        AuthorizedPartyAuthority reportee = userAuthorityService.getAuthorizedPartyAuthority();
        return new ModelAndView("create_form_view", Map.of(
            CREATE_FORM_ATTR, new BaseCreateRelyingPartyForm(),
            REPORTEE_AUTHORITY_ATTR, reportee))
            .addObject("breadcrumbs", createBreadcrumbs());
    }

    @Audit(auditId = LOMMEBOK_10_CREATE_RP_REQUEST, includeResult = false, includeParameters = false)
    @PostMapping("/create")
    public ModelAndView selfServiceCreatePost(
        @ModelAttribute(CREATE_FORM_ATTR) @Valid BaseCreateRelyingPartyForm createForm,
        @AuditIgnore BindingResult createFormBindingResult) {
        AuthorizedPartyAuthority reportee = userAuthorityService.getAuthorizedPartyAuthority();
        if (createFormBindingResult.hasErrors()) {
            return new ModelAndView("create_form_view", Map.of(
                CREATE_FORM_ATTR, createForm,
                REPORTEE_AUTHORITY_ATTR, reportee))
                .addObject("breadcrumbs", createBreadcrumbs());
        }

        UUID instanceId = relyingPartiesService.createInstance(createForm.toRequest(reportee.orgno()));
        return new ModelAndView("redirect:/details/" + instanceId);
    }

    @Audit(auditId = LOMMEBOK_10_CREATE_RP_REQUEST, includeResult = false, includeParameters = false)
    @PostMapping("/admin/create")
    @PreAuthorize("hasRole('ADMIN')")
    public ModelAndView adminCreatePost(
        @ModelAttribute(CREATE_FORM_ATTR) @Valid AdminCreateRelyingPartyForm createForm,
        @AuditIgnore BindingResult createFormBindingResult) {
        if (createFormBindingResult.hasErrors()) {
            return new ModelAndView("create_form_view", CREATE_FORM_ATTR, createForm)
                .addObject("breadcrumbs", createBreadcrumbs());
        }

        UUID instanceId = relyingPartiesService.createInstance(createForm.toRequest());
        return new ModelAndView("redirect:/details/" + instanceId);
    }

    private List<AdministrationNavigation.Breadcrumb> createBreadcrumbs() {
        return AdministrationNavigation.breadcrumbs(
            userAuthorityService.userHasAdminAuthority(), "/search",
            new AdministrationNavigation.Breadcrumb("Legg til ny brukarstad", null));
    }
}
