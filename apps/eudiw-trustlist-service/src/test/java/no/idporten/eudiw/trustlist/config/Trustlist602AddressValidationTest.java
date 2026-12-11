package no.idporten.eudiw.trustlist.config;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import no.idporten.eudiw.trustlist.domain.Address;
import no.idporten.eudiw.trustlist.domain.TSName;
import no.idporten.eudiw.trustlist.domain.TSUri;
import no.idporten.eudiw.trustlist.domain.etsi602.InformationUri;
import no.idporten.eudiw.trustlist.domain.etsi602.ListAndSchemeInformation;
import no.idporten.eudiw.trustlist.domain.etsi602.SchemeOperator;
import no.idporten.eudiw.trustlist.domain.etsi602.TeAddress;
import no.idporten.eudiw.trustlist.domain.etsi602.TeElectronicAddress;
import no.idporten.eudiw.trustlist.domain.etsi602.TrustedEntity;
import no.idporten.eudiw.trustlist.domain.etsi602.TrustedEntityInformation;
import no.idporten.eudiw.trustlist.domain.etsi602.Trustlist;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.net.URI;
import java.time.ZonedDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class Trustlist602AddressValidationTest {
    @Test
    @DisplayName("Should report the entity when its address is missing")
    void shouldReportTheEntityWhenItsAddressIsMissing() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            Trustlist602Properties properties = properties(null);

            assertTrue(validator.validate(properties).stream().anyMatch(violation ->
                    violation.getPropertyPath().toString().contains("trustedEntities[provider].trustedEntityInformation.teAddress")));
        }
    }

    @Test
    @DisplayName("Should report the email when an entity electronic address is incomplete")
    void shouldReportTheEmailWhenAnEntityElectronicAddressIsIncomplete() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            TeAddress address = new TeAddress(new TeElectronicAddress("", URI.create("https://example.org"), null),
                    new Address("Street", "1234", "Oslo", "NO"));

            assertTrue(validator.validate(properties(address)).stream().anyMatch(violation ->
                    violation.getPropertyPath().toString().contains("teElectronicAddress.email")));
        }
    }

    private static Trustlist602Properties properties(TeAddress address) {
        Address postal = new Address("Street", "1234", "Oslo", "NO");
        SchemeOperator operator = new SchemeOperator(new TSName("Operator", "Operator"), postal,
                "mailto:operator@example.org", "https://example.org");
        ListAndSchemeInformation scheme = new ListAndSchemeInformation(new TSName("List", "List"), BigInteger.ONE,
                ZonedDateTime.parse("2025-01-01T00:00:00Z"), URI.create("urn:example:list"),
                new TSUri("https://example.org", "https://example.org"), URI.create("urn:example:status"),
                "https://example.org/rules", operator, URI.create("https://example.org/policy"));
        TrustedEntityInformation information = new TrustedEntityInformation("Provider", "Provider ID",
                new InformationUri("https://example.org", null, "urn:example:provider"), address);
        Trustlist list = new Trustlist("/list", "key", scheme, Map.of("provider", new TrustedEntity(information, null)));
        return new Trustlist602Properties(Map.of("test", list));
    }
}
