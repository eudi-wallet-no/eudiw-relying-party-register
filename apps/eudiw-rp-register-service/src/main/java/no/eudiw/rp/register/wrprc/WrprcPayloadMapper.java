package no.eudiw.rp.register.wrprc;

import no.eudiw.rp.register.config.SupervisoryAuthorityProperties;
import no.eudiw.rp.register.config.WrpApiProperties;
import no.eudiw.rp.register.domain.IntendedUse;
import no.eudiw.rp.register.domain.LegalPerson;
import no.eudiw.rp.register.domain.Policy;
import no.eudiw.rp.register.domain.ProvidedAttestation;
import no.eudiw.rp.register.domain.WalletRelyingParty;
import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.CredentialAttributes;
import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.LocalizedValue;
import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.ProvidedAttestationAttributes;
import static no.eudiw.rp.register.wrprc.WrprcPayloadAttributes.SupervisoryAuthority;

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
        IntendedUse intendedUse
    ) {
        Objects.requireNonNull(relyingParty, "relyingParty must not be null");
        Objects.requireNonNull(service, "service must not be null");
        WalletRelyingParty serviceOwner = service.getWalletRelyingParty();
        if (serviceOwner != relyingParty && (serviceOwner == null || serviceOwner.getId() == null
            || !serviceOwner.getId().equals(relyingParty.getId()))) {
            throw new IllegalArgumentException("Service does not belong to the relying party");
        }
        WalletRelyingPartyService intendedUseOwner = intendedUse == null
            ? null : intendedUse.getWalletRelyingPartyService();
        if (intendedUse != null && intendedUseOwner != service
            && (intendedUseOwner == null || intendedUseOwner.getId() == null
                || !intendedUseOwner.getId().equals(service.getId()))) {
            throw new IllegalArgumentException("Intended use does not belong to the service");
        }

        LegalPerson legalPerson = relyingParty.getLegalPerson();
        if (legalPerson == null) {
            throw new IllegalArgumentException("WRPRC payload mapping supports legal-person WRPs only");
        }
        List<String> legalNames = legalPerson.getLegalName();
        if (legalNames == null || legalNames.isEmpty()
            || legalNames.getFirst() == null || legalNames.getFirst().isBlank()) {
            throw new IllegalArgumentException("First legal name must not be blank");
        }

        List<Policy> applicablePolicies = intendedUse == null
            ? service.getIssuerPolicies()
            : intendedUse.getPrivacyPolicy();

        return new WrprcPayloadAttributes(
            service.getServiceTradeName(),
            legalNames.getFirst(),
            OrganizationIdentifier.fromOrganizationNumber(relyingParty.getOrgno()),
            relyingParty.getCountry(),
            wrpProperties.registryUri(),
            localizedValues(service.getSrvDescription()),
            Stream.concat(service.getEntitlements().stream(), service.getSubEntitlements().stream())
                .distinct()
                .toList(),
            applicablePolicies.stream()
                .filter(policy -> Policy.PRIVACY_STATEMENT_TYPE.equals(policy.type()))
                .map(Policy::policyURI)
                .toList(),
            relyingParty.getInfoURI(),
            supportUri(service),
            supervisoryAuthority(),
            relyingParty.isPSB(),
            intendedUse == null ? List.of() : localizedValues(intendedUse.getPurpose()),
            intendedUse == null ? null : intendedUse.getIntendedUseIdentifier(),
            intendedUse == null ? List.of() : intendedUse.getCredentials().stream()
                .map(WrprcPayloadMapper::credential)
                .toList(),
            service.getProvidesAttestations().stream()
                .map(WrprcPayloadMapper::providedAttestation)
                .toList()
        );
    }

    private SupervisoryAuthority supervisoryAuthority() {
        return new SupervisoryAuthority(
            authorityProperties.name(),
            authorityProperties.country(),
            authorityProperties.email(),
            authorityProperties.phone(),
            authorityProperties.formUri()
        );
    }

    private static String supportUri(WalletRelyingPartyService service) {
        if (hasText(service.getSupportUri())) {
            return service.getSupportUri();
        }
        if (hasText(service.getEmail())) {
            return "mailto:" + service.getEmail();
        }
        if (hasText(service.getPhone())) {
            return "tel:" + service.getPhone();
        }
        return null;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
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

    private static ProvidedAttestationAttributes providedAttestation(ProvidedAttestation attestation) {
        Map<String, Object> meta = switch (attestation.format()) {
            case "dc+sd-jwt" -> Map.of("vct_values", List.of(attestation.type()));
            case "mso_mdoc" -> Map.of("doctype", attestation.type());
            default -> throw new IllegalArgumentException(
                "Unsupported provided-attestation format: " + attestation.format()
            );
        };
        return new ProvidedAttestationAttributes(attestation.format(), meta);
    }
}
