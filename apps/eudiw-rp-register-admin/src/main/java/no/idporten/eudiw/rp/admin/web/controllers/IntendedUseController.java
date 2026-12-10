package no.idporten.eudiw.rp.admin.web.controllers;

import lombok.RequiredArgsConstructor;
import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.service.exception.BadRequestException;
import no.idporten.eudiw.rp.admin.service.exception.IntendedUseRevocationUnconfirmedException;
import no.idporten.eudiw.rp.admin.service.exception.NotFoundException;
import no.idporten.eudiw.rp.admin.web.form.IntendedUseForm;
import no.idporten.eudiw.rp.admin.web.form.IntendedUseMapper;
import no.idporten.eudiw.rp.admin.web.security.UserAuthorityService;
import no.idporten.logging.audit.Audit;
import no.idporten.logging.audit.AuditIgnore;
import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Map;
import java.util.UUID;

@Controller
@RequiredArgsConstructor
public class IntendedUseController {

    static final String FORM_ATTR = "intendedUseForm";

    private final RelyingPartiesService relyingPartiesService;
    private final UserAuthorityService userAuthorityService;

    @GetMapping("/relying-parties/{relyingPartyId}/services/{serviceId}/purposes/{intendedUseId}")
    public ModelAndView details(
        @PathVariable UUID relyingPartyId,
        @PathVariable UUID serviceId,
        @PathVariable UUID intendedUseId,
        @RequestParam(defaultValue = "/search") String returnUrl
    ) {
        var context = AdministrationAccess.authorizedServiceContext(
            relyingPartiesService, userAuthorityService, relyingPartyId, serviceId);
        var relyingParty = context.relyingParty();
        var service = context.service();
        var intendedUse = relyingPartiesService.getIntendedUses(serviceId).stream()
            .filter(candidate -> intendedUseId.equals(candidate.id()))
            .findFirst()
            .orElseThrow(() -> new NotFoundException("IntendedUse not found for this service"));

        var serviceName = service.serviceTradeName() == null
            ? service.id().toString()
            : service.serviceTradeName();
        var purposeName = intendedUse.getDisplayLabel();

        if (purposeName == null || purposeName.isBlank()) {
            purposeName = intendedUse.id().toString();
        }

        var serviceBreadcrumb = new AdministrationNavigation.Breadcrumb(
            serviceName, AdministrationNavigation.serviceUrl(relyingPartyId, serviceId, returnUrl));
        var purposeBreadcrumb = new AdministrationNavigation.Breadcrumb(
            purposeName, AdministrationNavigation.intendedUseUrl(relyingPartyId, serviceId, intendedUseId, returnUrl));

        return new ModelAndView("intended_use_detail_view", Map.of(
            "purposeName", purposeName,
            "intendedUse", intendedUse,
            "relyingPartyId", relyingPartyId,
            "serviceId", serviceId,
            "searchUrlAttr", DetailedViewController.validSearchUrl(returnUrl),
            "canRevokeIntendedUse", relyingParty.revokedAt() == null && "active".equals(service.status()),
            "breadcrumbs", AdministrationNavigation.breadcrumbs(
                userAuthorityService.userHasAdminAuthority(), relyingParty, returnUrl,
                serviceBreadcrumb, purposeBreadcrumb)));
    }

    @InitBinder(FORM_ATTR)
    public void initBinder(WebDataBinder binder) {
        binder.registerCustomEditor(String.class, new StringTrimmerEditor(true));
        binder.setAutoGrowCollectionLimit(1000);
        binder.setAllowedFields("purpose[*].lang", "purpose[*].content", "privacyPolicyType", "privacyPolicyUri",
            "credentials[*].name", "credentials[*].format", "credentials[*].vct",
            "credentials[*].doctype", "credentials[*].claimPaths");
    }

    @GetMapping("/relying-parties/{relyingPartyId}/services/{serviceId}/purposes/create")
    public ModelAndView createForm(
        @PathVariable UUID relyingPartyId,
        @PathVariable UUID serviceId,
        @RequestParam(defaultValue = "/search") String returnUrl
    ) {
        // TODO: Legg inn kontroll mot revokert/inaktiv status før oppretting av føremål.
        var context = AdministrationAccess.authorizedServiceContext(
            relyingPartiesService, userAuthorityService, relyingPartyId, serviceId);
        var relyingParty = context.relyingParty();
        var service = context.service();

        var form = new IntendedUseForm();
        form.getCredentials().add(new IntendedUseForm.Credential());
        var bindingResult = new BeanPropertyBindingResult(form, FORM_ATTR);

        return formView(relyingParty, service, form, bindingResult, returnUrl);
    }

    @Audit(auditId = "RELYING-PARTY-INTENDED-USE-CREATED", includeResult = false, includeParameters = false)
    @PostMapping("/relying-parties/{relyingPartyId}/services/{serviceId}/purposes/create")
    public ModelAndView create(
        @PathVariable UUID relyingPartyId,
        @PathVariable UUID serviceId,
        @ModelAttribute(FORM_ATTR) IntendedUseForm form,
        @AuditIgnore BindingResult bindingResult,
        @RequestParam(defaultValue = "/search") String returnUrl
    ) {
        // TODO: Legg inn kontroll mot revokert/inaktiv status før oppretting av føremål.
        var context = AdministrationAccess.authorizedServiceContext(
            relyingPartiesService, userAuthorityService, relyingPartyId, serviceId);
        var relyingParty = context.relyingParty();
        var service = context.service();

        form.addDefaultPurposeRow();
        validateForm(form, bindingResult);

        if (bindingResult.hasErrors()) {
            return formView(relyingParty, service, form, bindingResult, returnUrl);
        }

        IntendedUseMapper.MappingResult mappingResult = IntendedUseMapper.toCreateRequest(form);

        if (mappingResult.hasError()) {
            bindingResult.rejectValue(mappingResult.errorField(), mappingResult.errorCode(), mappingResult.errorMessage());

            return formView(relyingParty, service, form, bindingResult, returnUrl);
        }

        try {
            relyingPartiesService.createIntendedUse(serviceId, mappingResult.request());
        } catch (NotFoundException exception) {
            bindingResult.reject("inactive",
                "Tenesta eller brukarstaden er ikkje lenger tilgjengeleg. Kontroller statusen og prøv igjen.");
            return formView(relyingParty, service, form, bindingResult, returnUrl);
        } catch (BadRequestException exception) {
            bindingResult.reject("rejected",
                "Verdiane kunne ikkje lagrast. Kontroller føremålet, adressa til personvernreglane og DCQL-pathane.");
            return formView(relyingParty, service, form, bindingResult, returnUrl);
        }

        return new ModelAndView(
            "redirect:" + AdministrationNavigation.serviceUrl(relyingPartyId, serviceId, returnUrl));
    }

    @Audit(auditId = "RELYING-PARTY-INTENDED-USE-REVOKED", includeResult = false, includeParameters = false)
    @PostMapping("/relying-parties/{relyingPartyId}/services/{serviceId}/purposes/{intendedUseId}/revoke")
    public ModelAndView revoke(
        @PathVariable UUID relyingPartyId,
        @PathVariable UUID serviceId,
        @PathVariable UUID intendedUseId,
        @RequestParam(defaultValue = "/search") String returnUrl,
        @AuditIgnore RedirectAttributes redirectAttributes
    ) {
        var context = AdministrationAccess.authorizedServiceContext(
            relyingPartiesService, userAuthorityService, relyingPartyId, serviceId);
        var relyingParty = context.relyingParty();
        var service = context.service();
        var intendedUse = relyingPartiesService.getIntendedUses(serviceId).stream()
            .filter(candidate -> intendedUseId.equals(candidate.id()))
            .findFirst()
            .orElseThrow(() -> new NotFoundException("IntendedUse not found for this service"));

        if (relyingParty.revokedAt() != null || !"active".equals(service.status())) {
            throw new BadRequestException("The WRP and WRPS must be active to revoke an IntendedUse");
        }

        try {
            relyingPartiesService.revokeIntendedUse(serviceId, intendedUse.id());
        } catch (ResourceAccessException exception) {
            throw new IntendedUseRevocationUnconfirmedException(exception);
        }

        redirectAttributes.addFlashAttribute("intendedUseSuccess",
            "Føremålet «%s» er revokert.".formatted(intendedUse.getDisplayLabel()));

        return new ModelAndView(
            "redirect:" + AdministrationNavigation.serviceUrl(relyingPartyId, serviceId, returnUrl));
    }

    private void validateForm(IntendedUseForm form, BindingResult bindingResult) {
        if (!form.hasCompletePurposes()) {
            bindingResult.rejectValue("purpose", "incomplete",
                "Fyll ut både språk og føremål på kvar linje.");
        } else if (!form.hasValidPurposeLanguages()) {
            bindingResult.rejectValue("purpose", "invalid",
                "Skriv språket som språkkode, til dømes nb, nn eller en.");
        } else if (!form.hasUniquePurposeLanguages()) {
            bindingResult.rejectValue("purpose", "duplicate",
                "Kvart språk kan berre ha eitt føremål.");
        }

        if (!form.hasValidPrivacyPolicyType()) {
            bindingResult.rejectValue("privacyPolicyType", "invalid",
                "Vel ein type personvernreglar frå lista.");
        }

        if (!form.hasValidPrivacyPolicyUri()) {
            bindingResult.rejectValue("privacyPolicyUri", "invalid",
                "Skriv inn ei fullstendig adresse til personvernreglane.");
        }
    }

    private ModelAndView formView(
        V2RegisterClient.RelyingParty relyingParty,
        V2RegisterClient.ServiceSummary service,
        IntendedUseForm form,
        BindingResult bindingResult,
        String returnUrl
    ) {
        form.addDefaultPurposeRow();
        ModelAndView modelAndView = new ModelAndView("intended_use_form_view");
        modelAndView.addAllObjects(bindingResult.getModel());
        modelAndView.addObject("relyingPartyId", relyingParty.id());
        modelAndView.addObject("serviceId", service.id());
        modelAndView.addObject("emptyCredential", new IntendedUseForm.Credential());
        modelAndView.addObject("returnUrl", DetailedViewController.validSearchUrl(returnUrl));
        modelAndView.addObject("detailsUrl",
            AdministrationNavigation.serviceUrl(relyingParty.id(), service.id(), returnUrl));
        modelAndView.addObject("breadcrumbs", AdministrationNavigation.serviceBreadcrumbs(
            userAuthorityService.userHasAdminAuthority(), relyingParty, service, returnUrl,
            new AdministrationNavigation.Breadcrumb("Legg til føremål", null)));

        return modelAndView;
    }
}
