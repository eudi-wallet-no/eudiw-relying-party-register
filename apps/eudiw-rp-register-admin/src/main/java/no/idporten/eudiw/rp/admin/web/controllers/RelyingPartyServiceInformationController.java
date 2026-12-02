package no.idporten.eudiw.rp.admin.web.controllers;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.web.form.RelyingPartyServiceInformationForm;
import no.idporten.eudiw.rp.admin.web.security.UserAuthorityService;
import no.idporten.logging.audit.Audit;
import no.idporten.logging.audit.AuditIgnore;
import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;

import java.util.Map;
import java.util.UUID;

@Controller
@RequiredArgsConstructor
public class RelyingPartyServiceInformationController {

    static final String FORM_ATTR = "serviceForm";

    private final RelyingPartiesService relyingPartiesService;
    private final UserAuthorityService userAuthorityService;

    @InitBinder(FORM_ATTR)
    public void initBinder(WebDataBinder binder) {
        binder.registerCustomEditor(String.class, new StringTrimmerEditor(true));
        binder.setAllowedFields("serviceTradeName", "serviceIdentifier", "descriptions[*].lang",
            "descriptions[*].content", "supportUri", "email", "phone");
    }

    @GetMapping("/relying-parties/{relyingPartyId}/services/{serviceId}/edit")
    public ModelAndView edit(@PathVariable UUID relyingPartyId, @PathVariable UUID serviceId,
                             @RequestParam(defaultValue = "/search") String returnUrl) {
        var context = AdministrationAccess.authorizedServiceContext(
            relyingPartiesService, userAuthorityService, relyingPartyId, serviceId);

        return formView(context.relyingParty(), context.service(), returnUrl)
            .addObject(FORM_ATTR, RelyingPartyServiceInformationForm.from(context.service()));
    }

    @Audit(auditId = "RELYING-PARTY-SERVICE-INFORMATION-UPDATED", includeResult = false, includeParameters = false)
    @PostMapping("/relying-parties/{relyingPartyId}/services/{serviceId}/edit")
    public ModelAndView update(@PathVariable UUID relyingPartyId, @PathVariable UUID serviceId,
                               @ModelAttribute(FORM_ATTR) @Valid RelyingPartyServiceInformationForm form,
                               @AuditIgnore BindingResult bindingResult,
                               @RequestParam(defaultValue = "/search") String returnUrl) {
        var context = AdministrationAccess.authorizedServiceContext(
            relyingPartiesService, userAuthorityService, relyingPartyId, serviceId);
        var service = context.service();
        validate(form, bindingResult);

        if (bindingResult.hasErrors()) {
            form.addDefaultDescriptionRow();

            return formView(context.relyingParty(), service, returnUrl);
        }

        relyingPartiesService.updateServiceInformation(serviceId, form.toRequest());

        return new ModelAndView(
            "redirect:" + AdministrationNavigation.serviceUrl(relyingPartyId, serviceId, returnUrl));
    }

    private void validate(RelyingPartyServiceInformationForm form, BindingResult bindingResult) {
        if (!form.hasCompleteDescriptions()) {
            bindingResult.rejectValue("descriptions", "incomplete",
                "Fyll ut både språk og skildring på kvar linje.");
        } else if (!form.hasValidDescriptionLanguages()) {
            bindingResult.rejectValue("descriptions", "invalid",
                "Skriv språket som språkkode, til dømes nb, nn eller en.");
        } else if (!form.hasUniqueDescriptionLanguages()) {
            bindingResult.rejectValue("descriptions", "duplicate",
                "Kvart språk kan berre ha éi skildring.");
        } else if (!form.hasDescription()) {
            bindingResult.rejectValue("descriptions", "required", "Skriv inn tenesteskildring.");
        }

        if (!form.hasValidSupportUri()) {
            bindingResult.rejectValue("supportUri", "invalid",
                "Skriv inn ei fullstendig adresse, til dømes https://digdir.no/stotte.");
        }

        if (!form.hasContactInformation()) {
            bindingResult.rejectValue("supportUri", "required",
                "Skriv inn støtteadresse, e-post eller telefon.");
        }
    }

    private ModelAndView formView(V2RegisterClient.RelyingParty relyingParty,
                                  V2RegisterClient.ServiceSummary service, String returnUrl) {
        return new ModelAndView("service_information_form_view", Map.of(
            "relyingPartyId", relyingParty.id(),
            "service", service,
            "returnUrl", DetailedViewController.validSearchUrl(returnUrl),
            "detailsUrl", AdministrationNavigation.serviceUrl(relyingParty.id(), service.id(), returnUrl),
            "breadcrumbs", AdministrationNavigation.serviceBreadcrumbs(
                userAuthorityService.userHasAdminAuthority(), relyingParty, service, returnUrl,
                new AdministrationNavigation.Breadcrumb("Endre grunnopplysningar om tenesta", null))));
    }
}
