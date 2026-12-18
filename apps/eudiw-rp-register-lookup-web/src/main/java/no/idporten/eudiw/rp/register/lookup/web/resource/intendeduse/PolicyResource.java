package no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PolicyResource(
    @JsonProperty("type")
    String type,

    @JsonProperty("policyURI")
    String policyUri
) {
    private static final String PRIVACY_STATEMENT_TYPE = "http://data.europa.eu/eudi/policy/privacy-statement";

    public String label() {
        return PRIVACY_STATEMENT_TYPE.equals(type) ? "Personvernerklæring" : type;
    }
}
