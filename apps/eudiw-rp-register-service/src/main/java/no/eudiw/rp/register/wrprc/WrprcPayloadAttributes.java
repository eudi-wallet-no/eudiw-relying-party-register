package no.eudiw.rp.register.wrprc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record WrprcPayloadAttributes(
    String name,
    List<String> legalNames,
    String subjectIdentifier,
    String country,
    String registryUri,
    List<LocalizedValue> serviceDescriptions,
    List<String> entitlements,
    List<String> subEntitlements,
    List<ServiceReferenceAttributes> usesIntermediaries,
    List<PolicyReference> privacyPolicies,
    List<String> infoUris,
    String supportUri,
    SupervisoryAuthority supervisoryAuthority,
    boolean publicBody,
    List<LocalizedValue> purposes,
    String intendedUseIdentifier,
    List<CredentialAttributes> requestedCredentials,
    List<ProvidedAttestation> providedAttestations
) {
    public WrprcPayloadAttributes {
        legalNames = List.copyOf(legalNames);
        serviceDescriptions = List.copyOf(serviceDescriptions);
        entitlements = List.copyOf(entitlements);
        subEntitlements = List.copyOf(subEntitlements);
        usesIntermediaries = List.copyOf(usesIntermediaries);
        privacyPolicies = List.copyOf(privacyPolicies);
        infoUris = List.copyOf(infoUris);
        purposes = List.copyOf(purposes);
        requestedCredentials = List.copyOf(requestedCredentials);
        providedAttestations = List.copyOf(providedAttestations);
    }

    public record LocalizedValue(String language, String value) { }

    public record PolicyReference(String type, String uri) { }

    public record ServiceReferenceAttributes(
        List<IdentifierAttributes> identifiers,
        String serviceIdentifier,
        String registryUri
    ) {
        public ServiceReferenceAttributes {
            identifiers = List.copyOf(identifiers);
        }
    }

    public record IdentifierAttributes(String type, String identifier) { }

    public record SupervisoryAuthority(
        String name,
        String country,
        List<String> emails,
        List<String> phoneNumbers,
        List<String> formUris
    ) {
        public SupervisoryAuthority {
            emails = List.copyOf(emails);
            phoneNumbers = List.copyOf(phoneNumbers);
            formUris = List.copyOf(formUris);
        }
    }

    public record CredentialAttributes(String format, Map<String, Object> meta, List<Map<String, Object>> claims) {
        public CredentialAttributes {
            meta = immutableMap(meta);
            claims = claims.stream().map(WrprcPayloadAttributes::immutableMap).toList();
        }
    }

    public record ProvidedAttestation(
        String format,
        String type,
        List<TrustedAuthorityAttributes> trustedAuthorities
    ) {
        public ProvidedAttestation {
            trustedAuthorities = List.copyOf(trustedAuthorities);
        }
    }

    public record TrustedAuthorityAttributes(String frameworkType, String value, Boolean isLOTE) { }

    private static Map<String, Object> immutableMap(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> copy.put(key, immutableJsonValue(value)));
        return Collections.unmodifiableMap(copy);
    }

    private static Object immutableJsonValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> {
                if (!(key instanceof String stringKey)) {
                    throw new IllegalArgumentException("JSON object property names must be strings");
                }
                copy.put(stringKey, immutableJsonValue(nestedValue));
            });
            return Collections.unmodifiableMap(copy);
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            list.forEach(item -> copy.add(immutableJsonValue(item)));
            return Collections.unmodifiableList(copy);
        }
        return value;
    }
}
