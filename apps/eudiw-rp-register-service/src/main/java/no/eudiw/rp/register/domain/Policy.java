package no.eudiw.rp.register.domain;

public record Policy(String type, String policyURI) {
    public static final String PRIVACY_STATEMENT_TYPE = "http://data.europa.eu/eudi/policy/privacy-statement";
}
