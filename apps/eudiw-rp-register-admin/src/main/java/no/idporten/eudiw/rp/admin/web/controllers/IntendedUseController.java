package no.idporten.eudiw.rp.admin.web.controllers;

import lombok.RequiredArgsConstructor;
import no.idporten.eudiw.rp.admin.service.RelyingPartiesService;
import no.idporten.eudiw.rp.admin.service.exception.BadRequestException;
import no.idporten.eudiw.rp.admin.service.exception.IntendedUseRevocationUnconfirmedException;
import no.idporten.eudiw.rp.admin.service.exception.NotFoundException;
import no.idporten.eudiw.rp.admin.web.form.IntendedUseForm;
import no.idporten.eudiw.rp.admin.web.form.IntendedUseMapper;
import no.idporten.eudiw.rp.admin.web.resource.IntendedUsePolicyTypeResource;
import no.idporten.eudiw.rp.admin.web.resource.RelyingPartyResource;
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

import java.util.List;
import java.util.UUID;

@Controller
@RequiredArgsConstructor
public class IntendedUseController {

    static final String FORM_ATTR = "intendedUseForm";

    private final RelyingPartiesService relyingPartiesService;
    private final UserAuthorityService userAuthorityService;

    @InitBinder(FORM_ATTR)
    public void initBinder(WebDataBinder binder) {
        binder.registerCustomEditor(String.class, new StringTrimmerEditor(true));
        binder.setAutoGrowCollectionLimit(1000);
        binder.setAllowedFields("purpose[*].lang", "purpose[*].content", "privacyPolicyType", "privacyPolicyUri",
            "credentials[*].name", "credentials[*].format", "credentials[*].vct",
            "credentials[*].doctype", "credentials[*].claimPaths");
    }

    @GetMapping("/service/intended-use/create/{id}")
    public ModelAndView createForm(
        @PathVariable UUID id,
        @RequestParam(defaultValue = "/search") String returnUrl
    ) {
        // TODO: Legg inn kontroll mot revokert/inaktiv status før oppretting av føremål.
        var registration = getAuthorizedRegistration(id);
        var privacyPolicyTypes = relyingPartiesService.getIntendedUsePolicyTypes();
        var form = new IntendedUseForm();
        if (!privacyPolicyTypes.isEmpty()) {
            form.setPrivacyPolicyType(privacyPolicyTypes.getFirst().value());
        }
        form.getCredentials().add(new IntendedUseForm.Credential());
        var bindingResult = new BeanPropertyBindingResult(form, FORM_ATTR);

        return formView(registration, form, bindingResult, returnUrl, privacyPolicyTypes);
    }

    @Audit(auditId = "RELYING-PARTY-INTENDED-USE-CREATED", includeResult = false, includeParameters = false)
    @PostMapping("/service/intended-use/create/{id}")
    public ModelAndView create(
        @PathVariable UUID id,
        @ModelAttribute(FORM_ATTR) IntendedUseForm form,
        @AuditIgnore BindingResult bindingResult,
        @RequestParam(defaultValue = "/search") String returnUrl
    ) {
        // TODO: Legg inn kontroll mot revokert/inaktiv status før oppretting av føremål.
        var registration = getAuthorizedRegistration(id);
        var privacyPolicyTypes = relyingPartiesService.getIntendedUsePolicyTypes();
        form.addDefaultPurposeRow();
        validateForm(form, bindingResult, privacyPolicyTypes);

        if (bindingResult.hasErrors()) {
            return formView(registration, form, bindingResult, returnUrl, privacyPolicyTypes);
        }

        IntendedUseMapper.MappingResult mappingResult = IntendedUseMapper.toCreateRequest(form);
        if (mappingResult.hasError()) {
            bindingResult.rejectValue(mappingResult.errorField(), mappingResult.errorCode(), mappingResult.errorMessage());
            return formView(registration, form, bindingResult, returnUrl, privacyPolicyTypes);
        }

        try {
            relyingPartiesService.createIntendedUse(registration.relyingPartyServiceId(), mappingResult.request());
        } catch (NotFoundException exception) {
            bindingResult.reject("inactive",
                "Tenesta eller brukarstaden er ikkje lenger tilgjengeleg. Kontroller statusen og prøv igjen.");
            return formView(registration, form, bindingResult, returnUrl, privacyPolicyTypes);
        } catch (BadRequestException exception) {
            bindingResult.reject("rejected",
                "Verdiane kunne ikkje lagrast. Kontroller føremålet, adressa til personvernreglane og attributtstiane.");
            return formView(registration, form, bindingResult, returnUrl, privacyPolicyTypes);
        }

        return new ModelAndView("redirect:" + DetailedViewController.detailsUrl(registration.id(), returnUrl));
    }

    @Audit(auditId = "RELYING-PARTY-INTENDED-USE-REVOKED", includeResult = false, includeParameters = false)
    @PostMapping("/service/intended-use/revoke/{id}/{intendedUseId}")
    public ModelAndView revoke(
        @PathVariable UUID id,
        @PathVariable UUID intendedUseId,
        @RequestParam(defaultValue = "/search") String returnUrl,
        @AuditIgnore RedirectAttributes redirectAttributes
    ) {
        var registration = getAuthorizedRegistration(id);
        var intendedUse = registration.intendedUses().stream()
            .filter(candidate -> intendedUseId.equals(candidate.id()))
            .findFirst()
            .orElseThrow(() -> new NotFoundException("IntendedUse not found for this service"));

        if (!registration.canRevokeIntendedUses()) {
            throw new BadRequestException("The WRP and WRPS must be active to revoke an IntendedUse");
        }

        try {
            relyingPartiesService.revokeIntendedUse(registration.relyingPartyServiceId(), intendedUse.id());
        } catch (ResourceAccessException exception) {
            throw new IntendedUseRevocationUnconfirmedException(exception);
        }

        redirectAttributes.addFlashAttribute("intendedUseSuccess",
            "Føremålet «%s» er revokert.".formatted(intendedUse.getDisplayLabel()));

        return new ModelAndView("redirect:" + DetailedViewController.detailsUrl(registration.id(), returnUrl));
    }

    private void validateForm(
        IntendedUseForm form,
        BindingResult bindingResult,
        List<IntendedUsePolicyTypeResource> privacyPolicyTypes
    ) {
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

        if (!form.hasValidPrivacyPolicyType(privacyPolicyTypes)) {
            bindingResult.rejectValue("privacyPolicyType", "invalid",
                "Vel ein gyldig type personvernreglar.");
        }

        if (!form.hasValidPrivacyPolicyUri()) {
            bindingResult.rejectValue("privacyPolicyUri", "invalid",
                "Skriv inn ei fullstendig adresse til personvernreglane.");
        }
    }

    private ModelAndView formView(
        RelyingPartyResource registration,
        IntendedUseForm form,
        BindingResult bindingResult,
        String returnUrl,
        List<IntendedUsePolicyTypeResource> privacyPolicyTypes
    ) {
        form.addDefaultPurposeRow();
        ModelAndView modelAndView = new ModelAndView("intended_use_form_view");
        modelAndView.addAllObjects(bindingResult.getModel());
        modelAndView.addObject("registration", registration);
        modelAndView.addObject("privacyPolicyTypes", privacyPolicyTypes);
        modelAndView.addObject("emptyCredential", new IntendedUseForm.Credential());
        modelAndView.addObject("returnUrl", DetailedViewController.validSearchUrl(returnUrl));
        modelAndView.addObject("detailsUrl", DetailedViewController.detailsUrl(registration.id(), returnUrl));
        return modelAndView;
    }

    private RelyingPartyResource getAuthorizedRegistration(UUID id) {
        var registration = relyingPartiesService.get(id);
        userAuthorityService.assertUserHasAccessTo(registration.orgno());
        return registration;
    }
}
