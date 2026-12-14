package no.idporten.eudiw.trustlist.domain.etsi602;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import no.idporten.eudiw.trustlist.domain.Address;
import no.idporten.eudiw.trustlist.domain.TSName;

public record SchemeOperator(
        @Valid @NotNull TSName name,
        @Valid @NotNull Address postalAddress,
        @NotBlank String email,
        @NotBlank String web
) {
}
