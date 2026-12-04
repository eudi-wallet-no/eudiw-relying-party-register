package no.idporten.eudiw.rp.admin.integrations.registerservice;

import com.fasterxml.jackson.annotation.JsonProperty;

public enum ServiceStatus {
    @JsonProperty("active")
    ACTIVE,

    @JsonProperty("suspended")
    SUSPENDED,

    @JsonProperty("revoked")
    REVOKED
}
