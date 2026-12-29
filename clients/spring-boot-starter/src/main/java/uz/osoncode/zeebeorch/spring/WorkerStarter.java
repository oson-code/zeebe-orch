package uz.osoncode.zeebeorch.spring;

import java.lang.reflect.Method;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;
import uz.osoncode.zeebeorch.client.WorkerBuilder;
import uz.osoncode.zeebeorch.client.ZeebeOrch;

/** Starts the workers when the application is ready, and stops them first when it shuts down. */
final class WorkerStarter implements SmartLifecycle {

    private final ZeebeOrch client;
    private final ListableBeanFactory beans;
    private final Environment environment;
    private final List<MethodSupport> supports;
    private volatile boolean running;

    WorkerStarter(ZeebeOrch client, ListableBeanFactory beans, Environment environment, List<MethodSupport> supports) {
        this.client = client;
        this.beans = beans;
        this.environment = environment;
        this.supports = supports;
    }

    /** Looks at all methods before it opens the first worker, so that a mistake in one of them leaves nothing half started. */
    @Override
    public void start() {
        List<WorkerBuilder> workers = Stream.of(beans.getBeanDefinitionNames()).flatMap(this::workers).toList();
        running = true;
        workers.forEach(WorkerBuilder::open);
    }

    private Stream<WorkerBuilder> workers(String bean) {
        Class<?> type = beans.getType(bean);
        if (type == null) {
            return Stream.empty();
        }
        return MethodIntrospector.selectMethods(type, (MethodIntrospector.MetadataLookup<ZeebeOrchWorker>) method -> AnnotatedElementUtils.findMergedAnnotation(method, ZeebeOrchWorker.class))
                .entrySet().stream().map(found -> worker(beans.getBean(bean), found.getKey(), found.getValue()));
    }

    private WorkerBuilder worker(Object bean, Method method, ZeebeOrchWorker worker) {
        WorkerMethod handler = new WorkerMethod(bean, method, AopUtils.selectInvocableMethod(method, bean.getClass()), worker.autoComplete(), supports);
        return client.worker(jobType(method, worker, environment)).concurrency(worker.concurrency()).handler(handler);
    }

    static String jobType(Method method, ZeebeOrchWorker worker, Environment environment) {
        return StringUtils.hasText(worker.value()) ? environment.resolveRequiredPlaceholders(worker.value()) : method.getName();
    }

    @Override
    public void stop() {
        running = false;
        client.close();
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
