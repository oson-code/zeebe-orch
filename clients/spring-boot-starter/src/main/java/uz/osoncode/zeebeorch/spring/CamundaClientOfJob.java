package uz.osoncode.zeebeorch.spring;

import io.camunda.client.CamundaClient;
import io.camunda.client.api.worker.JobClient;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Supplier;

/** Camunda's whole client in a worker method: the commands that end the job answer it, and all others go through the orchestrator to Camunda. */
final class CamundaClientOfJob implements InvocationHandler {

    private final Supplier<CamundaClient> gateway;
    private final JobClient job;

    private CamundaClientOfJob(Supplier<CamundaClient> gateway, JobClient job) {
        this.gateway = gateway;
        this.job = job;
    }

    static CamundaClient of(Supplier<CamundaClient> gateway, JobClient job) {
        return (CamundaClient) Proxy.newProxyInstance(CamundaClient.class.getClassLoader(), new Class<?>[]{CamundaClient.class}, new CamundaClientOfJob(gateway, job));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
        if (method.getName().equals("close")) {
            // all jobs share the connection, so it stays open
            return null;
        }
        try {
            return method.invoke(method.getDeclaringClass() == JobClient.class ? job : gateway.get(), arguments);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
