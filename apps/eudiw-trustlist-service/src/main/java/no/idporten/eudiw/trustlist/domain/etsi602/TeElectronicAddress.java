package no.idporten.eudiw.trustlist.domain.etsi602;

import jakarta.validation.constraints.NotBlank;

public record TeElectronicAddress(
        @NotBlank String email,
        String web,
        @NotBlank String phoneNumber
) {

}
