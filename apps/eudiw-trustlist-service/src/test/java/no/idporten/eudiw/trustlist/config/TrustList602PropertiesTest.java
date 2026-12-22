package no.idporten.eudiw.trustlist.config;

import no.idporten.eudiw.trustlist.domain.etsi602.ListAndSchemeInformation;
import no.idporten.eudiw.trustlist.domain.etsi602.Trustlist;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("junit")
class TrustList602PropertiesTest {

    @Autowired
    private Trustlist602Properties properties;

    @Test
    @DisplayName("Configured trustlists have paths")
    void pathIsNotEmpty() {
        assertNotNull(properties);
        assertNotNull(properties.tsl602());
        for (Trustlist tl : properties.tsl602().values()) {
            assertNotNull(tl);
            assertNotNull(tl.path());
            assertFalse(tl.path().isEmpty(), "Path should not be empty");
        }
    }

    @Test
    @DisplayName("Configured trustlists have scheme information")
    void schemeInformationHasContentForTrustlist() {
        assertNotNull(properties);
        assertNotNull(properties.tsl602());
        for (Trustlist tl : properties.tsl602().values()) {
            ListAndSchemeInformation tlSchemeInformation = tl.schemeInformation();
            assertNotNull(tlSchemeInformation);
            assertNotNull(tlSchemeInformation.schemeName());
            assertNotNull(tlSchemeInformation.listIssueDateTime());
            assertNotNull(tlSchemeInformation.informationUris());
            assertNotNull(tlSchemeInformation.schemeTypeCommunityRules());
            assertNotNull(tlSchemeInformation.loteType());
            assertNotNull(tlSchemeInformation.sequenceNumber());
            assertNotNull(tlSchemeInformation.statusDeterminationApproach());
            assertNotNull(tlSchemeInformation.schemeName());
            assertFalse(tlSchemeInformation.schemeName().langEn().isEmpty(), "scheme name EN should not be empty");
            assertFalse(tlSchemeInformation.schemeName().langNo().isEmpty(), "scheme name NO should not be empty");
            assertNotNull(tlSchemeInformation.informationUris(), "scheme informationUris should not be null");
            assertNotNull(tlSchemeInformation.informationUris().langNo(), "scheme informationUri for NO should not be null");
            assertNotNull(tlSchemeInformation.informationUris().langEn(), "scheme informationUri for EN should not be null");
            assertFalse(tlSchemeInformation.schemeTypeCommunityRules().isEmpty(), "scheme type community rules should not be empty");
            assertNotNull(tlSchemeInformation.loteType(), "lote type should not be empty");
            assertNotEquals(tlSchemeInformation.sequenceNumber(), new BigInteger(String.valueOf(0)), "sequence number in scheme information should not be zero");
            assertNotNull(tlSchemeInformation.statusDeterminationApproach(), "status determination approach should not be empty");

        }
    }


}