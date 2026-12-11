package no.idporten.eudiw.trustlist.domain.etsi602;

import java.net.URI;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record TeElectronicAddress(
        @NotBlank String email,
        @NotNull URI web,
        String phoneNumber
) {

}
