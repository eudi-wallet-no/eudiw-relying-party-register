package no.eudiw.rp.register.wrprc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record WrprcPayloadAttributes(
    String name,
    List<String> legalNames,
    OrganizationIdentifier sub,
    String country,
    String registryUri,
    List<LocalizedValue> serviceDescriptions,
    List<String> entitlements,
    List<String> privacyPolicyUris,
    List<String> infoUris,
    String supportUri,
    SupervisoryAuthority supervisoryAuthority,
    boolean publicBody,
    List<LocalizedValue> purposes,
    String intendedUseIdentifier,
    List<CredentialAttributes> credentials,
    List<ProvidedAttestationAttributes> providesAttestations
) {
    public WrprcPayloadAttributes {
        legalNames = List.copyOf(legalNames);
        serviceDescriptions = List.copyOf(serviceDescriptions);
        entitlements = List.copyOf(entitlements);
        privacyPolicyUris = List.copyOf(privacyPolicyUris);
        infoUris = List.copyOf(infoUris);
        purposes = List.copyOf(purposes);
        credentials = List.copyOf(credentials);
        providesAttestations = List.copyOf(providesAttestations);
    }

    public record LocalizedValue(String language, String value) { }

    public record SupervisoryAuthority(String email, String phone, String uri) { }

    public record CredentialAttributes(String format, Map<String, Object> meta, List<Map<String, Object>> claim) {
        public CredentialAttributes {
            meta = immutableMap(meta);
            claim = claim.stream().map(WrprcPayloadAttributes::immutableMap).toList();
        }
    }

    public record ProvidedAttestationAttributes(String format, Map<String, Object> meta) {
        public ProvidedAttestationAttributes {
            meta = immutableMap(meta);
        }
    }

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
