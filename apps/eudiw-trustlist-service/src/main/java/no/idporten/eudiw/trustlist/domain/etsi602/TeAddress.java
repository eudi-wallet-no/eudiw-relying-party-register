package no.idporten.eudiw.trustlist.domain.etsi602;

import no.idporten.eudiw.trustlist.domain.Address;

public record TeAddress(
        TeElectronicAddress teElectronicAddress,
        Address postalAddress
) {
}
