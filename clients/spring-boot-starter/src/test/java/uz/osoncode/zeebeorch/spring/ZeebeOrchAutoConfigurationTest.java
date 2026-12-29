package uz.osoncode.zeebeorch.spring;

import static org.assertj.core.api.Assertions.assertThat;

import io.camunda.client.CamundaClient;
import io.camunda.client.spring.configuration.CamundaAutoConfiguration;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.mock.env.MockEnvironment;
import uz.osoncode.zeebeorch.client.ZeebeOrch;

/** What the starter sets up. */
class ZeebeOrchAutoConfigurationTest {

    private final ApplicationContextRunner application = new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(ZeebeOrchAutoConfiguration.class))
            .withPropertyValues("zeebe-orch.url=http://127.0.0.1:1", "zeebe-orch.token=t");

    /** Workers with different ways to name their job type. */
    static class Names {

        @ZeebeOrchWorker
        void byMethod() {
        }

        @ZeebeOrchWorker("charge-${region}")
        void byValue() {
        }

        @ZeebeOrchWorker(type = "refund")
        void byType() {
        }
    }

    /** A worker that cannot work. */
    static class Broken {

        @ZeebeOrchWorker("charge")
        void charge(String unmarked) {
        }
    }

    @Test
    void shouldDoNothing_whenNoAddressIsSet() {
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(ZeebeOrchAutoConfiguration.class)).run(context -> assertThat(context).doesNotHaveBean(ZeebeOrch.class));
    }

    @Test
    void shouldSupportCamundasTypes_whenItsLibrariesAreThere() {
        application.run(context -> assertThat(context.getBeansOfType(MethodSupport.class).values()).hasOnlyElementsOfTypes(CamundaClientSupport.class, CamundaStarterSupport.class, StandardSupport.class).hasSize(3));
    }

    @Test
    void shouldWork_whenCamundasLibrariesAreMissing() {
        application.withClassLoader(new FilteredClassLoader("io.camunda")).run(context -> assertThat(context).hasNotFailed().hasSingleBean(StandardSupport.class).hasSingleBean(MethodSupport.class));
    }

    @Test
    void shouldWorkWithCamundasClientAlone() {
        application.withClassLoader(new FilteredClassLoader("io.camunda.client.exception", "io.camunda.client.jobhandling", "io.camunda.client.annotation"))
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(CamundaClientSupport.class).doesNotHaveBean(CamundaStarterSupport.class));
    }

    /** So that a program can move one worker after the other. */
    @Test
    void shouldWorkBesideCamundasStarter() {
        application.withConfiguration(AutoConfigurations.of(CamundaAutoConfiguration.class)).withPropertyValues("camunda.client.grpc-address=http://127.0.0.1:1", "camunda.client.rest-address=http://127.0.0.1:1")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(ZeebeOrch.class).hasSingleBean(CamundaClient.class));
    }

    @Test
    void shouldNotStart_whenAWorkerMethodCannotWork() {
        application.withBean(Broken.class).run(context -> assertThat(context).hasFailed().getFailure().rootCause().hasMessageContaining("@Variable"));
    }

    @Test
    void shouldNameTheJobType() {
        assertThat(jobType("byMethod")).isEqualTo("byMethod");
        assertThat(jobType("byValue")).isEqualTo("charge-eu");
        assertThat(jobType("byType")).isEqualTo("refund");
    }

    private static String jobType(String name) {
        try {
            Method method = Names.class.getDeclaredMethod(name);
            return WorkerStarter.jobType(method, AnnotatedElementUtils.findMergedAnnotation(method, ZeebeOrchWorker.class), new MockEnvironment().withProperty("region", "eu"));
        } catch (NoSuchMethodException e) {
            throw new IllegalArgumentException(name, e);
        }
    }
}
