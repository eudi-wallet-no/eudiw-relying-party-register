package no.eudiw.rp.register.wrprc;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OrganizationIdentifierTest {

    @Test
    @DisplayName("Should format the organization number as an ETSI semantic identifier")
    void shouldFormatOrganizationNumberAsEtsiSemanticIdentifier() {
        OrganizationIdentifier identifier = OrganizationIdentifier.fromOrganizationNumber("991825827");

        assertEquals("NTRNO-NOFOR.991825827", identifier.value());
    }

    @Test
    @DisplayName("Should reject a blank organization number")
    void shouldRejectBlankOrganizationNumber() {
        assertThrows(
            IllegalArgumentException.class,
            () -> OrganizationIdentifier.fromOrganizationNumber(" ")
        );
    }

    @Test
    @DisplayName("Should trim the organization number before formatting")
    void shouldTrimOrganizationNumberBeforeFormatting() {
        OrganizationIdentifier identifier = OrganizationIdentifier.fromOrganizationNumber(" 991825827 ");

        assertEquals("NTRNO-NOFOR.991825827", identifier.value());
    }
}
