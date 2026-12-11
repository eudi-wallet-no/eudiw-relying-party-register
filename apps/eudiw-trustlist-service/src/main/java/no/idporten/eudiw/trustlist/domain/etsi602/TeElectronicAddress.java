package no.idporten.eudiw.trustlist.domain.etsi602;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record TeElectronicAddress(
        @NotBlank String email,
        @NotNull String web,
        String phoneNumber
) {

}
