package no.idporten.eudiw.rp.register.lookup.web.resource.intendeduse;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import no.idporten.eudiw.rp.register.lookup.web.resource.credentials.CredentialResource;
import no.idporten.eudiw.rp.register.lookup.web.resource.credentials.Display;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@JsonIgnoreProperties(ignoreUnknown = true)
public record IntendedUseCredentialResource(
    @JsonProperty("format")
    String format,

    @JsonProperty("meta")
    Map<String, Object> meta,

    @JsonProperty("claims")
    List<Map<String, Object>> claims,

    @JsonProperty("displayName")
    String displayName
) {
    private static final String VCT_VALUES_META_KEY = "vct_values";
    private static final String DOCTYPE_META_KEY = "doctype";
    private static final String CLAIM_PATH_KEY = "path";
    private static final String PATH_SEPARATOR = ".";

    public List<String> credentialTypes() {
        if (meta == null) {
            return List.of(format);
        }

        Object doctype = meta.get(DOCTYPE_META_KEY);
        if (doctype instanceof String value && !value.isBlank()) {
            return List.of(value);
        }

        Object vctValues = meta.get(VCT_VALUES_META_KEY);
        if (vctValues instanceof List<?> values && !values.isEmpty()) {
            return values.stream()
                         .map(String::valueOf)
                         .toList();
        }

        return List.of(format);
    }

    public String displayName(String credentialType, CredentialResource catalogCredential, String locale) {
        String fallback = displayName == null || displayName.isBlank() ? credentialType : displayName;

        if (catalogCredential == null || catalogCredential.getMetadata() == null) {
            return fallback;
        }

        return Display.getDisplayNameForLocale(
            locale, catalogCredential.getMetadata().getCredentialTypeDisplays(), fallback);
    }

    public List<String> attributeNames() {
        if (claims == null) {
            return List.of();
        }

        return claims.stream()
                     .map(this::attributeName)
                     .toList();
    }

    private String attributeName(Map<String, Object> claim) {
        Object path = claim.get(CLAIM_PATH_KEY);
        if (path instanceof List<?> parts) {
            return parts.stream()
                        .map(String::valueOf)
                        .collect(Collectors.joining(PATH_SEPARATOR));
        }

        return String.valueOf(claim);
    }
}
