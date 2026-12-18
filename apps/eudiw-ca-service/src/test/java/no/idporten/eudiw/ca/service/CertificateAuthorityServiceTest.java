package no.idporten.eudiw.ca.service;


import no.idporten.eudiw.ca.config.CertificateAuthorities;
import no.idporten.eudiw.ca.config.CertificateAuthority;
import no.idporten.eudiw.ca.config.CertificateProfile;
import no.idporten.eudiw.ca.data.Certificate;
import no.idporten.eudiw.ca.data.CertificateRepository;
import no.idporten.eudiw.ca.data.SerialNumberUtils;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.ASN1OctetString;
import org.bouncycastle.asn1.ASN1Sequence;
import org.bouncycastle.asn1.x509.CertificatePolicies;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.qualified.ETSIQCObjectIdentifiers;
import org.bouncycastle.asn1.x509.qualified.QCStatement;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.security.auth.x500.X500Principal;
import java.security.Security;
import java.security.cert.CertPathValidator;
import java.security.cert.CertificateFactory;
import java.security.cert.PKIXParameters;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ActiveProfiles("test")
@SpringBootTest
@ExtendWith(MockitoExtension.class)
public class CertificateAuthorityServiceTest {

    @Autowired
    private CertificateAuthorityService certificateAuthorityService;

    @Autowired
    private CertificateAuthorities certificateAuthorities;

    @MockitoBean
    private CertificateRepository certificateRepository;

    @Captor
    private ArgumentCaptor<Certificate> certificateCaptor;

    @BeforeAll
    static void setUp() {
        Security.addProvider(new BouncyCastleProvider());
    }

    @Test
    @DisplayName("Should preserve revocation details when a certificate is revoked again")
    void shouldPreserveRevocationDetailsWhenACertificateIsRevokedAgain() {
        CertificateAuthority intermediate = certificateAuthorities.findIntermediate("access2");
        Certificate certificate = new Certificate();
        certificate.setRevokedAtMs(1234L);
        certificate.setRevocationReason(1);
        when(certificateRepository.findByIssuerCaAndSerialNo("access2", "123")).thenReturn(certificate);

        assertDoesNotThrow(() -> certificateAuthorityService.revokeCertificate(intermediate, "123", 0));

        assertEquals(1234L, certificate.getRevokedAtMs());
        assertEquals(1, certificate.getRevocationReason());
        verify(certificateRepository, never()).saveAndFlush(certificate);
    }

    @DisplayName("When signing access certificates")
    @Nested
    class AccessCertificateTests {

        @DisplayName("then a valid certificate is created, requested extensions ignored, and extended key usage for mdoc authentication")
        @Test
        void testSignRPAccessCertificate() throws Exception {
            String csr = """
                    -----BEGIN NEW CERTIFICATE REQUEST-----
                    MIIBbTCCARQCAQAwXzELMAkGA1UEBhMCbm8xDTALBgNVBAgTBFNvZ24xEjAQBgNV
                    BAcTCUxlaWthbmdlcjEPMA0GA1UEChMGRGlnZGlyMQ4wDAYDVQQLEwVFVURJVzEM
                    MAoGA1UEAxMDcnAyMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAELKyeEr6OlEgW
                    E0cRI3aCgzRnPu9IjoYCsPuV53/QwBe0pymYVafMPssBqiLEyuylH/AQ3Teltq66
                    L96/KVs1bqBTMFEGCSqGSIb3DQEJDjFEMEIwHQYDVR0OBBYEFFLDKogDLA5GDhgY
                    oiRDkMpjeQDNMCEGA1UdEQQaMBiCFmp1bml0LnJwMS5pZHBvcnRlbi5kZXYwCgYI
                    KoZIzj0EAwMDRwAwRAIgVIhOFcOMK0KR9MvK3a76Hgma6susPfXDJ+HfZZe50N8C
                    IF5nyI5eYXYbBBQvdAZFJStX4YgEc+7j/QV3BlIGz2HE
                    -----END NEW CERTIFICATE REQUEST-----""";
            CertificateAuthority intermediate = certificateAuthorities.findIntermediate("access2");
            X509Certificate issuedCertificate = certificateAuthorityService.signLeafCertificate(intermediate, null, certificateAuthorityService.decodeCsr(csr), new SubjectAttributes("991825827", "foo", " tfoo "));
            CertificatePolicies certificatePolicies = CertificatePolicies.getInstance(
                    ASN1OctetString.getInstance(issuedCertificate.getExtensionValue(Extension.certificatePolicies.getId())).getOctets());
            assertAll(
                    () -> assertNotNull(issuedCertificate),
                    () -> assertTrue(issuedCertificate.getBasicConstraints() < 0),
                    () -> assertArrayEquals(new boolean[]{true, false, true, false, false, false, false, false, false}, issuedCertificate.getKeyUsage()),
                    () -> assertEquals(1, issuedCertificate.getSubjectAlternativeNames().size()),
                    () -> assertEquals(List.of(GeneralName.uniformResourceIdentifier, "https://example.test/rp"), issuedCertificate.getSubjectAlternativeNames().iterator().next()),
                    () -> assertEquals("0.4.0.194118.1.2", certificatePolicies.getPolicyInformation()[0].getPolicyIdentifier().getId()),
                    () -> assertFalse(issuedCertificate.getCriticalExtensionOIDs().contains(Extension.subjectAlternativeName.getId())),
                    () -> assertNull(issuedCertificate.getExtensionValue(Extension.qCStatements.getId())),
                    () -> assertEquals(intermediate.getCertificate().getSubjectX500Principal(), issuedCertificate.getIssuerX500Principal()),
                    () -> assertNotNull(issuedCertificate.getExtendedKeyUsage()),
                    () -> assertTrue(issuedCertificate.getExtendedKeyUsage().contains("1.0.18013.5.1.6")),
                    () -> assertEquals("SHA256WITHECDSA", issuedCertificate.getSigAlgName()),
                    () -> assertEquals("1.2.840.10045.4.3.2", issuedCertificate.getSigAlgOID()),
                    () -> assertNotNull(issuedCertificate.getExtensionValue(Extension.cRLDistributionPoints.getId())),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("C=NO")),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("O=foo")),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("CN=tfoo")),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("NTRNO-NOFOR.99182582")),
                    () -> assertEquals(365,
                            ChronoUnit.DAYS.between(
                                    LocalDate.ofInstant(issuedCertificate.getNotBefore().toInstant(), ZoneId.systemDefault()),
                                    LocalDate.ofInstant(issuedCertificate.getNotAfter().toInstant(), ZoneId.systemDefault())))
            );
            issuedCertificate.verify(intermediate.getPublicKey());
            verify(certificateRepository).save(certificateCaptor.capture());
            Certificate savedCertificate = certificateCaptor.getValue();
            assertAll(
                    () -> assertEquals("access2", savedCertificate.getIssuerCa()),
                    () -> assertEquals(issuedCertificate.getSerialNumber(), SerialNumberUtils.convertFromString(savedCertificate.getSerialNo())),
                    () -> assertEquals(issuedCertificate.getNotBefore().getTime(), savedCertificate.getValidFromMs()),
                    () -> assertEquals(issuedCertificate.getNotAfter().getTime(), savedCertificate.getValidUntilMs()),
                    () -> assertEquals(0, savedCertificate.getRevokedAtMs()),
                    () -> assertEquals(-1, savedCertificate.getRevocationReason())
            );
        }

        @DisplayName("then unrecognized CSR extensions are ignored")
        @Test
        void testUnrecognizedCSRExtensions() throws Exception {
            String csr = """
                    -----BEGIN CERTIFICATE REQUEST-----
                    MIIBkTCCATYCAQAwYzELMAkGA1UEBhMCbm8xKTAnBgNVBAsTIGV1ZGl3LXZlcmlm
                    aWVyLWRlbW8uaWRwb3J0ZW4uZGV2MSkwJwYDVQQDEyBldWRpdy12ZXJpZmllci1k
                    ZW1vLmlkcG9ydGVuLmRldjBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABHKIs2py
                    gJfIIk1Z6KYl6igCERMo8SC1WAAmsPFPKdOkwp0SSIPER3BXW8BOjj2DFYV7pP1L
                    VBQLKwYCfmY7pa6gcTBvBgkqhkiG9w0BCQ4xYjBgMB0GA1UdDgQWBBSgCT60zM6D
                    kjq+jKsUVzcBhUbEbjArBgNVHREEJDAigiBldWRpdy12ZXJpZmllci1kZW1vLmlk
                    cG9ydGVuLmRldjASBgNVHRIECzAJggdiYXIuZm9vMAoGCCqGSM49BAMDA0kAMEYC
                    IQDF8LBk3ZIIITOR79QMmnkApy0Pl7R7OUay5h46CjGAXgIhAIrYLKuREXZKBFE+
                    7OFCB31ZpyqyG8YOVrifEPf8dX9D
                    -----END CERTIFICATE REQUEST-----""";
            /*
    Certificate Request decoded:
    Data:
        Attributes:
            Requested Extensions:
                X509v3 Subject Key Identifier:
                    A0:09:3E:B4:CC:CE:83:92:3A:BE:8C:AB:14:57:37:01:85:46:C4:6E
                X509v3 Subject Alternative Name:
                    DNS:eudiw-verifier-demo.idporten.dev    <-- Known
                X509v3 Issuer Alternative Name:             <-- Unknown https://www.alvestrand.no/objectid/2.5.29.18.html
                    DNS:bar.foo
             */
            CertificateAuthority intermediate = certificateAuthorities.findIntermediate("access2");
            X509Certificate issuedCertificate = certificateAuthorityService.signLeafCertificate(intermediate, null, certificateAuthorityService.decodeCsr(csr), new SubjectAttributes("991825827", "foo", "tfoo"));
            assertAll(
                    () -> assertFalse(issuedCertificate.getCriticalExtensionOIDs().contains(Extension.issuerAlternativeName.getId())),
                    () -> assertFalse(issuedCertificate.getNonCriticalExtensionOIDs().contains(Extension.issuerAlternativeName.getId())),
                    () -> assertNull(issuedCertificate.getExtensionValue(Extension.issuerAlternativeName.getId()))
            );
        }

        @DisplayName("then not requesting known extensions is allowed")
        @Test
        void testNotRequestingCSRExtensions() throws Exception {
            String csr = """
                    -----BEGIN NEW CERTIFICATE REQUEST-----
                    MIIBRDCB6gIBADBYMRgwFgYDVQRhEw9OVFJOTy05OTE4MjU4MjcxCzAJBgNVBAYT
                    Am5vMQ8wDQYDVQQLEwZEaWdkaXIxHjAcBgNVBAMTFUVVRElXIGlzc3VlciBDQSBq
                    dW5pdDBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABN2dGw4vuzpR/UX374526zoC
                    FncBNxDs9i4y33NP9RITOwMNo+hqfXiRV93ndxzUjbi8ACOo0dmF32Cq5nQCD+2g
                    MDAuBgkqhkiG9w0BCQ4xITAfMB0GA1UdDgQWBBRhT9bK8Cex2asEEZv+aIbLU8sb
                    ZjAKBggqhkjOPQQDAwNJADBGAiEA69BmlqnJUy7N5AYUr4WJbzP9lgig6ilyQC6A
                    U2Ola9ECIQDI5x5tTEVXIeCpqD+bo067mOUMicjRWwMSeGW5PGTxLg==
                    -----END NEW CERTIFICATE REQUEST-----""";
            /*
    Certificate Request decoded:
    Data:
       Attributes:
            Requested Extensions:
                X509v3 Subject Key Identifier:
                    61:4F:D6:CA:F0:27:B1:D9:AB:04:11:9B:FE:68:86:CB:53:CB:1B:66
             */
            CertificateAuthority intermediate = certificateAuthorities.findIntermediate("access2");
            X509Certificate issuedCertificate = certificateAuthorityService.signLeafCertificate(intermediate, null, certificateAuthorityService.decodeCsr(csr), new SubjectAttributes("991825827", "foo", "tfoo"));
            assertAll(
                    () -> assertEquals(1, issuedCertificate.getSubjectAlternativeNames().size()),
                    () -> assertEquals(List.of(GeneralName.uniformResourceIdentifier, "https://example.test/rp"), issuedCertificate.getSubjectAlternativeNames().iterator().next()),
                    () -> assertNotNull(issuedCertificate.getExtensionValue(Extension.subjectKeyIdentifier.getId()))
            );
        }

    }

    @DisplayName("When signing issuer certificates")
    @Nested
    class IssuerCertificateTests {

        @DisplayName("then a valid EAA certificate is created with expected liftime")
        @Test
        void testEaaProviderCertificate() throws Exception {
            String csr = """
                    -----BEGIN NEW CERTIFICATE REQUEST-----
                    MIIBbTCCARQCAQAwXzELMAkGA1UEBhMCbm8xDTALBgNVBAgTBFNvZ24xEjAQBgNV
                    BAcTCUxlaWthbmdlcjEPMA0GA1UEChMGRGlnZGlyMQ4wDAYDVQQLEwVFVURJVzEM
                    MAoGA1UEAxMDcnAyMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAELKyeEr6OlEgW
                    E0cRI3aCgzRnPu9IjoYCsPuV53/QwBe0pymYVafMPssBqiLEyuylH/AQ3Teltq66
                    L96/KVs1bqBTMFEGCSqGSIb3DQEJDjFEMEIwHQYDVR0OBBYEFFLDKogDLA5GDhgY
                    oiRDkMpjeQDNMCEGA1UdEQQaMBiCFmp1bml0LnJwMS5pZHBvcnRlbi5kZXYwCgYI
                    KoZIzj0EAwMDRwAwRAIgVIhOFcOMK0KR9MvK3a76Hgma6susPfXDJ+HfZZe50N8C
                    IF5nyI5eYXYbBBQvdAZFJStX4YgEc+7j/QV3BlIGz2HE
                    -----END NEW CERTIFICATE REQUEST-----""";
            CertificateAuthority intermediate = certificateAuthorities.findIntermediate("eaa_provider2");
            X509Certificate issuedCertificate = certificateAuthorityService.signLeafCertificate(intermediate, null, certificateAuthorityService.decodeCsr(csr), new SubjectAttributes("991825827", "foo", "tfoo"));
            assertAll(
                    () -> assertNotNull(issuedCertificate),
                    () -> assertTrue(issuedCertificate.getBasicConstraints() < 0),
                    () -> assertArrayEquals(new boolean[]{true, false, true, false, false, false, false, false, false}, issuedCertificate.getKeyUsage()),
                    () -> assertNull(issuedCertificate.getSubjectAlternativeNames()),
                    () -> assertEquals(intermediate.getCertificate().getSubjectX500Principal(), issuedCertificate.getIssuerX500Principal()),
                    () -> assertEquals("SHA256WITHECDSA", issuedCertificate.getSigAlgName()),
                    () -> assertEquals("1.2.840.10045.4.3.2", issuedCertificate.getSigAlgOID()),
                    () -> assertNotNull(issuedCertificate.getExtensionValue(Extension.cRLDistributionPoints.getId())),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("C=NO")),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("O=foo")),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("CN=tfoo")),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("NTRNO-NOFOR.99182582")),
                    () -> assertEquals(365,
                            ChronoUnit.DAYS.between(
                                    LocalDate.ofInstant(issuedCertificate.getNotBefore().toInstant(), ZoneId.systemDefault()),
                                    LocalDate.ofInstant(issuedCertificate.getNotAfter().toInstant(), ZoneId.systemDefault())))
                    );
            issuedCertificate.verify(intermediate.getPublicKey());
            verify(certificateRepository).save(certificateCaptor.capture());
            Certificate savedCertificate = certificateCaptor.getValue();
            assertAll(
                    () -> assertEquals("eaa_provider2", savedCertificate.getIssuerCa()),
                    () -> assertEquals(issuedCertificate.getSerialNumber(), SerialNumberUtils.convertFromString(savedCertificate.getSerialNo())),
                    () -> assertEquals(issuedCertificate.getNotBefore().getTime(), savedCertificate.getValidFromMs()),
                    () -> assertEquals(issuedCertificate.getNotAfter().getTime(), savedCertificate.getValidUntilMs()),
                    () -> assertEquals(0, savedCertificate.getRevokedAtMs()),
                    () -> assertEquals(-1, savedCertificate.getRevocationReason())
            );
        }

        @DisplayName("Should issue a PID certificate with a non-critical QC type and signing key usage")
        @Test
        void shouldIssuePidCertificateWithNonCriticalQcTypeAndSigningKeyUsage() throws Exception {
            String csr = """
                    -----BEGIN NEW CERTIFICATE REQUEST-----
                    MIIBbTCCARQCAQAwXzELMAkGA1UEBhMCbm8xDTALBgNVBAgTBFNvZ24xEjAQBgNV
                    BAcTCUxlaWthbmdlcjEPMA0GA1UEChMGRGlnZGlyMQ4wDAYDVQQLEwVFVURJVzEM
                    MAoGA1UEAxMDcnAyMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAELKyeEr6OlEgW
                    E0cRI3aCgzRnPu9IjoYCsPuV53/QwBe0pymYVafMPssBqiLEyuylH/AQ3Teltq66
                    L96/KVs1bqBTMFEGCSqGSIb3DQEJDjFEMEIwHQYDVR0OBBYEFFLDKogDLA5GDhgY
                    oiRDkMpjeQDNMCEGA1UdEQQaMBiCFmp1bml0LnJwMS5pZHBvcnRlbi5kZXYwCgYI
                    KoZIzj0EAwMDRwAwRAIgVIhOFcOMK0KR9MvK3a76Hgma6susPfXDJ+HfZZe50N8C
                    IF5nyI5eYXYbBBQvdAZFJStX4YgEc+7j/QV3BlIGz2HE
                    -----END NEW CERTIFICATE REQUEST-----""";
            CertificateAuthority intermediate = certificateAuthorities.findIntermediate("eudi_issuer2");
            X509Certificate issuedCertificate = certificateAuthorityService.signLeafCertificate(intermediate, "pid_issuer", certificateAuthorityService.decodeCsr(csr), new SubjectAttributes("991825827", "foo", "tfoo"));

            ASN1Sequence statements = ASN1Sequence.getInstance(
                    ASN1OctetString.getInstance(issuedCertificate.getExtensionValue(Extension.qCStatements.getId())).getOctets());
            QCStatement statement = QCStatement.getInstance(statements.getObjectAt(0));
            ASN1Sequence qcTypes = ASN1Sequence.getInstance(statement.getStatementInfo());
            CertificatePolicies policies = CertificatePolicies.getInstance(
                    ASN1OctetString.getInstance(issuedCertificate.getExtensionValue(Extension.certificatePolicies.getId())).getOctets());
            assertAll(
                    () -> assertNotNull(issuedCertificate),
                    () -> assertTrue(issuedCertificate.getBasicConstraints() < 0),
                    () -> assertArrayEquals(new boolean[]{true, false, false, false, false, false, false, false, false}, issuedCertificate.getKeyUsage()),
                    () -> assertTrue(issuedCertificate.getCriticalExtensionOIDs().contains(Extension.keyUsage.getId())),
                    () -> assertNull(issuedCertificate.getSubjectAlternativeNames()),
                    () -> assertEquals(intermediate.getCertificate().getSubjectX500Principal(), issuedCertificate.getIssuerX500Principal()),
                    () -> assertEquals("SHA256WITHECDSA", issuedCertificate.getSigAlgName()),
                    () -> assertEquals("1.2.840.10045.4.3.2", issuedCertificate.getSigAlgOID()),
                    () -> assertNotNull(issuedCertificate.getExtensionValue(Extension.cRLDistributionPoints.getId())),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("C=NO")),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("O=foo")),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("CN=tfoo")),
                    () -> assertTrue(issuedCertificate.getSubjectX500Principal().getName(X500Principal.RFC1779).contains("NTRNO-NOFOR.99182582")),
                    () -> assertEquals(365,
                            ChronoUnit.DAYS.between(
                                    LocalDate.ofInstant(issuedCertificate.getNotBefore().toInstant(), ZoneId.systemDefault()),
                                    LocalDate.ofInstant(issuedCertificate.getNotAfter().toInstant(), ZoneId.systemDefault()))),
                    () -> assertFalse(issuedCertificate.getCriticalExtensionOIDs().contains(Extension.qCStatements.getId())),
                    () -> assertEquals(1, statements.size()),
                    () -> assertEquals(ETSIQCObjectIdentifiers.id_etsi_qcs_QcType, statement.getStatementId()),
                    () -> assertEquals(1, qcTypes.size()),
                    () -> assertEquals(new ASN1ObjectIdentifier("0.4.0.194126.1.1"), ASN1ObjectIdentifier.getInstance(qcTypes.getObjectAt(0))),
                    () -> assertEquals("0.4.0.2042.1.1", policies.getPolicyInformation()[0].getPolicyIdentifier().getId())
            );
            issuedCertificate.verify(intermediate.getPublicKey());
            PKIXParameters parameters = new PKIXParameters(Set.of(new TrustAnchor(intermediate.getCertificate(), null)));
            parameters.setRevocationEnabled(false);
            CertPathValidator.getInstance("PKIX").validate(
                    CertificateFactory.getInstance("X.509").generateCertPath(List.of(issuedCertificate)), parameters);
            verify(certificateRepository).save(certificateCaptor.capture());
            Certificate savedCertificate = certificateCaptor.getValue();
            assertAll(
                    () -> assertEquals("eudi_issuer2", savedCertificate.getIssuerCa()),
                    () -> assertEquals(issuedCertificate.getSerialNumber(), SerialNumberUtils.convertFromString(savedCertificate.getSerialNo())),
                    () -> assertEquals(issuedCertificate.getNotBefore().getTime(), savedCertificate.getValidFromMs()),
                    () -> assertEquals(issuedCertificate.getNotAfter().getTime(), savedCertificate.getValidUntilMs()),
                    () -> assertEquals(0, savedCertificate.getRevokedAtMs()),
                    () -> assertEquals(-1, savedCertificate.getRevocationReason())
            );
        }



    }

    @DisplayName("When selecting a certificate profile for leaf certificates")
    @Nested
    class CertificateProfileTests {

        private static final String CSR = """
                -----BEGIN NEW CERTIFICATE REQUEST-----
                MIIBbTCCARQCAQAwXzELMAkGA1UEBhMCbm8xDTALBgNVBAgTBFNvZ24xEjAQBgNV
                BAcTCUxlaWthbmdlcjEPMA0GA1UEChMGRGlnZGlyMQ4wDAYDVQQLEwVFVURJVzEM
                MAoGA1UEAxMDcnAyMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAELKyeEr6OlEgW
                E0cRI3aCgzRnPu9IjoYCsPuV53/QwBe0pymYVafMPssBqiLEyuylH/AQ3Teltq66
                L96/KVs1bqBTMFEGCSqGSIb3DQEJDjFEMEIwHQYDVR0OBBYEFFLDKogDLA5GDhgY
                oiRDkMpjeQDNMCEGA1UdEQQaMBiCFmp1bml0LnJwMS5pZHBvcnRlbi5kZXYwCgYI
                KoZIzj0EAwMDRwAwRAIgVIhOFcOMK0KR9MvK3a76Hgma6susPfXDJ+HfZZe50N8C
                IF5nyI5eYXYbBBQvdAZFJStX4YgEc+7j/QV3BlIGz2HE
                -----END NEW CERTIFICATE REQUEST-----""";

        private X509Certificate sign(String intermediateId, String profile) throws Exception {
            CertificateAuthority intermediate = certificateAuthorities.findIntermediate(intermediateId);
            X509Certificate issuedCertificate = certificateAuthorityService.signLeafCertificate(intermediate, profile, certificateAuthorityService.decodeCsr(CSR), new SubjectAttributes("991825827", "foo", "tfoo"));
            issuedCertificate.verify(intermediate.getPublicKey());
            return issuedCertificate;
        }

        @DisplayName("Should use the default certificate profile when no profile is given")
        @Test
        void shouldUseDefaultCertificateProfileWhenNoProfileIsGiven() throws Exception {
            X509Certificate issuedCertificate = sign("access2", null);
            CertificatePolicies certificatePolicies = CertificatePolicies.getInstance(
                    ASN1OctetString.getInstance(issuedCertificate.getExtensionValue(Extension.certificatePolicies.getId())).getOctets());
            assertAll(
                    () -> assertEquals("0.4.0.194118.1.2", certificatePolicies.getPolicyInformation()[0].getPolicyIdentifier().getId()),
                    () -> assertEquals(List.of("1.0.18013.5.1.6"), issuedCertificate.getExtendedKeyUsage()),
                    () -> assertEquals(List.of(GeneralName.uniformResourceIdentifier, "https://example.test/rp"), issuedCertificate.getSubjectAlternativeNames().iterator().next())
            );
        }

        @DisplayName("Should use the named certificate profile when the profile is configured for the intermediate CA")
        @Test
        void shouldUseNamedCertificateProfileWhenProfileIsConfigured() throws Exception {
            X509Certificate issuedCertificate = sign("eudi_issuer2", "statuslist");
            assertAll(
                    () -> assertEquals(List.of("1.3.6.1.5.5.7.3.45"), issuedCertificate.getExtendedKeyUsage()),
                    () -> assertNull(issuedCertificate.getExtensionValue(Extension.certificatePolicies.getId())),
                    () -> assertNull(issuedCertificate.getExtensionValue(Extension.qCStatements.getId())),
                    () -> assertNull(issuedCertificate.getSubjectAlternativeNames())
            );
        }

        @DisplayName("Should issue a wallet certificate with its QC type and default lifetime")
        @Test
        void shouldIssueWalletCertificateWithItsQcTypeAndDefaultLifetime() throws Exception {
            X509Certificate certificate = sign("eudi_issuer2", "wallet");
            ASN1Sequence statements = ASN1Sequence.getInstance(
                    ASN1OctetString.getInstance(certificate.getExtensionValue(Extension.qCStatements.getId())).getOctets());
            QCStatement statement = QCStatement.getInstance(statements.getObjectAt(0));
            ASN1Sequence qcTypes = ASN1Sequence.getInstance(statement.getStatementInfo());
            assertAll(
                    () -> assertEquals(ETSIQCObjectIdentifiers.id_etsi_qcs_QcType, statement.getStatementId()),
                    () -> assertEquals(new ASN1ObjectIdentifier("0.4.0.194126.1.2"), ASN1ObjectIdentifier.getInstance(qcTypes.getObjectAt(0))),
                    () -> assertFalse(certificate.getCriticalExtensionOIDs().contains(Extension.qCStatements.getId())),
                    () -> assertEquals(365, ChronoUnit.DAYS.between(
                            LocalDate.ofInstant(certificate.getNotBefore().toInstant(), ZoneId.systemDefault()),
                            LocalDate.ofInstant(certificate.getNotAfter().toInstant(), ZoneId.systemDefault())))
            );
        }

        @DisplayName("Should issue a wallet certificate with critical signing and content commitment key usage")
        @Test
        void shouldIssueWalletCertificateWithCriticalSigningAndContentCommitmentKeyUsage() throws Exception {
            X509Certificate certificate = sign("eudi_issuer2", "wallet");
            assertAll(
                    () -> assertArrayEquals(new boolean[]{true, true, false, false, false, false, false, false, false}, certificate.getKeyUsage()),
                    () -> assertTrue(certificate.getCriticalExtensionOIDs().contains(Extension.keyUsage.getId()))
            );
        }

        @DisplayName("Should issue a trustlist certificate with TSL signing extended key usage")
        @Test
        void shouldIssueTrustlistCertificateWithTslSigningExtendedKeyUsage() throws Exception {
            X509Certificate certificate = sign("eudi_issuer2", "trustlist");
            assertAll(
                    () -> assertArrayEquals(new boolean[]{true, false, false, false, false, false, false, false, false}, certificate.getKeyUsage()),
                    () -> assertEquals(List.of("0.4.0.2231.3.0"), certificate.getExtendedKeyUsage()),
                    () -> assertFalse(certificate.getCriticalExtensionOIDs().contains(Extension.extendedKeyUsage.getId())),
                    () -> assertEquals(-1, certificate.getBasicConstraints()),
                    () -> assertNotNull(certificate.getExtensionValue(Extension.subjectKeyIdentifier.getId()))
            );
        }

        @DisplayName("Should issue one extended key usage extension with all configured purposes")
        @Test
        void shouldIssueOneExtendedKeyUsageExtensionWithAllConfiguredPurposes() throws Exception {
            CertificateAuthority intermediate = org.mockito.Mockito.spy(certificateAuthorities.findIntermediate("eudi_issuer2"));
            CertificateProfile profile = new CertificateProfile();
            List<String> purposes = List.of("0.4.0.2231.3.0", "1.3.6.1.5.5.7.3.45");
            profile.setExtendedKeyUsage(purposes);
            when(intermediate.getCertificateProfile("multiple-eku")).thenReturn(profile);

            X509Certificate certificate = certificateAuthorityService.signLeafCertificate(
                    intermediate, "multiple-eku", certificateAuthorityService.decodeCsr(CSR),
                    new SubjectAttributes("991825827", "foo", "tfoo"));

            certificate.verify(intermediate.getPublicKey());
            assertEquals(purposes, certificate.getExtendedKeyUsage());
        }

        @DisplayName("Should omit the extended key usage extension when the configured list is empty")
        @Test
        void shouldOmitExtendedKeyUsageExtensionWhenConfiguredListIsEmpty() throws Exception {
            CertificateAuthority intermediate = org.mockito.Mockito.spy(certificateAuthorities.findIntermediate("eudi_issuer2"));
            CertificateProfile profile = new CertificateProfile();
            when(intermediate.getCertificateProfile("empty-eku")).thenReturn(profile);

            X509Certificate certificate = certificateAuthorityService.signLeafCertificate(
                    intermediate, "empty-eku", certificateAuthorityService.decodeCsr(CSR),
                    new SubjectAttributes("991825827", "foo", "tfoo"));

            certificate.verify(intermediate.getPublicKey());
            assertNull(certificate.getExtensionValue(Extension.extendedKeyUsage.getId()));
        }

        @DisplayName("Should reject empty key usage when configuring a profile")
        @Test
        void shouldRejectEmptyKeyUsageWhenConfiguringProfile() {
            CertificateProfile profile = new CertificateProfile();
            assertThrows(IllegalArgumentException.class, () -> profile.setKeyUsage(List.of()));
            assertThrows(IllegalArgumentException.class, () -> profile.setKeyUsage(null));
        }

        @DisplayName("Should add no profile extensions when no profile or default is configured")
        @ParameterizedTest
        @ValueSource(strings = {"eudi_issuer2", "eaa_provider2"})
        void shouldAddNoProfileExtensionsWhenNoProfileOrDefaultIsConfigured(String intermediateId) throws Exception {
            X509Certificate issuedCertificate = sign(intermediateId, null);
            assertAll(
                    () -> assertArrayEquals(new boolean[]{true, false, true, false, false, false, false, false, false}, issuedCertificate.getKeyUsage()),
                    () -> assertNull(issuedCertificate.getExtendedKeyUsage()),
                    () -> assertNull(issuedCertificate.getExtensionValue(Extension.certificatePolicies.getId())),
                    () -> assertNull(issuedCertificate.getExtensionValue(Extension.qCStatements.getId())),
                    () -> assertNull(issuedCertificate.getSubjectAlternativeNames())
            );
            verify(certificateRepository).save(certificateCaptor.capture());
            assertEquals(intermediateId, certificateCaptor.getValue().getIssuerCa());
        }

    }

    @DisplayName("When signing root CA certificates")
    @Nested
    class RootCATests {

        @DisplayName("then a self signed root contains the expected extensions")
        @Test
        void testSelfSignedRootCA() throws Exception {
            CertificateAuthority certificateAuthority = certificateAuthorities.findRoot("root2");
            PKCS10CertificationRequest csr = certificateAuthorityService.createCSR(certificateAuthority);
            X509Certificate certificate = certificateAuthorityService.signRootCertificate(certificateAuthority, csr);
            assertAll(
                    () -> assertNotNull(certificate),
                    () -> assertTrue(certificate.getBasicConstraints() > 0),
                    () -> assertArrayEquals(new boolean[]{false, false, false, false, false, true, true, false, false}, certificate.getKeyUsage()),
                    () -> assertNull(certificate.getSubjectAlternativeNames()),
                    () -> assertEquals(certificateAuthority.getCertificate().getSubjectX500Principal(), certificate.getIssuerX500Principal())
            );
            certificate.verify(certificateAuthority.getPublicKey());
            verifyNoInteractions(certificateRepository);

        }
    }

    @DisplayName("When signing intermediate CA certificates")
    @Nested
    class IntermediateCATests {

        @DisplayName("then an intermediate CA is signed by the root CA and can be used for certificate and CRL signing")
        @Test
        void testSignIntermediateCA() throws Exception {
            CertificateAuthority intermediate = certificateAuthorities.findIntermediate("access2");
            CertificateAuthority root = certificateAuthorities.findRoot(intermediate.getRoot());
            PKCS10CertificationRequest csr = certificateAuthorityService.createCSR(intermediate);
            X509Certificate certificate = certificateAuthorityService.signIntermediateCertificate(root, csr);
            assertAll(
                    () -> assertNotNull(certificate),
                    () -> assertTrue(certificate.getBasicConstraints() > 0),
                    () -> assertArrayEquals(new boolean[]{false, false, false, false, false, true, true, false, false}, certificate.getKeyUsage()),
                    () -> assertNull(certificate.getSubjectAlternativeNames()),
                    () -> assertEquals(root.getCertificate().getSubjectX500Principal(), certificate.getIssuerX500Principal())
            );
            certificate.verify(root.getPublicKey());
            verifyNoInteractions(certificateRepository);
        }
    }

}
