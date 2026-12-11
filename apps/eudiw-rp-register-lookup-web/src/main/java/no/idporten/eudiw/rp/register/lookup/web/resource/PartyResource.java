package no.idporten.eudiw.rp.register.lookup.web.resource;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PartyResource(
    UUID id,
    String orgno,
    String tradeName,
    @JsonProperty("isPSB") boolean publicSector,
    String country,
    LocalDate revokedAt,
    long createdMs,
    long lastUpdatedMs,
    LegalPerson legalPerson
) {
    public ServiceStatus effectiveStatus() {
        return revokedAt == null ? ServiceStatus.ACTIVE : ServiceStatus.REVOKED;
    }

    public String displayName() {
        if (legalPerson != null && legalPerson.legalName() != null && !legalPerson.legalName().isEmpty()) {
            return legalPerson.legalName().getFirst();
        }

        return tradeName == null || tradeName.isBlank() ? orgno : tradeName;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record LegalPerson(List<String> legalName) { }
}
