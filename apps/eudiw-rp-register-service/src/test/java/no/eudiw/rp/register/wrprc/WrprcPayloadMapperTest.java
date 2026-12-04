package no.eudiw.rp.register.wrprc;

import no.eudiw.rp.register.config.SupervisoryAuthorityProperties;
import no.eudiw.rp.register.config.WrpApiProperties;
import no.eudiw.rp.register.domain.Credential;
import no.eudiw.rp.register.domain.IntendedUse;
import no.eudiw.rp.register.domain.LegalPerson;
import no.eudiw.rp.register.domain.MultiLangString;
import no.eudiw.rp.register.domain.Policy;
import no.eudiw.rp.register.domain.ProvidedAttestation;
import no.eudiw.rp.register.domain.Identifier;
import no.eudiw.rp.register.domain.ServiceReference;
import no.eudiw.rp.register.domain.TrustAuthority;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WrprcPayloadMapperTest {

    private static final String SERVICE_PROVIDER =
        "https://uri.etsi.org/19475/Entitlement/Service_Provider";
    private static final String NON_QUALIFIED_EAA_PROVIDER =
        "https://uri.etsi.org/19475/Entitlement/Non_Q_EAA_Provider";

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
        service.setSubEntitlements(List.of("https://example.test/entitlement/age-check"));
        service.setIntermediaryConfiguration(
            false,
            List.of(new ServiceReference(
                List.of(new Identifier("EUID", "NO-123456789")),
                "intermediary-service",
                "https://intermediary.example/registry"
            )),
            List.of()
        );

        IntendedUse intendedUse = new IntendedUse(
            "age-check",
            "2026-01-01",
            null,
            List.of(new MultiLangString("en-GB", "Confirm the user is over 18")),
            List.of(
                new Policy("privacy", "https://service.example/privacy/en"),
                new Policy("privacy", "https://service.example/privacy/nb")
            )
        );
        intendedUse.setCredentials(List.of(new Credential(
            "dc+sd-jwt",
            Map.of("vct_values", List.of("urn:example:pid")),
            List.of(Map.of("path", List.of("age_over_18")))
        )));
        service.setIntendedUses(List.of(intendedUse));

        WrprcPayloadAttributes result = mapper.map(
            relyingParty, service, intendedUse, "NTRNO-NOFOR.123456789");

        assertEquals("Service Trade Name", result.name());
        assertEquals(List.of("Example Legal Name"), result.legalNames());
        assertEquals("NTRNO-NOFOR.123456789", result.subjectIdentifier());
        assertEquals("https://registry.example/wrp", result.registryUri());
        assertEquals(List.of(SERVICE_PROVIDER), result.entitlements());
        assertEquals(
            List.of("https://example.test/entitlement/age-check"),
            result.subEntitlements()
        );
        assertEquals(
            "intermediary-service",
            result.usesIntermediaries().getFirst().serviceIdentifier()
        );
        assertEquals(
            List.of("https://service.example/privacy/en", "https://service.example/privacy/nb"),
            result.privacyPolicies().stream().map(WrprcPayloadAttributes.PolicyReference::uri).toList()
        );
        assertEquals("age-check", result.intendedUseIdentifier());
        assertEquals("Confirm the user is over 18", result.purposes().getFirst().value());
        assertEquals("dc+sd-jwt", result.requestedCredentials().getFirst().format());
        assertEquals(
            List.of("age_over_18"),
            result.requestedCredentials().getFirst().claims().getFirst().get("path")
        );
        assertEquals(List.of("dpa@example.no"), result.supervisoryAuthority().emails());
    }

    @Test
    @DisplayName("Should map issuer policies and provided attestations without an IntendedUse")
    void shouldMapIssuerPoliciesAndProvidedAttestationsWithoutIntendedUse() {
        WalletRelyingParty relyingParty = relyingParty();
        WalletRelyingPartyService service = service(relyingParty);
        service.setEntitlements(List.of(NON_QUALIFIED_EAA_PROVIDER));
        service.setIssuerPolicies(List.of(new Policy("privacy", "https://issuer.example/privacy")));
        service.setProvidesAttestations(List.of(new ProvidedAttestation(
            "dc+sd-jwt",
            "https://issuer.example/attestations/example",
            List.of(new TrustAuthority("authorities", "https://trust.example", false))
        )));

        WrprcPayloadAttributes result = mapper.map(relyingParty, service, null, "NTRNO-NOFOR.123456789");

        assertEquals(List.of(NON_QUALIFIED_EAA_PROVIDER), result.entitlements());
        assertEquals(
            List.of("https://issuer.example/privacy"),
            result.privacyPolicies().stream().map(WrprcPayloadAttributes.PolicyReference::uri).toList()
        );
        assertEquals(List.of(), result.requestedCredentials());
        assertEquals(1, result.providedAttestations().size());
        assertEquals("dc+sd-jwt", result.providedAttestations().getFirst().format());
        assertEquals(
            "https://issuer.example/attestations/example",
            result.providedAttestations().getFirst().type()
        );
        assertEquals(
            "https://trust.example",
            result.providedAttestations().getFirst().trustedAuthorities().getFirst().value()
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
            () -> mapper.map(relyingParty, service, intendedUse, "NTRNO-NOFOR.123456789")
        );
    }

    private static WalletRelyingParty relyingParty() {
        WalletRelyingParty relyingParty =
            new WalletRelyingParty("Organization Trade Name", "123456789", false, List.of());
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
