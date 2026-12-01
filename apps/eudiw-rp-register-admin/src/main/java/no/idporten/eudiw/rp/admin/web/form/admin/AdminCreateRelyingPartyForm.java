package no.idporten.eudiw.rp.admin.web.form.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import no.idporten.eudiw.rp.admin.validation.SaneStringConstraint;
import no.idporten.eudiw.rp.admin.validation.SaneStringValidator;
import no.idporten.eudiw.rp.admin.integrations.registerservice.V2RegisterClient;
import no.idporten.eudiw.rp.admin.web.form.RelyingPartyEntitlementFormField;
import no.idporten.validators.orgnr.Orgnr;

import java.util.ArrayList;
import java.util.List;

@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@With
@EqualsAndHashCode
public class AdminCreateRelyingPartyForm {

    @Orgnr(message = "Kontroller organisasjonsnummeret og skriv det med ni siffer.")
    @NotNull
    private String orgno = "";

    @SaneStringConstraint(message =
        "Bruk høgst 255 teikn. Bruk berre norske bokstavar, tal, mellomrom og symbola "
            + SaneStringValidator.ALLOWED_SYMBOLS)
    @NotBlank(message = "Skriv inn tenestenamn.")
    private String tradeName = "";

    @Valid
    @NotEmpty(message = "Vel minst ei rolle.")
    private List<RelyingPartyEntitlementFormField> entitlements = new ArrayList<>();

    public V2RegisterClient.CreateInstanceRequest toRequest() {
        return new V2RegisterClient.CreateInstanceRequest(
            this.orgno,
            this.tradeName,
            this.getEntitlements()
                .stream()
                .filter(RelyingPartyEntitlementFormField::isSet)
                .map(entitlement -> new V2RegisterClient.RoleRequest(entitlement.getEntitlement()))
                .toList()
        );
    }

    public List<String> getEntitlementValues() {
        return entitlements.stream()
                           .map(RelyingPartyEntitlementFormField::getEntitlement)
                           .toList();
    }
}
