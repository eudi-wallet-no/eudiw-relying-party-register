package no.idporten.eudiw.rp.register.lookup.web.resource;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

public enum ServiceStatus {
    @JsonProperty("active")
    ACTIVE,

    @JsonProperty("suspended")
    SUSPENDED,

    @JsonProperty("revoked")
    REVOKED,

    UNKNOWN;

    @JsonCreator
    public static ServiceStatus fromValue(String value) {
        return switch (value) {
            case "active" -> ACTIVE;
            case "suspended" -> SUSPENDED;
            case "revoked" -> REVOKED;
            case null, default -> UNKNOWN;
        };
    }
}
