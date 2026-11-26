package dev.qualitygate.architecture;

import static com.tngtech.archunit.lang.SimpleConditionEvent.violated;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import java.util.List;

@AnalyzeClasses(packages = "dev.qualitygate", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String BASE = "dev.qualitygate";
    private static final List<String> FEATURES = List.of("config", "finding", "analysis", "github", "report", "ci");
    private static final String KERNEL = BASE + ".shared.kernel";
    private static final String SHARED_ERROR = BASE + ".shared.error";
    private static final String TRANSACTIONAL = "jakarta.transaction.Transactional";

    /** Feature owning the class, or null when it is outside the feature packages. */
    private static String featureOf(JavaClass c) {
        String pkg = c.getPackageName();
        for (String f : FEATURES) {
            if (inPackage(pkg, BASE + "." + f)) {
                return f;
            }
        }
        return null;
    }

    private static boolean inPackage(String pkg, String root) {
        return pkg.equals(root) || pkg.startsWith(root + ".");
    }

    @ArchTest
    static final ArchRule domain_is_pure = classes()
            .that().resideInAPackage("..domain..")
            .should(new ArchCondition<JavaClass>(
                    "depend only on java.., own feature domain, shared.kernel and shared.error") {
                @Override
                public void check(JavaClass origin, ConditionEvents events) {
                    String feature = featureOf(origin);
                    String ownDomain = feature == null ? null : BASE + "." + feature + ".domain";
                    for (Dependency d : origin.getDirectDependenciesFromSelf()) {
                        JavaClass target = d.getTargetClass();
                        JavaClass t = target.isArray() ? target.getBaseComponentType() : target;
                        boolean ok = t.isPrimitive()
                                || t.getName().startsWith("java.")
                                || inPackage(t.getPackageName(), KERNEL)
                                || inPackage(t.getPackageName(), SHARED_ERROR)
                                || (ownDomain != null && inPackage(t.getPackageName(), ownDomain));
                        if (!ok) {
                            events.add(violated(origin, d.getDescription()));
                        }
                    }
                }
            });

    @ArchTest
    static final ArchRule kernel_is_plain_java = classes()
            .that().resideInAPackage(KERNEL + "..")
            .should(new ArchCondition<JavaClass>("depend only on java.. and the kernel itself") {
                @Override
                public void check(JavaClass origin, ConditionEvents events) {
                    for (Dependency d : origin.getDirectDependenciesFromSelf()) {
                        JavaClass target = d.getTargetClass();
                        JavaClass t = target.isArray() ? target.getBaseComponentType() : target;
                        if (!(t.isPrimitive() || t.getName().startsWith("java.")
                                || inPackage(t.getPackageName(), KERNEL))) {
                            events.add(violated(origin, d.getDescription()));
                        }
                    }
                }
            });

    @ArchTest
    static final ArchRule application_is_framework_free = noClasses()
            .that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "io.quarkus..", "org.hibernate..", "jakarta.persistence..", "jakarta.ws.rs..",
                    "com.fasterxml.jackson..", "..api..", "..infrastructure..");

    @ArchTest
    static final ArchRule api_does_not_reach_infrastructure = noClasses()
            .that().resideInAPackage("..api..")
            .should().dependOnClassesThat().resideInAnyPackage("..infrastructure..", "..application.port.out..");

    @ArchTest
    static final ArchRule nothing_depends_on_infrastructure = noClasses()
            .that().resideOutsideOfPackage("..infrastructure..")
            .should().dependOnClassesThat().resideInAPackage("..infrastructure..");

    /** Only the port.in rule: cycles between features are allowed, but the access path is not. */
    @ArchTest
    static final ArchRule cross_feature_only_via_port_in = classes()
            .should(new ArchCondition<JavaClass>("reach other features only through their application.port.in") {
                @Override
                public void check(JavaClass origin, ConditionEvents events) {
                    String from = featureOf(origin);
                    if (from == null) {
                        return;
                    }
                    for (Dependency d : origin.getDirectDependenciesFromSelf()) {
                        JavaClass t = d.getTargetClass();
                        String to = featureOf(t);
                        if (to == null || to.equals(from)) {
                            continue;
                        }
                        if (!inPackage(t.getPackageName(), BASE + "." + to + ".application.port.in")) {
                            events.add(violated(origin, d.getDescription()));
                        }
                    }
                }
            });

    @ArchTest
    static final ArchRule shared_is_independent = noClasses()
            .that().resideInAPackage("..shared..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    BASE + ".config..", BASE + ".finding..", BASE + ".analysis..",
                    BASE + ".github..", BASE + ".report..");

    @ArchTest
    static final ArchRule naming = CompositeArchRule
            .of(classes().that().areAnnotatedWith("jakarta.ws.rs.Path")
                    .should().haveSimpleNameEndingWith("Resource")
                    .andShould().resideInAPackage("..api.."))
            .and(classes().that().resideInAPackage("..application.port.in..")
                    .and().areInterfaces().and().areTopLevelClasses()
                    .should().haveSimpleNameEndingWith("UseCase"))
            .and(classes().that().resideInAPackage("..application.port.out..")
                    .and().areInterfaces().and().areTopLevelClasses()
                    .should().haveSimpleNameEndingWith("Port"))
            .and(classes().that().resideInAPackage("..application.service..")
                    .and().areTopLevelClasses()
                    .should().haveSimpleNameEndingWith("Service"))
            .and(classes().that().areAnnotatedWith("jakarta.persistence.Entity")
                    .should().haveSimpleNameEndingWith("Entity")
                    .andShould().resideInAPackage("..infrastructure.persistence.entity.."));

    @ArchTest
    static final ArchRule transactional_only_in_services = CompositeArchRule
            .of(noClasses().that().resideOutsideOfPackage("..application.service..")
                    .should().beAnnotatedWith(TRANSACTIONAL))
            .and(noMethods().that().areAnnotatedWith(TRANSACTIONAL)
                    .should().beDeclaredInClassesThat().resideOutsideOfPackage("..application.service.."));

    @ArchTest
    static final ArchRule dtos_stay_in_api = noClasses()
            .that().resideOutsideOfPackage("..api..")
            .should().dependOnClassesThat().resideInAPackage("..api.dto..");

    @ArchTest
    static final ArchRule dtos_do_not_use_domain = noClasses()
            .that().resideInAPackage("..api.dto..")
            .should().dependOnClassesThat().resideInAPackage("..domain..");
}
