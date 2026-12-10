package no.idporten.eudiw.trustlist.domain.etsi602;

import java.net.URI;

public record TeElectronicAddress(
        String email,
        URI web,
        String phoneNumber
) {

}
