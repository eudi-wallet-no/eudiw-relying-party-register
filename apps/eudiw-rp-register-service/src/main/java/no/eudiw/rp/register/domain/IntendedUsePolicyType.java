package no.eudiw.rp.register.domain;

import lombok.Getter;

import java.util.Arrays;
import java.util.List;

@Getter
public enum IntendedUsePolicyType {
    PRIVACY_STATEMENT("http://data.europa.eu/eudi/policy/privacy-statement", "Personvernerklæring");

    private final String value;
    private final String label;

    IntendedUsePolicyType(String value, String label) {
        this.value = value;
        this.label = label;
    }

    public static boolean isAllowed(String value) {
        return Arrays.stream(values()).anyMatch(type -> type.value.equals(value));
    }

    public static List<String> allowedValues() {
        return Arrays.stream(values()).map(IntendedUsePolicyType::getValue).toList();
    }
}
