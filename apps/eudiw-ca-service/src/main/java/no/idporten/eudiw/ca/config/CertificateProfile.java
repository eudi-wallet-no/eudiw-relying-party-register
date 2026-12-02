package no.idporten.eudiw.ca.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

@Validated
@Data
public class CertificateProfile {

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

}
