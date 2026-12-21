package no.eudiw.rp.register.data.migration;

import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import no.eudiw.rp.register.domain.relyingparty.RelyingPartyEntitlement;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Testcontainers
class WalletRelyingPartySchemaTest {

    @Container
    private static final MariaDBContainer database = new MariaDBContainer("mariadb:11.4");

    private Flyway flyway;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUpDatabase() {
        var dataSource = new DriverManagerDataSource(
            database.getJdbcUrl(), database.getUsername(), database.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        flyway = Flyway.configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration", "classpath:mariadb/db/migration")
            .cleanDisabled(false)
            .load();
        flyway.clean();
        flyway.migrate();
    }

    @Test
    @DisplayName("Should validate the current schema without reapplying migrations")
    void shouldValidateTheCurrentSchemaWithoutReapplyingMigrations() {
        flyway.validate();

        assertEquals(0, flyway.migrate().migrationsExecuted);
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party'
              AND COLUMN_NAME = 'active'
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party'
              AND INDEX_NAME = 'idx_wrp_active_created_id'
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service'
              AND COLUMN_NAME = 'active'
            """, Integer.class));
        assertEquals("NO", jdbc.queryForObject("""
            SELECT IS_NULLABLE FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party'
              AND COLUMN_NAME = 'created_at'
            """, String.class));
        assertEquals("YES", jdbc.queryForObject("""
            SELECT IS_NULLABLE FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party'
              AND COLUMN_NAME = 'revoked_at'
            """, String.class));
        assertEquals(2, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party'
              AND COLUMN_NAME IN ('created_at', 'revoked_at')
              AND DATA_TYPE = 'date'
            """, Integer.class));
        assertEquals("NO", jdbc.queryForObject("""
            SELECT IS_NULLABLE FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service'
              AND COLUMN_NAME = 'issuer_policies'
            """, String.class));
        assertEquals("NO", jdbc.queryForObject("""
            SELECT IS_NULLABLE FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service'
              AND COLUMN_NAME = 'status'
            """, String.class));
        assertEquals("NO", jdbc.queryForObject("""
            SELECT IS_NULLABLE FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service'
              AND COLUMN_NAME = 'created_at'
            """, String.class));
        assertEquals(3, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service'
              AND COLUMN_NAME IN ('created_at', 'suspended_at', 'revoked_at')
              AND DATA_TYPE = 'date'
            """, Integer.class));
        assertEquals("YES", jdbc.queryForObject("""
            SELECT IS_NULLABLE FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service'
              AND COLUMN_NAME = 'suspended_at'
            """, String.class));
        assertEquals("YES", jdbc.queryForObject("""
            SELECT IS_NULLABLE FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service'
              AND COLUMN_NAME = 'revoked_at'
            """, String.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service'
              AND COLUMN_NAME = 'provides_attestations'
            """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service_provided_attestation'
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service_credential_issuer_url'
            """, Integer.class));
    }

    @Test
    @DisplayName("Should drop entitlement CA ID and preserve existing entitlement data")
    void shouldDropEntitlementCaIdAndPreserveExistingEntitlementData() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("47").load().migrate();
        jdbc.update("""
            INSERT INTO entitlement (id, entitlement, active, display_name, ca_id)
            VALUES ('test-entitlement', 'urn:test:entitlement', TRUE, 'Test entitlement', 'test-ca')
            """);

        assertEquals(1, flyway.migrate().migrationsExecuted);

        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'entitlement'
              AND COLUMN_NAME = 'ca_id'
            """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
            SELECT COUNT(*) FROM entitlement
            WHERE id = 'test-entitlement'
              AND entitlement = 'urn:test:entitlement'
              AND display_name = 'Test entitlement'
            """, Integer.class));
    }

    @Test
    @DisplayName("Should remove legacy EAA data and preserve other registration data")
    void shouldRemoveLegacyEaaDataAndPreserveOtherRegistrationData() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("46").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri, created_at)
            VALUES ('party', 'Party', '123456780', TRUE, '[]', '[]', '[]', '[]', '[]', '[]', '2024-01-01')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, status, created_at, suspended_at)
            VALUES ('service', 'Service', 'party', 'suspended', '2024-01-01', '2024-02-01')
            """);
        jdbc.update("""
            INSERT INTO relying_party_instance (id, wallet_relying_party_service_id, revoked_at)
            VALUES ('instance', 'service', '2024-03-01')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service_entitlement (id, wallet_relying_party_service_id, entitlement)
            VALUES ('role', 'service', 'urn:test:issuer')
            """);
        jdbc.update("""
            INSERT INTO relying_party_entitlement (id, relying_party_instance_id, service_entitlement_id)
            VALUES ('role', 'instance', 'role')
            """);
        jdbc.update("""
            INSERT INTO relying_party_eaa (id, relying_party_instance_id, namespace, intent)
            VALUES ('eaa', 'instance', 'legacy-namespace', 'legacy-purpose')
            """);
        jdbc.update("""
            INSERT INTO relying_party_certificates
                (id, type, relying_party_instance_id, entitlement_id, issuer, ca_id, certificate_pem, subject_dn, serial_no)
            VALUES ('issuer-certificate', 'ISSUER', 'instance', 'role', 'issuer', 'ca', 'pem', 'subject', 'issuer-serial'),
                   ('access-certificate', 'ACCESS', 'instance', NULL, 'issuer', 'ca', 'pem', 'subject', 'access-serial')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service_intended_use
                (id, wallet_relying_party_service_id, purpose, privacy_policy, revoked_at)
            VALUES ('intended-use', 'service', '[]', '[]', '2024-02-01')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service_intended_use_credential (id, intended_use_id, format, meta, claims)
            VALUES ('credential', 'intended-use', 'format', '{}', '[]')
            """);

        List<String> retainedTables = List.of(
            "wallet_relying_party", "wallet_relying_party_service", "relying_party_instance",
            "wallet_relying_party_service_entitlement", "relying_party_entitlement", "relying_party_certificates",
            "wallet_relying_party_service_intended_use", "wallet_relying_party_service_intended_use_credential");
        Map<String, List<Map<String, Object>>> retainedRows = new LinkedHashMap<>();

        for (String table : retainedTables) {
            retainedRows.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"));
        }

        var removeEaaMigration = Flyway.configure().configuration(flyway.getConfiguration()).target("47").load();
        assertEquals(1, removeEaaMigration.migrate().migrationsExecuted);

        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'relying_party_eaa'
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.KEY_COLUMN_USAGE
            WHERE TABLE_SCHEMA = DATABASE()
              AND (TABLE_NAME = 'relying_party_eaa' OR REFERENCED_TABLE_NAME = 'relying_party_eaa')
            """, Integer.class));

        for (String table : retainedTables) {
            assertEquals(retainedRows.get(table), jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"), table);
        }
    }

    @Test
    @DisplayName("Should remove the WRP active column and index while preserving registrations")
    void shouldRemoveTheWrpActiveColumnAndIndexWhilePreservingRegistrations() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("43").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri,
                 created_at, revoked_at)
            VALUES
                ('party-active', 'Active party', '123456780', TRUE, '[]', '[]', '[]', '[]', '[]', '[]',
                 '2024-01-01', NULL),
                ('party-revoked', 'Revoked party', '123456781', TRUE, '[]', '[]', '[]', '[]', '[]', '[]',
                 '2024-01-01', '2024-02-01')
            """);
        jdbc.update("""
            INSERT INTO legal_person (id, wallet_relying_party_id, legal_name, established_by_law)
            VALUES ('person', 'party-active', '["Legal name"]', '[]')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_x5c (wallet_relying_party_id, position, certificate_chain)
            VALUES ('party-revoked', 0, 'chain')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, status, active, created_at)
            VALUES ('service', 'Service', 'party-active', 'suspended', FALSE, '2024-01-01')
            """);
        jdbc.update("""
            INSERT INTO relying_party_instance (id, wallet_relying_party_service_id, active)
            VALUES ('instance', 'service', TRUE)
            """);

        var partiesBefore = jdbc.queryForList("SELECT * FROM wallet_relying_party ORDER BY id");
        partiesBefore.forEach(party -> party.remove("active"));
        List<String> relatedTables = List.of(
            "legal_person", "wallet_relying_party_x5c", "wallet_relying_party_service", "relying_party_instance");
        Map<String, List<Map<String, Object>>> relatedRows = new LinkedHashMap<>();
        for (String table : relatedTables) {
            relatedRows.put(table, jdbc.queryForList("SELECT * FROM " + table));
        }

        Flyway flywayTo44 = Flyway.configure().configuration(flyway.getConfiguration()).target("44").load();
        assertEquals(1, flywayTo44.migrate().migrationsExecuted);

        assertEquals(partiesBefore, jdbc.queryForList("SELECT * FROM wallet_relying_party ORDER BY id"));
        for (String table : relatedTables) {
            assertEquals(relatedRows.get(table), jdbc.queryForList("SELECT * FROM " + table), table);
        }
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wallet_relying_party' AND COLUMN_NAME = 'active'
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wallet_relying_party'
              AND INDEX_NAME = 'idx_wrp_active_created_id'
            """, Integer.class));
        flywayTo44.validate();
        assertEquals(0, flywayTo44.migrate().migrationsExecuted);
    }

    @Test
    @DisplayName("Should remove the service active column while preserving service status and registrations")
    void shouldRemoveTheServiceActiveColumnWhilePreservingServiceStatusAndRegistrations() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("44").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri, created_at)
            VALUES ('party', 'Party', '123456780', TRUE, '[]', '[]', '[]', '[]', '[]', '[]', '2024-01-01')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, status, active, created_at, suspended_at, revoked_at)
            VALUES ('active-service', 'Active', 'party', 'active', FALSE, '2024-01-01', NULL, NULL),
                   ('suspended-service', 'Suspended', 'party', 'suspended', TRUE, '2024-01-01', '2024-02-01', NULL),
                   ('revoked-service', 'Revoked', 'party', 'revoked', TRUE, '2024-01-01', NULL, '2024-03-01')
            """);
        jdbc.update("""
            INSERT INTO relying_party_instance (id, wallet_relying_party_service_id, active)
            VALUES ('instance', 'suspended-service', TRUE)
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service_entitlement
                (id, wallet_relying_party_service_id, entitlement, credential_issuer_url)
            VALUES ('role', 'suspended-service', 'urn:test:issuer', 'https://issuer.example')
            """);
        jdbc.update("""
            INSERT INTO relying_party_entitlement (id, relying_party_instance_id, service_entitlement_id)
            VALUES ('selection', 'instance', 'role')
            """);
        jdbc.update("""
            INSERT INTO relying_party_certificates
                (id, type, relying_party_instance_id, entitlement_id, issuer, ca_id, certificate_pem,
                 subject_dn, serial_no)
            VALUES ('certificate', 'ISSUER', 'instance', 'selection', 'issuer', 'ca', 'pem', 'subject', 'serial')
            """);

        var servicesBefore = jdbc.queryForList("SELECT * FROM wallet_relying_party_service ORDER BY id");
        servicesBefore.forEach(service -> service.remove("active"));
        List<String> relatedTables = List.of(
            "wallet_relying_party", "relying_party_instance", "wallet_relying_party_service_entitlement",
            "relying_party_entitlement", "relying_party_certificates");
        Map<String, List<Map<String, Object>>> relatedRows = new LinkedHashMap<>();
        for (String table : relatedTables) {
            relatedRows.put(table, jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"));
        }

        Flyway flywayTo45 = Flyway.configure().configuration(flyway.getConfiguration()).target("45").load();
        assertEquals(1, flywayTo45.migrate().migrationsExecuted);

        assertEquals(servicesBefore, jdbc.queryForList("SELECT * FROM wallet_relying_party_service ORDER BY id"));
        for (String table : relatedTables) {
            assertEquals(relatedRows.get(table), jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"), table);
        }
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wallet_relying_party_service' AND COLUMN_NAME = 'active'
            """, Integer.class));
        flywayTo45.validate();
        assertEquals(0, flywayTo45.migrate().migrationsExecuted);
    }

    @Test
    @DisplayName("Should preserve instances and certificates without revoking previously inactive instances")
    void shouldPreserveInstancesAndCertificatesWithoutRevokingPreviouslyInactiveInstances() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("45").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri, created_at)
            VALUES ('party', 'Party', '123456780', TRUE, '[]', '[]', '[]', '[]', '[]', '[]', '2024-01-01')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, status, created_at, suspended_at)
            VALUES ('service', 'Service', 'party', 'suspended', '2024-01-01', '2024-02-01')
            """);
        jdbc.update("""
            INSERT INTO relying_party_instance (id, wallet_relying_party_service_id, active)
            VALUES ('active-instance', 'service', TRUE), ('inactive-instance', 'service', FALSE)
            """);
        jdbc.update("""
            INSERT INTO relying_party_certificates
                (id, type, relying_party_instance_id, issuer, ca_id, certificate_pem, subject_dn, serial_no)
            VALUES ('certificate', 'ACCESS', 'inactive-instance', 'issuer', 'ca', 'pem', 'subject', 'serial')
            """);
        var certificatesBefore = jdbc.queryForList("SELECT * FROM relying_party_certificates");

        assertEquals(3, flyway.migrate().migrationsExecuted);

        assertEquals(2, jdbc.queryForObject(
            "SELECT COUNT(*) FROM relying_party_instance WHERE revoked_at IS NULL", Integer.class));
        assertEquals("suspended", jdbc.queryForObject(
            "SELECT status FROM wallet_relying_party_service WHERE id = 'service'", String.class));
        assertEquals(certificatesBefore, jdbc.queryForList("SELECT * FROM relying_party_certificates"));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'relying_party_instance' AND COLUMN_NAME = 'active'
            """, Integer.class));
    }

    @Test
    @DisplayName("Should leave an inactive instance under active ancestors not revoked after migration")
    void shouldLeaveAnInactiveInstanceUnderActiveAncestorsNotRevokedAfterMigration() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("45").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri, created_at)
            VALUES ('party', 'Party', '123456780', TRUE, '[]', '[]', '[]', '[]', '[]', '[]', '2024-01-01')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, status, created_at)
            VALUES ('service', 'Service', 'party', 'active', '2024-01-01')
            """);
        jdbc.update("""
            INSERT INTO relying_party_instance (id, wallet_relying_party_service_id, active)
            VALUES ('instance', 'service', FALSE)
            """);
        jdbc.update("""
            INSERT INTO relying_party_certificates
                (id, type, relying_party_instance_id, issuer, ca_id, certificate_pem, subject_dn, serial_no)
            VALUES ('certificate', 'ACCESS', 'instance', 'issuer', 'ca', 'pem', 'subject', 'serial')
            """);
        var certificatesBefore = jdbc.queryForList("SELECT * FROM relying_party_certificates");

        assertEquals(3, flyway.migrate().migrationsExecuted);

        assertNull(jdbc.queryForObject(
            "SELECT revoked_at FROM relying_party_instance WHERE id = 'instance'", LocalDate.class));
        assertNull(jdbc.queryForObject(
            "SELECT revoked_at FROM wallet_relying_party WHERE id = 'party'", LocalDate.class));
        assertEquals("active", jdbc.queryForObject(
            "SELECT status FROM wallet_relying_party_service WHERE id = 'service'", String.class));
        assertEquals(certificatesBefore, jdbc.queryForList("SELECT * FROM relying_party_certificates"));
    }

    @Test
    @DisplayName("Should delete inactive registrations and retain active registration data")
    void shouldDeleteInactiveRegistrationsAndRetainActiveRegistrationData() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("42").load().migrate();

        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri,
                 active, created_at)
            VALUES
                ('drop-party', 'Inactive', '123456780', TRUE, '[]', '[]', '[]', '[]', '[]', '[]', FALSE, '2024-01-01'),
                ('keep-party', 'Active', '123456781', TRUE, '[]', '[]', '[]', '[]', '[]', '[]', TRUE, '2024-01-01')
            """);
        for (String party : List.of("drop-party", "keep-party")) {
            jdbc.update("""
                INSERT INTO legal_person (id, wallet_relying_party_id, legal_name, established_by_law)
                VALUES (?, ?, '[]', '[]')
                """, party, party);
            jdbc.update("""
                INSERT INTO wallet_relying_party_x5c (wallet_relying_party_id, position, certificate_chain)
                VALUES (?, 0, 'chain')
                """, party);
        }

        String references = """
            [{"identifier":[{"type":"urn:example:identifier","identifier":"party"}],"service":"deleted","register":"https://registry.example"}]
            """;
        for (String service : List.of("drop-parent-active", "drop-parent-inactive", "drop-child", "keep-service")) {
            boolean active = service.equals("drop-parent-active") || service.equals("keep-service");
            String party = service.startsWith("drop-parent") ? "drop-party" : "keep-party";
            jdbc.update("""
                INSERT INTO wallet_relying_party_service
                    (id, service_trade_name, wallet_relying_party_id, active, status, created_at, uses_intermediaries)
                VALUES (?, 'Service', ?, ?, ?, '2024-01-01', ?)
                """, service, party, active, active ? "active" : "suspended",
                service.equals("keep-service") ? references : "[]");
            jdbc.update("""
                INSERT INTO relying_party_instance (id, wallet_relying_party_service_id, active)
                VALUES (?, ?, ?)
                """, service, service, !service.equals("keep-service"));
            jdbc.update("""
                INSERT INTO wallet_relying_party_service_entitlement
                    (id, wallet_relying_party_service_id, entitlement)
                VALUES (?, ?, 'urn:test:issuer')
                """, service, service);
            jdbc.update("""
                INSERT INTO relying_party_entitlement (id, relying_party_instance_id, service_entitlement_id)
                VALUES (?, ?, ?)
                """, service, service, service);
            jdbc.update("""
                INSERT INTO relying_party_eaa (id, relying_party_instance_id, namespace, intent)
                VALUES (?, ?, 'namespace', 'intent')
                """, service, service);
            jdbc.update("""
                INSERT INTO relying_party_certificates
                    (id, type, relying_party_instance_id, entitlement_id, issuer, ca_id, certificate_pem,
                     subject_dn, serial_no)
                VALUES (?, 'ISSUER', ?, ?, 'issuer', 'ca', 'pem', 'subject', ?),
                       (?, 'ACCESS', ?, NULL, 'issuer', 'ca', 'pem', 'subject', ?)
                """, service + "-issuer", service, service, service + "-issuer",
                service + "-access", service, service + "-access");
            jdbc.update("""
                INSERT INTO wallet_relying_party_service_intended_use
                    (id, wallet_relying_party_service_id, purpose, privacy_policy)
                VALUES (?, ?, '[]', '[]')
                """, service, service);
            jdbc.update("""
                INSERT INTO wallet_relying_party_service_intended_use_credential (id, intended_use_id, format, meta, claims)
                VALUES (?, ?, 'format', '{}', '[]')
                """, service, service);
            jdbc.update("""
                INSERT INTO wallet_relying_party_service_provided_attestation
                    (id, wallet_relying_party_service_id, format, type)
                VALUES (?, ?, 'format', 'type')
                """, service, service);
        }
        jdbc.update("""
            INSERT INTO relying_party_instance (id, wallet_relying_party_service_id, active)
            VALUES ('keep-active-instance', 'keep-service', TRUE)
            """);

        List<String> tables = List.of(
            "wallet_relying_party", "legal_person", "wallet_relying_party_service",
            "relying_party_instance", "wallet_relying_party_service_entitlement", "relying_party_entitlement",
            "relying_party_eaa", "relying_party_certificates", "wallet_relying_party_service_intended_use",
            "wallet_relying_party_service_intended_use_credential", "wallet_relying_party_service_provided_attestation");
        Map<String, List<Map<String, Object>>> retainedRows = new LinkedHashMap<>();
        for (String table : tables) {
            retainedRows.put(table, jdbc.queryForList("SELECT * FROM " + table + " WHERE id LIKE 'keep-%' ORDER BY id"));
        }
        var retainedChains = jdbc.queryForList("""
            SELECT * FROM wallet_relying_party_x5c WHERE wallet_relying_party_id = 'keep-party'
            """);

        var cleanupMigration = Flyway.configure().configuration(flyway.getConfiguration()).target("43").load();
        cleanupMigration.migrate();

        for (String table : tables) {
            assertEquals(retainedRows.get(table), jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"), table);
        }
        assertEquals(retainedChains, jdbc.queryForList("SELECT * FROM wallet_relying_party_x5c"));
        cleanupMigration.validate();
        assertEquals(0, cleanupMigration.migrate().migrationsExecuted);
    }

    @Test
    @DisplayName("Should preserve an active instance certificate when its role belongs to an inactive service")
    void shouldPreserveAnActiveInstanceCertificateWhenItsRoleBelongsToAnInactiveService() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("42").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri, created_at)
            VALUES ('party', 'Party', '123456780', TRUE, '[]', '[]', '[]', '[]', '[]', '[]', '2024-01-01')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, active, status, created_at)
            VALUES ('keep-service', 'Active', 'party', TRUE, 'active', '2024-01-01'),
                   ('drop-service', 'Inactive', 'party', FALSE, 'suspended', '2024-01-01')
            """);
        jdbc.update("""
            INSERT INTO relying_party_instance (id, wallet_relying_party_service_id)
            VALUES ('keep-instance', 'keep-service'), ('drop-instance', 'drop-service')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service_entitlement (id, wallet_relying_party_service_id, entitlement)
            VALUES ('role', 'drop-service', 'urn:test:issuer')
            """);
        jdbc.update("""
            INSERT INTO relying_party_entitlement (id, relying_party_instance_id, service_entitlement_id)
            VALUES ('selection', 'drop-instance', 'role')
            """);
        jdbc.update("""
            INSERT INTO relying_party_certificates
                (id, type, relying_party_instance_id, entitlement_id, issuer, ca_id, certificate_pem, subject_dn, serial_no)
            VALUES ('certificate', 'ISSUER', 'keep-instance', 'selection', 'issuer', 'ca', 'pem', 'subject', 'serial'),
                   ('drop-certificate', 'ACCESS', 'drop-instance', NULL, 'issuer', 'ca', 'pem', 'subject', 'drop-serial')
            """);

        assertThrows(FlywayException.class, flyway::migrate);

        assertEquals("keep-instance", jdbc.queryForObject("""
            SELECT relying_party_instance_id FROM relying_party_certificates WHERE id = 'certificate'
            """, String.class));
        assertEquals(1, jdbc.queryForObject("""
            SELECT COUNT(*) FROM relying_party_certificates WHERE id = 'drop-certificate'
            """, Integer.class));
    }

    @Test
    @DisplayName("Backfills WRP and service creation dates and service status")
    void backfillsServiceStatusAndCreationDateFromExistingFields() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("40").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri,
                 created_ms, last_updated_ms)
            VALUES ('party', 'Party', '123456785', TRUE, '[]', '[]', '[]', '[]', '[]', '[]', 1704240000000, 1704240000000)
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, created_ms, last_updated_ms, active)
            VALUES
                ('active-service', 'Active', 'party', 1704067200000, 1704067200000, TRUE),
                ('suspended-service', 'Suspended', 'party', 1704153600000, 1704153600000, FALSE)
            """);

        Flyway.configure().configuration(flyway.getConfiguration()).target("41").load().migrate();

        assertEquals(LocalDate.of(2024, 1, 3), jdbc.queryForObject("""
            SELECT created_at
            FROM wallet_relying_party
            WHERE id = 'party'
            """, java.sql.Date.class).toLocalDate());
        assertNull(jdbc.queryForObject("""
            SELECT revoked_at
            FROM wallet_relying_party
            WHERE id = 'party'
            """, java.sql.Date.class));

        assertEquals("active", jdbc.queryForObject("""
            SELECT status
            FROM wallet_relying_party_service
            WHERE id = 'active-service'
            """, String.class));
        assertEquals(LocalDate.of(2024, 1, 1), jdbc.queryForObject("""
            SELECT created_at
            FROM wallet_relying_party_service
            WHERE id = 'active-service'
            """, java.sql.Date.class).toLocalDate());
        assertNull(jdbc.queryForObject("""
            SELECT suspended_at
            FROM wallet_relying_party_service
            WHERE id = 'active-service'
            """, java.sql.Date.class));

        assertEquals("suspended", jdbc.queryForObject("""
            SELECT status
            FROM wallet_relying_party_service
            WHERE id = 'suspended-service'
            """, String.class));
        assertEquals(LocalDate.of(2024, 1, 2), jdbc.queryForObject("""
            SELECT created_at
            FROM wallet_relying_party_service
            WHERE id = 'suspended-service'
            """, java.sql.Date.class).toLocalDate());
        assertNull(jdbc.queryForObject("""
            SELECT suspended_at
            FROM wallet_relying_party_service
            WHERE id = 'suspended-service'
            """, java.sql.Date.class));
    }

    @Test
    @DisplayName("Backfills provided attestations and preserves trusted authorities")
    void backfillsProvidedAttestationsAndPreservesTrustedAuthorities() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("39").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri)
            VALUES ('party', 'Party', '123456785', TRUE, '[]', '[]', '[]', '[]', '[]', '[]')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, created_ms, last_updated_ms,
                 provides_attestations)
            VALUES ('service-with-attestations', 'Service', 'party', 1, 1, ?)
            """, """
            [
              {
                "format": "dc+sd-jwt",
                "type": "https://schemas.example/payment",
                "trustedAuthorities": [
                  {
                    "frameworkType": "etsi_tl",
                    "value": "https://trust.example/list",
                    "isLOTE": true
                  }
                ]
              },
              {
                "format": "mso_mdoc",
                "type": "org.iso.18013.5.1.mDL"
              }
            ]
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, created_ms, last_updated_ms)
            VALUES ('service-without-attestations', 'Empty Service', 'party', 1, 1)
            """);

        flyway.migrate();

        assertEquals(2, jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM wallet_relying_party_service_provided_attestation
            WHERE wallet_relying_party_service_id = 'service-with-attestations'
            """, Integer.class));
        assertEquals("https://schemas.example/payment", jdbc.queryForObject("""
            SELECT type
            FROM wallet_relying_party_service_provided_attestation
            WHERE wallet_relying_party_service_id = 'service-with-attestations'
              AND format = 'dc+sd-jwt'
            """, String.class));
        assertEquals(1, jdbc.queryForObject("""
            SELECT JSON_CONTAINS(
                trusted_authorities,
                '{"frameworkType":"etsi_tl","value":"https://trust.example/list","isLOTE":true}',
                '$'
            )
            FROM wallet_relying_party_service_provided_attestation
            WHERE wallet_relying_party_service_id = 'service-with-attestations'
              AND format = 'dc+sd-jwt'
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT JSON_LENGTH(trusted_authorities)
            FROM wallet_relying_party_service_provided_attestation
            WHERE wallet_relying_party_service_id = 'service-with-attestations'
              AND format = 'mso_mdoc'
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*)
            FROM wallet_relying_party_service_provided_attestation
            WHERE wallet_relying_party_service_id = 'service-without-attestations'
            """, Integer.class));
    }

    @Test
    @DisplayName("Should preserve legacy URLs and stop dropping the table when rows remain")
    void shouldPreserveLegacyUrlsAndStopDroppingTheTableWhenRowsRemain() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("37").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri)
            VALUES ('party', 'Party', '123456785', TRUE, '[]', '[]', '[]', '[]', '[]', '[]')
            """);
        insertService("service", null);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service_credential_issuer_url
                (id, wallet_relying_party_service_id, entitlement, credential_issuer_url)
            VALUES ('legacy-url', 'service', 'urn:test:issuer', 'https://issuer.example')
            """);

        assertThrows(FlywayException.class, flyway::migrate);

        assertEquals(1, jdbc.queryForObject("""
            SELECT COUNT(*) FROM wallet_relying_party_service_credential_issuer_url
            """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party_service_credential_issuer_url'
            """, Integer.class));
    }

    @Test
    @DisplayName("Should add the original composite index for WRP collection pagination")
    void shouldAddTheOriginalCompositeIndexForWrpCollectionPagination() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("28").load().migrate();
        List<String> columns = jdbc.queryForList("""
            SELECT COLUMN_NAME FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party'
              AND INDEX_NAME = 'idx_wrp_active_created_id'
            ORDER BY SEQ_IN_INDEX
            """, String.class);

        assertEquals(List.of("active", "created_ms", "id"), columns);
    }

    @Test
    @DisplayName("Deactivate existing descendants of inactive parties when adding service status")
    void deactivatesExistingDescendantsOfInactivePartiesWhenAddingServiceStatus() {
        flyway.clean();
        Flyway.configure()
            .configuration(flyway.getConfiguration())
            .target("26")
            .load()
            .migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri, active)
            VALUES ('inactive-party', 'Party', '123456785', TRUE, '[]', '[]', '[]', '[]', '[]', '[]', FALSE)
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, created_ms, last_updated_ms)
            VALUES ('inactive-service', 'Service', 'inactive-party', 1, 1)
            """);
        jdbc.update("""
            INSERT INTO relying_party_instance
                (id, wallet_relying_party_service_id, created_ms, last_updated_ms, active)
            VALUES ('inactive-instance', 'inactive-service', 1, 1, TRUE)
            """);

        Flyway.configure().configuration(flyway.getConfiguration()).target("27").load().migrate();

        assertFalse(jdbc.queryForObject(
            "SELECT active FROM wallet_relying_party_service WHERE id = 'inactive-service'", Boolean.class));
        assertFalse(jdbc.queryForObject(
            "SELECT active FROM relying_party_instance WHERE id = 'inactive-instance'", Boolean.class));
    }

    @Test
    @DisplayName("Flatten nested service descriptions and keep null and flat values")
    void flattensNestedServiceDescriptionsAndKeepsNullAndFlatValues() {
        flyway.clean();
        Flyway.configure()
            .configuration(flyway.getConfiguration())
            .target("28")
            .load()
            .migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri)
            VALUES ('party', 'Party', '123456785', TRUE, '[]', '[]', '[]', '[]', '[]', '[]')
            """);
        insertService("nested", """
            [[{"lang":"nb","content":"Norsk"},{"lang":"en","content":"English"}],[{"lang":"nn","content":"Nynorsk"}]]
            """);
        insertService("flat", "[{\"lang\":\"nb\",\"content\":\"Norsk\"}]");
        insertService("none", null);

        flyway.migrate();

        assertEquals(List.of("Norsk", "English", "Nynorsk"), jdbc.queryForList(
            "SELECT content FROM JSON_TABLE((SELECT srv_description FROM wallet_relying_party_service WHERE id = 'nested'),"
                + " '$[*]' COLUMNS (position FOR ORDINALITY, content TEXT PATH '$.content')) AS d ORDER BY position",
            String.class));
        assertEquals("nb", jdbc.queryForObject(
            "SELECT JSON_VALUE(srv_description, '$[0].lang') FROM wallet_relying_party_service WHERE id = 'flat'",
            String.class));
        assertNull(jdbc.queryForObject(
            "SELECT srv_description FROM wallet_relying_party_service WHERE id = 'none'", String.class));
    }

    @Test
    @DisplayName("Should read services with empty relationship lists after the upgrade")
    void shouldReadServicesWithEmptyRelationshipListsAfterTheUpgrade() {
        flyway.clean();
        Flyway.configure()
            .configuration(flyway.getConfiguration())
            .target("29")
            .load()
            .migrate();
        var partyId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri)
            VALUES (?, 'Party', '123456785', TRUE, '[]', '[]', '[]', '[]', '[]', '[]')
            """, partyId.toString());

        var legacyId = UUID.randomUUID();
        var serviceIds = List.of(legacyId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        String currentReference = """
            [{"identifier":[{"type":"urn:example:identifier","identifier":"party"}],"service":"service","register":"https://registry.example"}]
            """;
        var relationshipLists = List.of(
            List.of("[{\"service\":\"old-service\",\"register\":\"https://registry.example\"}]", "[]"),
            List.of("[]", "[\"old-service\"]"),
            List.of(currentReference, "[]"),
            List.of("[]", currentReference),
            List.of("[]", "[]"));
        for (int index = 0; index < serviceIds.size(); index++) {
            String uses = relationshipLists.get(index).getFirst();
            String served = relationshipLists.get(index).getLast();
            jdbc.update("""
                INSERT INTO wallet_relying_party_service
                    (id, service_trade_name, wallet_relying_party_id, created_ms, last_updated_ms,
                     service_identifier, srv_description, sub_entitlements, uses_intermediaries, served_wrp_services,
                     is_intermediary, active)
                VALUES (?, 'Service', ?, 1, 2, 'service', '[{"lang":"en","content":"Description"}]',
                        '["urn:test:payment"]', ?, ?, ?, FALSE)
                """, serviceIds.get(index).toString(), partyId.toString(), uses, served, uses.equals("[]"));
        }
        var instanceId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO relying_party_instance
                (id, wallet_relying_party_service_id, created_ms, last_updated_ms)
            VALUES (?, ?, 3, 4)
            """, instanceId.toString(), legacyId.toString());
        var intendedUseId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO wallet_relying_party_service_intended_use
                (id, wallet_relying_party_service_id, intended_use_identifier, purpose, privacy_policy)
            VALUES (?, ?, 'login', '[]', '[]')
            """, intendedUseId.toString(), legacyId.toString());
        var servicesBefore = jdbc.queryForList("SELECT * FROM wallet_relying_party_service ORDER BY id");
        servicesBefore.forEach(row -> {
            row.remove("provides_attestations");
            row.put("uses_intermediaries", "[]");
            row.put("served_wrp_services", "[]");
            row.put("issuer_policies", "[]");
            row.put("status", "suspended");
            row.put("created_at", java.sql.Date.valueOf("1970-01-01"));
            row.put("suspended_at", null);
            row.put("revoked_at", null);
        });
        var partiesBefore = jdbc.queryForList("SELECT * FROM wallet_relying_party");
        partiesBefore.forEach(row -> {
            row.put("created_at", java.sql.Date.valueOf("1970-01-01"));
            row.put("revoked_at", null);
        });
        var instancesBefore = jdbc.queryForList("SELECT * FROM relying_party_instance");
        var intendedUsesBefore = jdbc.queryForList("SELECT * FROM wallet_relying_party_service_intended_use");

        Flyway.configure().configuration(flyway.getConfiguration()).target("42").load().migrate();

        assertEquals(servicesBefore, jdbc.queryForList("SELECT * FROM wallet_relying_party_service ORDER BY id"));
        assertEquals(partiesBefore, jdbc.queryForList("SELECT * FROM wallet_relying_party"));
        assertEquals(instancesBefore, jdbc.queryForList("SELECT * FROM relying_party_instance"));
        assertEquals(intendedUsesBefore, jdbc.queryForList("SELECT * FROM wallet_relying_party_service_intended_use"));

        jdbc.update("UPDATE wallet_relying_party SET active = TRUE");
        jdbc.update("UPDATE wallet_relying_party_service SET active = TRUE");
        flyway.migrate();

        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(flyway.getConfiguration().getDataSource());
        factory.setPackagesToScan("no.eudiw.rp.register.domain");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.afterPropertiesSet();
        try (var entityManager = factory.getObject().createEntityManager()) {
            for (var serviceId : serviceIds) {
                var service = entityManager.find(WalletRelyingPartyService.class, serviceId);
                assertEquals(List.of(), service.getProvidesAttestations());
                assertEquals(List.of(), service.getIssuerPolicies());
                assertEquals(List.of(), service.getUsesIntermediaries());
                assertEquals(List.of(), service.getServedWRPServices());
                assertEquals(partyId, service.getWalletRelyingParty().getId());
            }
            var service = entityManager.find(WalletRelyingPartyService.class, legacyId);
            assertEquals(instanceId, service.getRelyingPartyInstances().getFirst().getId());
            assertEquals(intendedUseId, service.getIntendedUses().getFirst().getId());
        } finally {
            factory.destroy();
        }
    }

    @Test
    @DisplayName("Should keep service URL text and certificate links after migration")
    void shouldKeepServiceUrlTextAndCertificateLinksAfterMigration() {
        prepareCredentialIssuerUrlHistory();
        jdbc.update("""
            INSERT INTO relying_party_entitlement
                (id, relying_party_instance_id, entitlement, credential_issuer_url)
            VALUES ('issuer-role', 'instance-1', 'urn:test:Issuer', 'https://issuer.example/Path'),
                   ('null-role', 'instance-2', 'urn:test:Issuer', NULL),
                   ('duplicate-role', 'instance-3', 'urn:test:Issuer', 'https://issuer.example/Path'),
                   ('lowercase-role', 'instance-4', 'urn:test:issuer', 'https://issuer.example/path'),
                   ('padded-role', 'instance-5', 'urn:test:Issuer ', 'https://issuer.example/Path '),
                   ('no-url', 'instance-1', 'urn:test:no-url', NULL),
                   ('other-no-url', 'instance-2', 'urn:test:no-url', NULL),
                   ('other-service-role', 'other-instance', 'urn:test:Issuer', 'https://other.example/Path')
            """);
        jdbc.update("""
            INSERT INTO relying_party_certificates
                (id, type, relying_party_instance_id, entitlement_id, issuer, ca_id,
                 certificate_pem, subject_dn, serial_no, valid_from_ms, valid_until_ms, revocation_status)
            VALUES ('certificate', 'ISSUER', 'instance-1', 'issuer-role', 'issuer', 'ca',
                    'pem', 'subject', 'serial', 10, 20, 0)
            """);
        var entitlementsBefore = jdbc.queryForList("SELECT id, relying_party_instance_id, entitlement FROM relying_party_entitlement ORDER BY id");
        var certificatesBefore = jdbc.queryForList("SELECT * FROM relying_party_certificates");
        var instancesBefore = jdbc.queryForList("SELECT * FROM relying_party_instance ORDER BY id");

        Flyway.configure().configuration(flyway.getConfiguration()).target("34").load().migrate();

        assertEquals(List.of(
            List.of("other-service", "urn:test:Issuer", "https://other.example/Path"),
            List.of("service", "urn:test:Issuer", "https://issuer.example/Path"),
            List.of("service", "urn:test:Issuer ", "https://issuer.example/Path "),
            List.of("service", "urn:test:issuer", "https://issuer.example/path")), jdbc.query("""
                SELECT wallet_relying_party_service_id, entitlement, credential_issuer_url
                FROM wallet_relying_party_service_credential_issuer_url
                ORDER BY wallet_relying_party_service_id, BINARY entitlement
                """, (row, index) -> List.of(row.getString(1), row.getString(2), row.getString(3))));
        assertEquals(entitlementsBefore, jdbc.queryForList("SELECT id, relying_party_instance_id, entitlement FROM relying_party_entitlement ORDER BY id"));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'relying_party_entitlement'
              AND COLUMN_NAME = 'credential_issuer_url'
            """, Integer.class));
        assertEquals(certificatesBefore, jdbc.queryForList("SELECT * FROM relying_party_certificates"));
        assertEquals(instancesBefore, jdbc.queryForList("SELECT * FROM relying_party_instance ORDER BY id"));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
            INSERT INTO wallet_relying_party_service_credential_issuer_url
                (id, wallet_relying_party_service_id, entitlement, credential_issuer_url)
            VALUES ('duplicate', 'service', 'urn:test:Issuer', 'https://different.example')
            """));
    }

    @Test
    @DisplayName("Should keep service URLs without instances and remove URLs with the service")
    void shouldKeepServiceUrlsWithoutInstancesAndRemoveUrlsWithService() {
        var partyId = UUID.randomUUID();
        var serviceId = UUID.randomUUID();
        var instanceId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri,
                 created_at)
            VALUES (?, 'Party', '123456785', TRUE, '[]', '[]', '[]', '[]', '[]', '[]', '1970-01-01')
            """, partyId.toString());
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, created_ms, last_updated_ms, status, created_at)
            VALUES (?, 'Service', ?, 1, 1, 'active', '1970-01-01')
            """, serviceId.toString(), partyId.toString());
        jdbc.update("""
            INSERT INTO relying_party_instance
                (id, wallet_relying_party_service_id, created_ms, last_updated_ms)
            VALUES (?, ?, 1, 1)
            """, instanceId.toString(), serviceId.toString());
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(flyway.getConfiguration().getDataSource());
        factory.setPackagesToScan("no.eudiw.rp.register.domain");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.afterPropertiesSet();
        try (var entityManager = factory.getObject().createEntityManager()) {
            entityManager.getTransaction().begin();
            var service = entityManager.find(WalletRelyingPartyService.class, serviceId);
            service.setEntitlements(List.of("urn:test:Issuer", "urn:test:issuer", "urn:test:no-url"));
            service.setCredentialIssuerUrl("urn:test:Issuer", "https://issuer.example/Path");
            service.setCredentialIssuerUrl("urn:test:issuer", "https://issuer.example/path");
            var instance = service.getRelyingPartyInstances().getFirst();
            instance.setRelyingPartyEntitlements(List.of(new RelyingPartyEntitlement("urn:test:Issuer")));
            entityManager.getTransaction().commit();
            entityManager.clear();

            entityManager.getTransaction().begin();
            service = entityManager.find(WalletRelyingPartyService.class, serviceId);
            assertEquals(3, service.getServiceEntitlements().size());
            var role = service.requireServiceEntitlement("urn:test:Issuer");
            assertEquals("https://issuer.example/Path", role.getCredentialIssuerUrl());
            assertEquals(serviceId, role.getWalletRelyingPartyService().getId());
            assertEquals("https://issuer.example/path",
                service.requireServiceEntitlement("urn:test:issuer").getCredentialIssuerUrl());
            assertNull(service.getCredentialIssuerUrl("urn:test:no-url"));
            assertEquals(role.getId(), service.getRelyingPartyInstances().getFirst()
                .getRelyingPartyEntitlements().getFirst().getServiceEntitlement().getId());

            service.setRelyingPartyInstances(List.of());
            entityManager.getTransaction().commit();
            entityManager.clear();

            service = entityManager.find(WalletRelyingPartyService.class, serviceId);
            assertEquals("https://issuer.example/Path", service.getCredentialIssuerUrl("urn:test:Issuer"));
        } finally {
            factory.destroy();
        }
        jdbc.update("DELETE FROM wallet_relying_party_service WHERE id = ?", serviceId.toString());
        assertEquals(0, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wallet_relying_party_service_entitlement", Integer.class));
    }

    private void prepareCredentialIssuerUrlHistory() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("33").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri)
            VALUES ('party', 'Party', '123456785', TRUE, '[]', '[]', '[]', '[]', '[]', '[]')
            """);
        insertService("service", null);
        insertService("other-service", null);
        jdbc.update("""
            INSERT INTO relying_party_instance
                (id, wallet_relying_party_service_id, created_ms, last_updated_ms, active)
            VALUES ('instance-1', 'service', 1, 1, TRUE), ('instance-2', 'service', 1, 1, FALSE),
                   ('instance-3', 'service', 1, 1, TRUE), ('instance-4', 'service', 1, 1, TRUE),
                   ('instance-5', 'service', 1, 1, TRUE), ('other-instance', 'other-service', 1, 1, TRUE)
            """);
    }

    private void insertService(String id, String srvDescription) {
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, created_ms, last_updated_ms, srv_description)
            VALUES (?, 'Service', 'party', 1, 1, ?)
            """, id, srvDescription);
    }

    @Test
    @DisplayName("Move the existing name to trade name and seed TS5 party data")
    void movesTheExistingNameToTradeNameAndSeedsTs5PartyData() {
        flyway.clean();
        Flyway.configure()
            .configuration(flyway.getConfiguration())
            .target("21")
            .load()
            .migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party (id, legal_name, orgno, is_psb)
            VALUES ('party-1', 'Party 1', '123456785', TRUE)
            """);

        flyway.migrate();

        assertEquals("Party 1", jdbc.queryForObject(
            "SELECT trade_name FROM wallet_relying_party WHERE id = 'party-1'", String.class));
        assertEquals("[\"Party 1\"]", jdbc.queryForObject(
            "SELECT legal_name FROM legal_person WHERE wallet_relying_party_id = 'party-1'",
            String.class));
        assertEquals("[]", jdbc.queryForObject(
            "SELECT policy FROM wallet_relying_party WHERE id = 'party-1'", String.class));
        assertEquals("[]", jdbc.queryForObject(
            "SELECT identifier FROM wallet_relying_party WHERE id = 'party-1'", String.class));
        assertEquals("[]", jdbc.queryForObject(
            "SELECT postal_address FROM wallet_relying_party WHERE id = 'party-1'", String.class));
        assertEquals("[]", jdbc.queryForObject(
            "SELECT email FROM wallet_relying_party WHERE id = 'party-1'", String.class));
        assertEquals("[]", jdbc.queryForObject(
            "SELECT phone FROM wallet_relying_party WHERE id = 'party-1'", String.class));
        assertEquals("[]", jdbc.queryForObject(
            "SELECT info_uri FROM wallet_relying_party WHERE id = 'party-1'", String.class));
        assertEquals(2, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME IN (
                  'legal_person',
                  'wallet_relying_party_x5c'
              )
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wallet_relying_party_identifier'
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME IN ('legal_person_legal_name')
            """, Integer.class));
        assertEquals("[]", jdbc.queryForObject(
            "SELECT established_by_law FROM legal_person WHERE wallet_relying_party_id = 'party-1'",
            String.class));
        assertEquals(1, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'legal_person'
              AND COLUMN_NAME = 'legal_name'
              AND IS_NULLABLE = 'NO'
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wallet_relying_party_policy'
            """, Integer.class));
        assertEquals(6, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME = 'wallet_relying_party'
              AND COLUMN_NAME IN ('policy', 'identifier', 'postal_address', 'email', 'phone', 'info_uri')
              AND IS_NULLABLE = 'NO'
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME IN (
                  'wallet_relying_party_postal_address',
                  'wallet_relying_party_email',
                  'wallet_relying_party_phone',
                  'wallet_relying_party_info_uri'
              )
            """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME IN (
                  'legal_person_legal_names',
                  'wallet_relying_party_identifiers',
                  'wallet_relying_party_policies',
                  'wallet_relying_party_postal_addresses',
                  'wallet_relying_party_emails',
                  'wallet_relying_party_phones',
                  'wallet_relying_party_info_uris'
              )
            """, Integer.class));
        assertEquals("NO", jdbc.queryForObject(
            "SELECT country FROM wallet_relying_party WHERE id = 'party-1'", String.class));
        assertEquals("WalletRelyingParty", jdbc.queryForObject(
            "SELECT provider_type FROM wallet_relying_party WHERE id = 'party-1'", String.class));
        assertEquals(0, jdbc.queryForObject("""
            SELECT COUNT(*) FROM information_schema.TABLES
            WHERE TABLE_SCHEMA = DATABASE()
              AND TABLE_NAME IN (
                  'supervisory_authority',
                  'supervisory_authority_emails',
                  'supervisory_authority_phones',
                  'supervisory_authority_form_uris'
              )
            """, Integer.class));
        assertEquals("YES", jdbc.queryForObject("""
            SELECT IS_NULLABLE FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wallet_relying_party' AND COLUMN_NAME = 'trade_name'
            """, String.class));

        jdbc.update("DELETE FROM wallet_relying_party WHERE id = 'party-1'");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM legal_person", Integer.class));
    }

    @Test
    @DisplayName("Should keep existing certificate links after the instance ownership upgrade")
    void shouldKeepExistingCertificateLinksAfterInstanceOwnershipUpgrade() {
        flyway.clean();
        Flyway.configure()
            .configuration(flyway.getConfiguration())
            .target("31")
            .load()
            .migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri)
            VALUES ('party', 'Party', '123456785', TRUE, '[]', '[]', '[]', '[]', '[]', '[]')
            """);
        insertService("service", null);
        jdbc.update("""
            INSERT INTO relying_party_instance
                (id, wallet_relying_party_service_id, created_ms, last_updated_ms)
            VALUES ('instance', 'service', 1, 2), ('other-instance', 'service', 3, 4)
            """);
        jdbc.update("""
            INSERT INTO relying_party_entitlement (id, relying_party_instance_id, entitlement)
            VALUES ('role', 'instance', 'urn:test:issuer'), ('other-role', 'other-instance', 'urn:test:issuer')
            """);
        String insertCertificate = """
            INSERT INTO relying_party_certificates
                (id, type, relying_party_instance_id, entitlement_id, issuer, ca_id,
                 certificate_pem, subject_dn, serial_no, valid_from_ms, valid_until_ms, revocation_status)
            VALUES (?, ?, ?, ?, 'issuer', 'ca', 'pem', 'subject', ?, 10, 20, ?)
            """;
        jdbc.update(insertCertificate, "access", "ACCESS", "instance", null, "same-serial", -1);
        jdbc.update(insertCertificate, "issuer", "ISSUER", null, "role", "same-serial", 0);
        jdbc.update(insertCertificate, "rotated-issuer", "ISSUER", null, "role", "rotated-serial", -1);
        jdbc.update(insertCertificate, "other-issuer", "ISSUER", null, "other-role", "other-serial", -1);
        var historyBefore = jdbc.queryForList("SELECT * FROM relying_party_certificates ORDER BY id");
        historyBefore.forEach(row -> {
            if (row.get("type").equals("ISSUER")) {
                row.put("relying_party_instance_id", row.get("entitlement_id").equals("role")
                    ? "instance" : "other-instance");
            }
        });

        flyway.migrate();

        assertThrows(DataIntegrityViolationException.class, () ->
            jdbc.update("DELETE FROM relying_party_entitlement WHERE id = 'role'"));
        assertEquals(historyBefore, jdbc.queryForList("SELECT * FROM relying_party_certificates ORDER BY id"));
    }

    @Test
    @DisplayName("Enforce certificate ownership uniqueness and cascading deletion")
    void enforcesCertificateOwnershipUniquenessAndCascadingDeletion() {
        flyway.clean();
        Flyway.configure().configuration(flyway.getConfiguration()).target("34").load().migrate();
        jdbc.update("""
            INSERT INTO wallet_relying_party
                (id, trade_name, orgno, is_psb, policy, identifier, postal_address, email, phone, info_uri)
            VALUES ('party-1', 'Party 1', '123456785', TRUE, '[]', '[]', '[]', '[]', '[]', '[]')
            """);
        jdbc.update("""
            INSERT INTO wallet_relying_party_service
                (id, service_trade_name, wallet_relying_party_id, created_ms, last_updated_ms)
            VALUES ('service-1', 'Service 1', 'party-1', 1, 2)
            """);
        assertEquals("[]", jdbc.queryForObject(
            "SELECT sub_entitlements FROM wallet_relying_party_service WHERE id = 'service-1'", String.class));
        assertEquals("[]", jdbc.queryForObject(
            "SELECT provides_attestations FROM wallet_relying_party_service WHERE id = 'service-1'", String.class));
        assertNull(jdbc.queryForObject(
            "SELECT srv_description FROM wallet_relying_party_service WHERE id = 'service-1'", String.class));
        jdbc.update("""
            INSERT INTO relying_party_instance
                (id, wallet_relying_party_service_id, created_ms, last_updated_ms, active)
            VALUES ('instance-1', 'service-1', 1, 2, TRUE)
            """);
        jdbc.update("""
            INSERT INTO relying_party_entitlement
                (id, relying_party_instance_id, entitlement)
            VALUES ('entitlement-1', 'instance-1', 'urn:test:issuer')
            """);
        jdbc.update("""
            INSERT INTO relying_party_certificates (
                id, type, relying_party_instance_id, entitlement_id, issuer, ca_id,
                certificate_pem, subject_dn, serial_no, valid_from_ms, valid_until_ms, revocation_status
            ) VALUES
                ('access-1', 'ACCESS', 'instance-1', NULL, 'issuer', 'ca', 'pem',
                    'subject', 'same-serial', 10, 20, -1),
                ('issuer-1', 'ISSUER', 'instance-1', 'entitlement-1', 'issuer', 'ca', 'pem',
                    'subject', 'same-serial', 30, 40, 0)
            """);

        assertEquals(2, jdbc.queryForObject(
            "SELECT COUNT(*) FROM relying_party_certificates", Integer.class));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
            UPDATE relying_party_certificates
            SET relying_party_instance_id = NULL, entitlement_id = 'entitlement-1'
            WHERE id = 'access-1'
            """));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
            UPDATE relying_party_certificates SET entitlement_id = 'missing' WHERE id = 'issuer-1'
            """));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
            UPDATE relying_party_certificates SET relying_party_instance_id = NULL WHERE id = 'issuer-1'
            """));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
            UPDATE relying_party_certificates SET relying_party_instance_id = 'missing' WHERE id = 'issuer-1'
            """));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
            UPDATE relying_party_certificates SET type = 'OTHER' WHERE id = 'issuer-1'
            """));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
            UPDATE relying_party_certificates
            SET type = 'ACCESS', relying_party_instance_id = 'instance-1', entitlement_id = NULL
            WHERE id = 'issuer-1'
            """));

        assertThrows(DataIntegrityViolationException.class, () ->
            jdbc.update("DELETE FROM relying_party_instance WHERE id = 'instance-1'"));
        assertEquals(2, jdbc.queryForObject(
            "SELECT COUNT(*) FROM relying_party_certificates", Integer.class));
        jdbc.update("DELETE FROM relying_party_certificates WHERE id = 'issuer-1'");
        jdbc.update("DELETE FROM relying_party_entitlement WHERE id = 'entitlement-1'");
        jdbc.update("DELETE FROM relying_party_instance WHERE id = 'instance-1'");
        assertEquals(0, jdbc.queryForObject(
            "SELECT COUNT(*) FROM relying_party_certificates", Integer.class));
    }
}
