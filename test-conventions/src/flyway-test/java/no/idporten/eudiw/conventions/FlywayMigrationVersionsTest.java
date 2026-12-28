package no.idporten.eudiw.conventions;

import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.flyway.autoconfigure.FlywayProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class FlywayMigrationVersionsTest {

    @ParameterizedTest
    @ValueSource(strings = {"default", "systest"})
    @DisplayName("Migration versions are different across all active locations for each profile")
    void shouldHaveUniqueMigrationVersions(String profile) {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.profiles.active=" + profile)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    FlywayProperties properties = Binder.get(context.getEnvironment())
                            .bind("spring.flyway", FlywayProperties.class)
                            .orElseGet(FlywayProperties::new);
                    checkMigrationVersions(properties);
                });
    }

    private static void checkMigrationVersions(FlywayProperties properties) throws IOException {
        var resolver = new PathMatchingResourcePatternResolver();
        var scripts = new LinkedHashSet<Resource>();
        for (String location : properties.getLocations()) {
            String path = location.replaceFirst("^classpath:", "classpath*:")
                    .replaceFirst("^filesystem:", "file:");
            for (String suffix : properties.getSqlMigrationSuffixes()) {
                scripts.addAll(Arrays.asList(resolver.getResources(path + "/**/*" + suffix)));
            }
        }

        var versions = new TreeMap<MigrationVersion, Resource>();
        String prefix = properties.getSqlMigrationPrefix();
        String separator = properties.getSqlMigrationSeparator();
        for (Resource script : scripts) {
            String filename = script.getFilename();
            if (filename == null || !filename.startsWith(prefix)) {
                continue;
            }
            int separatorIndex = filename.indexOf(separator, prefix.length());
            if (separatorIndex < 0) {
                continue;
            }
            MigrationVersion version = MigrationVersion.fromVersion(
                    filename.substring(prefix.length(), separatorIndex));
            Resource previous = versions.putIfAbsent(version, script);
            assertNull(previous, () -> "Duplicate migration version " + version + ": "
                    + previous.getDescription() + " and " + script.getDescription());
        }
        assertFalse(versions.isEmpty(), "No versioned migrations found in " + properties.getLocations());
    }
}
