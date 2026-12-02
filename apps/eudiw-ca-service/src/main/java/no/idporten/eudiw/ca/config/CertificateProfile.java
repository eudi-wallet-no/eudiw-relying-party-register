package no.idporten.eudiw.ca.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

@Validated
@Data
public class CertificateProfile {

    public static final List<KeyUsageFlag> DEFAULT_KEY_USAGE =
            List.of(KeyUsageFlag.DIGITAL_SIGNATURE, KeyUsageFlag.KEY_ENCIPHERMENT);

    @NotEmpty
    private List<KeyUsageFlag> keyUsage = DEFAULT_KEY_USAGE;

    @Min(0)
    @Max(365)
    private int lifetimeDays = 0;

    @NotNull
    private List<String> extendedKeyUsage = new ArrayList<>();

    private boolean extendedKeyUsageCritical;

    @NotNull
    private List<String> certificatePolicies = new ArrayList<>();

    private boolean certificatePoliciesCritical;

    @NotNull
    private List<URI> subjectAltNames = new ArrayList<>();

    private QCStatements qcStatements = new QCStatements();

    public void setKeyUsage(List<KeyUsageFlag> keyUsage) {
        if (keyUsage == null || keyUsage.isEmpty()) {
            throw new IllegalArgumentException("Certificate profile key usage must not be empty");
        }
        this.keyUsage = List.copyOf(keyUsage);
    }

    @Getter
    @RequiredArgsConstructor
    public enum KeyUsageFlag {
        DIGITAL_SIGNATURE(KeyUsage.digitalSignature),
        NON_REPUDIATION(KeyUsage.nonRepudiation),
        KEY_ENCIPHERMENT(KeyUsage.keyEncipherment),
        KEY_AGREEMENT(KeyUsage.keyAgreement);

        private final int value;
    }

}
