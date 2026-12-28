package no.idporten.eudiw.conventions;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.platform.commons.annotation.Testable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;

import java.net.URISyntaxException;
import java.nio.file.Path;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.properties.CanBeAnnotated.Predicates.metaAnnotatedWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertFalse;

class TestConventionsTest {

    @Nested
    @DisplayName("Clean architecture")
    class CleanArchitecture {
        private static final DescribedPredicate<JavaClass> SERVICES = resideInAPackage("..service..")
                .or(metaAnnotatedWith(Service.class));

        private static final DescribedPredicate<JavaClass> REPOSITORIES = resideInAPackage("..repository..")
                .or(assignableTo("org.springframework.data.repository.Repository"))
                .or(metaAnnotatedWith(Repository.class));

        static final ArchRule SERVICES_DO_NOT_DEPEND_ON_CONTROLLERS = noClasses().that(SERVICES)
                .should().dependOnClassesThat().areMetaAnnotatedWith(Controller.class)
                .allowEmptyShould(true)
                .as("Services should not depend on controllers");

        static final ArchRule REPOSITORIES_DO_NOT_DEPEND_ON_CONTROLLERS = noClasses().that(REPOSITORIES)
                .should().dependOnClassesThat().areMetaAnnotatedWith(Controller.class)
                .allowEmptyShould(true)
                .as("Repositories should not depend on controllers");

        static final ArchRule REPOSITORIES_DO_NOT_DEPEND_ON_SERVICES = noClasses().that(REPOSITORIES)
                .should().dependOnClassesThat(SERVICES)
                .allowEmptyShould(true)
                .as("Repositories should not depend on services");

        static final ArchRule DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS = noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat(SERVICES.or(REPOSITORIES).or(metaAnnotatedWith(Controller.class)))
                .allowEmptyShould(true)
                .as("Domain classes should not depend on controllers, services or repositories");

        static final ArchRule DOMAIN_DOES_NOT_DEPEND_ON_INTEGRATIONS = noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAnyPackage("..integration..", "..integrations..")
                .allowEmptyShould(true)
                .as("Domain classes should not depend on integration packages");

        static final ArchRule DOMAIN_DOES_NOT_DEPEND_ON_API_OR_WEB = noClasses()
                .that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAnyPackage("..api..", "..web..")
                .allowEmptyShould(true)
                .as("Domain classes should not depend on API or web packages");

        @Test
        @DisplayName("Production classes follow domain and layer dependency rules")
        void shouldRejectReverseLayerDependencies() throws URISyntaxException {
            JavaClasses productionClasses = importProductionClasses();
            assertFalse(productionClasses.isEmpty(), "Production classes must be imported");
            CompositeArchRule.of(SERVICES_DO_NOT_DEPEND_ON_CONTROLLERS)
                    .and(REPOSITORIES_DO_NOT_DEPEND_ON_CONTROLLERS)
                    .and(REPOSITORIES_DO_NOT_DEPEND_ON_SERVICES)
                    .and(DOMAIN_DOES_NOT_DEPEND_ON_OUTER_LAYERS)
                    .and(DOMAIN_DOES_NOT_DEPEND_ON_INTEGRATIONS)
                    .and(DOMAIN_DOES_NOT_DEPEND_ON_API_OR_WEB)
                    .check(productionClasses);
        }
    }

    @Nested
    @DisplayName("Code practices")
    class CodePractices {
        static final ArchRule TEST_METHODS_HAVE_DISPLAY_NAMES = methods()
                .that().areMetaAnnotatedWith(Testable.class)
                .should().beAnnotatedWith(DisplayName.class)
                .andShould(new ArchCondition<>("have a nonblank DisplayName") {
                    @Override
                    public void check(JavaMethod method, ConditionEvents events) {
                        if (method.isAnnotatedWith(DisplayName.class)) {
                            boolean hasName = !method.getAnnotationOfType(DisplayName.class).value().isBlank();
                            events.add(new SimpleConditionEvent(method, hasName,
                                    method.getFullName() + " has a blank DisplayName"));
                        }
                    }
                })
                .as("Test methods should have a nonblank DisplayName");

        static final ArchRule DISABLED_METHODS_HAVE_REASONS = methods()
                .that().areAnnotatedWith(Disabled.class)
                .should(new ArchCondition<>("have a reason for being disabled") {
                    @Override
                    public void check(JavaMethod method, ConditionEvents events) {
                        boolean hasReason = !method.getAnnotationOfType(Disabled.class).value().isBlank();
                        events.add(new SimpleConditionEvent(method, hasReason,
                                method.getFullName() + " has a blank Disabled reason"));
                    }
                })
                .allowEmptyShould(true)
                .as("Disabled methods should have a reason");

        static final ArchRule DISABLED_CLASSES_HAVE_REASONS = classes()
                .that().areAnnotatedWith(Disabled.class)
                .should(new ArchCondition<>("have a reason for being disabled") {
                    @Override
                    public void check(JavaClass javaClass, ConditionEvents events) {
                        boolean hasReason = !javaClass.getAnnotationOfType(Disabled.class).value().isBlank();
                        events.add(new SimpleConditionEvent(javaClass, hasReason,
                                javaClass.getName() + " has a blank Disabled reason"));
                    }
                })
                .allowEmptyShould(true)
                .as("Disabled classes should have a reason");

        static final ArchRule PRODUCTION_FIELDS_ARE_NOT_INJECTED = fields()
                .should().notBeMetaAnnotatedWith(Autowired.class)
                .andShould().notBeMetaAnnotatedWith(Value.class)
                .andShould().notBeMetaAnnotatedWith("jakarta.inject.Inject")
                .andShould().notBeMetaAnnotatedWith("javax.inject.Inject")
                .andShould().notBeMetaAnnotatedWith("jakarta.annotation.Resource")
                .andShould().notBeMetaAnnotatedWith("javax.annotation.Resource")
                .allowEmptyShould(true)
                .as("Production fields should not use injection annotations");

        static final ArchRule PRODUCTION_CLASSES_DO_NOT_ACCESS_STANDARD_OUTPUT = noClasses()
                .should().accessField(System.class, "out")
                .orShould().accessField(System.class, "err")
                .as("Production classes should not access System.out or System.err");

        private final JavaClasses testClasses = new ClassFileImporter()
                .importUrl(TestConventionsTest.class.getProtectionDomain().getCodeSource().getLocation());

        @Test
        @DisplayName("Production fields do not use injection annotations")
        void shouldRejectProductionFieldInjection() throws URISyntaxException {
            JavaClasses productionClasses = importProductionClasses();
            assertFalse(productionClasses.isEmpty(), "Production classes must be imported");
            PRODUCTION_FIELDS_ARE_NOT_INJECTED.check(productionClasses);
        }

        @Test
        @DisplayName("Production classes do not access System.out or System.err")
        void shouldRejectDirectStandardOutputAccess() throws URISyntaxException {
            JavaClasses productionClasses = importProductionClasses();
            assertFalse(productionClasses.isEmpty(), "Production classes must be imported");
            PRODUCTION_CLASSES_DO_NOT_ACCESS_STANDARD_OUTPUT.check(productionClasses);
        }

        @Test
        @DisplayName("Test methods have display names")
        void shouldRequireDisplayNamesOnTestMethods() {
            TEST_METHODS_HAVE_DISPLAY_NAMES.check(testClasses);
        }

        @Test
        @DisplayName("Disabled test methods have reasons")
        void shouldRequireReasonsForDisabledTestMethods() {
            DISABLED_METHODS_HAVE_REASONS.check(testClasses);
        }

        @Test
        @DisplayName("Disabled test classes have reasons")
        void shouldRequireReasonsForDisabledTestClasses() {
            DISABLED_CLASSES_HAVE_REASONS.check(testClasses);
        }
    }

    private static JavaClasses importProductionClasses() throws URISyntaxException {
        Path testClassesDirectory = Path.of(TestConventionsTest.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI());
        return new ClassFileImporter().importPath(testClassesDirectory.resolveSibling("classes"));
    }

}
