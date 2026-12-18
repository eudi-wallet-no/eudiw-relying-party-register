package no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record IntendedUseResource(
    @JsonProperty("createdAt")
    String createdAt,

    @JsonProperty("revokedAt")
    String revokedAt,

    @JsonProperty("purpose")
    List<MultiLangStringResource> purpose,

    @JsonProperty("privacyPolicy")
    List<PolicyResource> privacyPolicy,

    @JsonProperty("credentials")
    List<IntendedUseCredentialResource> credentials
) {
    public boolean active() {
        return revokedAt == null;
    }
}
