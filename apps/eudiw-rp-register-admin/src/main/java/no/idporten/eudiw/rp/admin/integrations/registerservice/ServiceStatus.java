package no.idporten.eudiw.rp.admin.integrations.registerservice;

import com.fasterxml.jackson.annotation.JsonProperty;

public enum ServiceStatus {
    @JsonProperty("active")
    ACTIVE,

    @JsonProperty("suspended")
    SUSPENDED,

    @JsonProperty("revoked")
    REVOKED;

    public static ServiceStatus resolveServiceStatus(ServiceStatus status, boolean active, boolean relyingPartyRevoked) {
        if (relyingPartyRevoked || status == REVOKED) {
            return REVOKED;
        }

        if (status == SUSPENDED || !active) {
            return SUSPENDED;
        }

        return ACTIVE;
    }

    public ServiceStatus resolveInstanceStatus(boolean active) {
        if (!active) {
            return REVOKED;
        }

        return this;
    }

    public boolean revoked() {
        return this == REVOKED;
    }

    public boolean suspended() {
        return this == SUSPENDED;
    }
}
