package no.eudiw.rp.register.wrprc;

import com.fasterxml.jackson.annotation.JsonValue;

public record OrganizationIdentifier(String organizationNumber) {

    private static final String PREFIX = "NTRNO-NOFOR.";

    public OrganizationIdentifier {
        if (organizationNumber == null || organizationNumber.isBlank()) {
            throw new IllegalArgumentException("Organization number must not be blank");
        }
        organizationNumber = organizationNumber.trim();
    }

    public static OrganizationIdentifier fromOrganizationNumber(String orgno) {
        return new OrganizationIdentifier(orgno);
    }

    @JsonValue
    public String value() {
        return PREFIX + organizationNumber;
    }
}
