package no.eudiw.rp.register.wrprc;

import no.eudiw.rp.register.config.SupervisoryAuthorityProperties;
import no.eudiw.rp.register.config.WrpApiProperties;
import no.eudiw.rp.register.domain.Credential;
import no.eudiw.rp.register.domain.IntendedUse;
import no.eudiw.rp.register.domain.LegalPerson;
import no.eudiw.rp.register.domain.Policy;
import no.eudiw.rp.register.domain.ServiceReference;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.CredentialAttributes;
import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.IdentifierAttributes;
import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.LocalizedValue;
import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.PolicyReference;
import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.ProvidedAttestation;
import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.ServiceReferenceAttributes;
import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.SupervisoryAuthority;
import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.TrustedAuthorityAttributes;

@Component
public class WrprcPayloadMapper {

    private final WrpApiProperties wrpProperties;
    private final SupervisoryAuthorityProperties authorityProperties;

    public WrprcPayloadMapper(
        WrpApiProperties wrpProperties,
        SupervisoryAuthorityProperties authorityProperties
    ) {
        this.wrpProperties = wrpProperties;
        this.authorityProperties = authorityProperties;
    }

    public WrprcPayloadAttributes map(
        WalletRelyingParty relyingParty,
        WalletRelyingPartyService service,
        IntendedUse intendedUse,
        String wrpacSubjectIdentifier
    ) {
        Objects.requireNonNull(relyingParty, "relyingParty must not be null");
        Objects.requireNonNull(service, "service must not be null");
        if (service.getWalletRelyingParty() != relyingParty) {
            throw new IllegalArgumentException("Service does not belong to the relying party");
        }
        if (intendedUse != null && intendedUse.getWalletRelyingPartyService() != service) {
            throw new IllegalArgumentException("Intended use does not belong to the service");
        }
        if (wrpacSubjectIdentifier == null || wrpacSubjectIdentifier.isBlank()) {
            throw new IllegalArgumentException("WRPAC subject identifier must not be blank");
        }

        LegalPerson legalPerson = relyingParty.getLegalPerson();
        if (legalPerson == null) {
            throw new IllegalArgumentException("WRPRC payload mapping supports legal-person WRPs only");
        }

        List<Policy> applicablePolicies = intendedUse == null
            ? service.getIssuerPolicies()
            : intendedUse.getPrivacyPolicy();

        return new WrprcPayloadAttributes(
            service.getServiceTradeName(),
            legalPerson.getLegalName(),
            wrpacSubjectIdentifier,
            relyingParty.getCountry(),
            wrpProperties.registryUri(),
            localizedValues(service.getSrvDescription()),
            service.getEntitlements(),
            service.getSubEntitlements(),
            service.getUsesIntermediaries().stream()
                .map(WrprcPayloadMapper::serviceReference)
                .toList(),
            applicablePolicies.stream()
                .map(policy -> new PolicyReference(policy.type(), policy.policyURI()))
                .toList(),
            relyingParty.getInfoURI(),
            service.getSupportUri(),
            supervisoryAuthority(),
            relyingParty.isPSB(),
            intendedUse == null ? List.of() : localizedValues(intendedUse.getPurpose()),
            intendedUse == null ? null : intendedUse.getIntendedUseIdentifier(),
            intendedUse == null ? List.of() : intendedUse.getCredentials().stream()
                .map(WrprcPayloadMapper::credential)
                .toList(),
            service.getProvidesAttestations().stream()
                .map(attestation -> new ProvidedAttestation(
                    attestation.format(),
                    attestation.type(),
                    attestation.trustedAuthorities().stream()
                        .map(authority -> new TrustedAuthorityAttributes(
                            authority.frameworkType(),
                            authority.value(),
                            authority.isLOTE()
                        ))
                        .toList()
                ))
                .toList()
        );
    }

    private SupervisoryAuthority supervisoryAuthority() {
        return new SupervisoryAuthority(
            authorityProperties.name(),
            authorityProperties.country(),
            optionalValue(authorityProperties.email()),
            optionalValue(authorityProperties.phone()),
            optionalValue(authorityProperties.formUri())
        );
    }

    private static List<LocalizedValue> localizedValues(
        List<no.eudiw.rp.register.domain.MultiLangString> values
    ) {
        if (values == null) {
            return List.of();
        }
        return values.stream()
            .map(value -> new LocalizedValue(value.lang(), value.content()))
            .toList();
    }

    private static CredentialAttributes credential(no.eudiw.rp.register.domain.Credential credential) {
        return new CredentialAttributes(credential.getFormat(), credential.getMeta(), credential.getClaims());
    }

    private static ServiceReferenceAttributes serviceReference(ServiceReference reference) {
        return new ServiceReferenceAttributes(
            reference.identifier().stream()
                .map(identifier -> new IdentifierAttributes(identifier.type(), identifier.identifier()))
                .toList(),
            reference.serviceIdentifier(),
            reference.registryURI()
        );
    }

    private static List<String> optionalValue(String value) {
        return value == null || value.isBlank() ? List.of() : List.of(value);
    }
}
