package uz.osoncode.zeebeorch.orchestrator.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.alwaysTrue;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Fails the build when a package boundary is crossed. */
@AnalyzeClasses(packages = "uz.osoncode.zeebeorch.orchestrator", importOptions = ImportOption.DoNotIncludeTests.class)
class StructureRulesTest {

    @ArchTest
    static final ArchRule FEATURES_TALK_ONLY_THROUGH_PUBLISHED_APIS = slices().matching("uz.osoncode.zeebeorch.orchestrator.feature.(*)..").should().notDependOnEachOther()
            .ignoreDependency(alwaysTrue(), resideInAPackage("..feature.*.api..")).as("a feature may only use another feature's api package");

    @ArchTest
    static final ArchRule INTEGRATIONS_ARE_LEAVES = noClasses().that().resideInAPackage("..integration..").should().dependOnClassesThat().resideInAPackage("..feature..");

    @ArchTest
    static final ArchRule COMMON_KNOWS_NO_FEATURE = noClasses().that().resideInAPackage("..common..").should().dependOnClassesThat().resideInAPackage("..feature..");

    @ArchTest
    static final ArchRule CONTROLLERS_USE_SERVICES = noClasses().that().resideInAPackage("..controller..").should().dependOnClassesThat().resideInAnyPackage("..repository..", "..entity..");

    @ArchTest
    static final ArchRule ONLY_THE_LISTENER_TALKS_TO_ZEEBE = noClasses().should().dependOnClassesThat().resideInAPackage("io.camunda..").as("only zeebe-listener-core may use the Camunda client");

    @ArchTest
    static final ArchRule HTTP_CLIENTS_LIVE_IN_INTEGRATIONS = noClasses().that().resideOutsideOfPackage("..integration..").should().dependOnClassesThat()
            .resideInAnyPackage("java.net.http..", "org.springframework.web.client..");
}
