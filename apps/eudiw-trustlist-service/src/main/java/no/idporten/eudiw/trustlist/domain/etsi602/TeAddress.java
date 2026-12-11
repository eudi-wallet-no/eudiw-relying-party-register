package no.idporten.eudiw.trustlist.domain.etsi602;

import no.idporten.eudiw.trustlist.domain.Address;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record TeAddress(
        @Valid @NotNull TeElectronicAddress teElectronicAddress,
        @Valid @NotNull Address postalAddress
) {
}
