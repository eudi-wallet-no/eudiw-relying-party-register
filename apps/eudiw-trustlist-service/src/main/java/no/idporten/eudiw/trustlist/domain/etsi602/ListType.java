package no.idporten.eudiw.trustlist.domain.etsi602;

public enum ListType {
    WALLET("http://uri.etsi.org/19602/LoTEType/EUWalletProvidersList"),
    PID("http://uri.etsi.org/19602/LoTEType/EUPIDProvidersList"),
    ACA("http://uri.etsi.org/19602/LoTEType/EUWRPACProvidersList"),
    PUB_EAA("PUB-EAA"),
    WRPRC("WRPRC"),
    WRPAC("WRPAC");

    private final String value;

    ListType(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
