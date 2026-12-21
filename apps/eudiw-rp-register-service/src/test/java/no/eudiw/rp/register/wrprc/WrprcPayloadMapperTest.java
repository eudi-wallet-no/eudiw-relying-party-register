package no.eudiw.rp.register.wrprc;

import no.eudiw.rp.register.config.SupervisoryAuthorityProperties;
import no.eudiw.rp.register.config.WrpApiProperties;
import no.eudiw.rp.register.domain.Credential;
import no.eudiw.rp.register.domain.IntendedUse;
import no.eudiw.rp.register.domain.LegalPerson;
import no.eudiw.rp.register.domain.MultiLangString;
import no.eudiw.rp.register.domain.Policy;
import no.eudiw.rp.register.domain.ProvidedAttestation;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WrprcPayloadMapperTest {

    private static final String SERVICE_PROVIDER =
        "https://uri.etsi.org/19475/Entitlement/Service_Provider";
    private static final String NON_QUALIFIED_EAA_PROVIDER =
        "https://uri.etsi.org/19475/Entitlement/Non_Q_EAA_Provider";
    private static final String PAYMENT_SERVICE_PROVIDER_SUB_ENTITLEMENT =
        "https://uri.etsi.org/19475/SubEntitlement/psp/psp-as";

    private final WrprcPayloadMapper mapper = new WrprcPayloadMapper(
        new WrpApiProperties(
            "https://registry.example",
            "https://registry.example/wrp",
            "https://registry.example/wrp/jwks",
            "wrp-signing",
            "wrp-key"
        ),
        new SupervisoryAuthorityProperties("Data Authority", "NO", "+4712345678", "dpa@example.no", null)
    );

    @Test
    @DisplayName("Should map an IntendedUse and retain all registered privacy policy URIs")
    void shouldMapIntendedUseAndRetainAllPrivacyPolicyUris() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setSrvDescription(List.of(new MultiLangString("en-GB", "Service description")));
        service.setSupportUri("https://service.example/support");
        service.setEntitlements(List.of(SERVICE_PROVIDER));
        service.setSubEntitlements(List.of(PAYMENT_SERVICE_PROVIDER_SUB_ENTITLEMENT));

        IntendedUse intendedUse = new IntendedUse(
            "age-check",
            "2026-01-01",
            null,
            List.of(new MultiLangString("en-GB", "Confirm the user is over 18")),
            List.of(
                new Policy(Policy.PRIVACY_STATEMENT_TYPE, "https://service.example/privacy/en"),
                new Policy(Policy.PRIVACY_STATEMENT_TYPE, "https://service.example/privacy/nb")
            )
        );
        intendedUse.setCredentials(List.of(new Credential(
            "dc+sd-jwt",
            Map.of("vct_values", List.of("urn:example:pid")),
            List.of(Map.of("path", List.of("age_over_18")))
        )));
        service.setIntendedUses(List.of(intendedUse));

        WrprcPayloadAttributes result = mapper.map(relyingParty, service, intendedUse);

        assertEquals("Service Trade Name", result.name());
        assertEquals("Example Legal Name", result.legalName());
        assertEquals("NTRNO-NOFOR.991825827", result.sub().value());
        assertEquals("https://registry.example/wrp", result.registryUri());
        assertEquals(
            List.of(SERVICE_PROVIDER, PAYMENT_SERVICE_PROVIDER_SUB_ENTITLEMENT),
            result.entitlements()
        );
        assertEquals(
            List.of("https://service.example/privacy/en", "https://service.example/privacy/nb"),
            result.privacyPolicyUris()
        );
        assertEquals("age-check", result.intendedUseIdentifier());
        assertEquals("Confirm the user is over 18", result.purposes().getFirst().value());
        assertEquals("dc+sd-jwt", result.credentials().getFirst().format());
        assertEquals(
            List.of("age_over_18"),
            result.credentials().getFirst().claim().getFirst().get("path")
        );
        assertEquals("dpa@example.no", result.supervisoryAuthority().email());
    }

    @Test
    @DisplayName("Should map issuer policies and provided attestations without an IntendedUse")
    void shouldMapIssuerPoliciesAndProvidedAttestationsWithoutIntendedUse() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setEntitlements(List.of(NON_QUALIFIED_EAA_PROVIDER));
        service.setIssuerPolicies(List.of(new Policy(Policy.PRIVACY_STATEMENT_TYPE, "https://issuer.example/privacy")));
        service.setProvidesAttestations(List.of(
            new ProvidedAttestation("dc+sd-jwt", "https://issuer.example/attestations/example"),
            new ProvidedAttestation("mso_mdoc", "org.iso.18013.5.1.mDL")
        ));

        WrprcPayloadAttributes result = mapper.map(relyingParty, service, null);

        assertEquals(List.of(NON_QUALIFIED_EAA_PROVIDER), result.entitlements());
        assertEquals(List.of("https://issuer.example/privacy"), result.privacyPolicyUris());
        assertEquals(List.of(), result.credentials());
        assertEquals(
            Map.of("vct_values", List.of("https://issuer.example/attestations/example")),
            result.providesAttestations().getFirst().meta()
        );
        assertEquals(
            Map.of("doctype", "org.iso.18013.5.1.mDL"),
            result.providesAttestations().get(1).meta()
        );
    }

    @Test
    @DisplayName("Should include only privacy statement URIs when issuer policies contain different types")
    void shouldIncludeOnlyPrivacyStatementUrisWhenIssuerPoliciesContainDifferentTypes() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setIssuerPolicies(List.of(
            new Policy(Policy.PRIVACY_STATEMENT_TYPE, "https://issuer.example/privacy/en"),
            new Policy("http://data.europa.eu/eudi/policy/terms-and-conditions", "https://issuer.example/terms"),
            new Policy(Policy.PRIVACY_STATEMENT_TYPE, "https://issuer.example/privacy/nb")
        ));

        assertEquals(
            List.of("https://issuer.example/privacy/en", "https://issuer.example/privacy/nb"),
            mapper.map(relyingParty, service, null).privacyPolicyUris()
        );
    }

    @Test
    @DisplayName("Should preserve the configured support URL when mapping the WRPRC")
    void shouldPreserveTheConfiguredSupportUrlWhenMappingTheWrprc() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setSupportUri("https://service.example/support");
        service.setEmail("support@example.test");
        service.setPhone("+4712345678");

        String supportUri = mapper.map(relyingParty, service, null).supportUri();

        assertEquals("https://service.example/support", supportUri);
        assertEquals("https", URI.create(supportUri).getScheme());
    }

    @Test
    @DisplayName("Should derive a mailto support URI when the service only has an email contact")
    void shouldDeriveMailtoSupportUriWhenTheServiceOnlyHasAnEmailContact() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setEmail("support@example.test");

        String supportUri = mapper.map(relyingParty, service, null).supportUri();

        assertEquals("mailto:support@example.test", supportUri);
        assertEquals("mailto", URI.create(supportUri).getScheme());
    }

    @Test
    @DisplayName("Should derive a tel support URI when the service only has a phone contact")
    void shouldDeriveTelSupportUriWhenTheServiceOnlyHasAPhoneContact() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setPhone("+4712345678");

        String supportUri = mapper.map(relyingParty, service, null).supportUri();

        assertEquals("tel:+4712345678", supportUri);
        assertEquals("tel", URI.create(supportUri).getScheme());
    }

    @Test
    @DisplayName("Should prefer the email contact when deriving a support URI from multiple contacts")
    void shouldPreferEmailContactWhenDerivingSupportUriFromMultipleContacts() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setEmail("support@example.test");
        service.setPhone("+4712345678");

        String supportUri = mapper.map(relyingParty, service, null).supportUri();

        assertEquals("mailto:support@example.test", supportUri);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "support#desk@example.test|mailto:support%23desk@example.test",
        "support?desk@example.test|mailto:support%3Fdesk@example.test",
        "support%desk@example.test|mailto:support%25desk@example.test",
        "support&desk@example.test|mailto:support%26desk@example.test",
        "support+desk@example.test|mailto:support%2Bdesk@example.test"
    })
    @DisplayName("Should preserve the recipient when an email address contains URI special characters")
    void shouldPreserveTheRecipientWhenAnEmailAddressContainsUriSpecialCharacters(String email, String expected) {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setEmail(email);

        URI uri = URI.create(mapper.map(relyingParty, service, null).supportUri());

        assertEquals(expected, uri.toASCIIString());
        assertEquals(email, uri.getSchemeSpecificPart());
        assertNull(uri.getFragment());
    }

    @Test
    @DisplayName("Should normalize a formatted international phone number when deriving a support URI")
    void shouldNormalizeAFormattedInternationalPhoneNumberWhenDerivingASupportUri() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setPhone("+47 12 34 56 78");

        assertEquals("tel:+4712345678", URI.create(mapper.map(relyingParty, service, null).supportUri()).toString());
    }

    @Test
    @DisplayName("Should preserve a local phone number with an explicit phone context")
    void shouldPreserveALocalPhoneNumberWithAnExplicitPhoneContext() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setPhone("1234;phone-context=example.test");

        assertEquals("tel:1234;phone-context=example.test", mapper.map(relyingParty, service, null).supportUri());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "12345678", "+47 ext 1234", "+", "1234;phone-context=", "1234;phone-context=123",
        "1234;phone-context=exa mple.test"
    })
    @DisplayName("Should reject a phone contact that cannot form a valid tel URI")
    void shouldRejectAPhoneContactThatCannotFormAValidTelUri(String phone) {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setPhone(phone);

        assertThrows(IllegalArgumentException.class, () -> mapper.map(relyingParty, service, null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-an-email", "bad address@example.test", "a..b@example.test", "a@example..test"})
    @DisplayName("Should reject an invalid email contact instead of falling back to the phone")
    void shouldRejectAnInvalidEmailContactInsteadOfFallingBackToThePhone(String email) {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setEmail(email);
        service.setPhone("+4712345678");

        assertThrows(IllegalArgumentException.class, () -> mapper.map(relyingParty, service, null));
    }

    @Test
    @DisplayName("Should map configured supervisory authority identity and contacts when WRP country differs")
    void shouldMapConfiguredSupervisoryAuthorityIdentityAndContactsWhenWrpCountryDiffers() {
        WalletRelyingParty relyingParty = relyingParty();
        relyingParty.setCountry("SE");
        WalletRelyingPartyService service = service(relyingParty);

        WrprcPayloadAttributes result = mapper.map(relyingParty, service, null);

        assertEquals("SE", result.country());
        assertEquals(
            new WrprcPayloadAttributes.SupervisoryAuthority(
                "Data Authority", "NO", "dpa@example.no", "+4712345678", null
            ),
            result.supervisoryAuthority()
        );
    }

    @Test
    @DisplayName("Should reject an IntendedUse that belongs to another service")
    void shouldRejectAnIntendedUseThatBelongsToAnotherService() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        WalletRelyingPartyService otherService = service(relyingParty);
        IntendedUse intendedUse = new IntendedUse("other-use", "2026-01-01", null, List.of(), List.of());
        otherService.setIntendedUses(List.of(intendedUse));

        assertThrows(
            IllegalArgumentException.class,
            () -> mapper.map(relyingParty, service, intendedUse)
        );
    }

    @Test
    @DisplayName("Should use the first legal name when multiple names are registered")
    void shouldUseTheFirstLegalNameWhenMultipleNamesAreRegistered() {
        WalletRelyingParty relyingParty = relyingParty();
        relyingParty.getLegalPerson().setLegalName(List.of("First legal name", "Second legal name"));
        WalletRelyingPartyService service = service(relyingParty);

        assertEquals("First legal name", mapper.map(relyingParty, service, null).legalName());
    }

    @Test
    @DisplayName("Should reject mapping when the first legal name is missing or blank")
    void shouldRejectMappingWhenTheFirstLegalNameIsMissingOrBlank() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);

        for (List<String> legalNames : Arrays.<List<String>>asList(
            null, List.of(), Arrays.asList(null, "Second name"), List.of(" ", "Second name")
        )) {
            relyingParty.getLegalPerson().setLegalName(legalNames);
            assertThrows(IllegalArgumentException.class, () -> mapper.map(relyingParty, service, null));
        }
    }

    private static WalletRelyingParty relyingParty() {
        WalletRelyingParty relyingParty =
            new WalletRelyingParty("Organization Trade Name", "991825827", false, List.of());
        relyingParty.setLegalPerson(new LegalPerson(List.of("Example Legal Name"), List.of()));
        relyingParty.setInfoURI(List.of("https://organization.example/info"));
        return relyingParty;
    }

    private static WalletRelyingPartyService service(WalletRelyingParty relyingParty) {
        WalletRelyingPartyService service =
            new WalletRelyingPartyService("Service Trade Name", relyingParty, List.of());
        relyingParty.setServices(List.of(service));
        return service;
    }
}
