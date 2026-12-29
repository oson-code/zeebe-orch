package uz.osoncode.zeebeorch.spring;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.Map;
import org.springframework.util.ReflectionUtils;
import org.springframework.util.StringUtils;

/** Shows a JSON object through one of Camunda's interfaces that consist of getters. */
final class JsonView implements InvocationHandler {

    private static final int GET = "get".length();

    private final Class<?> type;
    private final Map<String, Object> properties;
    private final Values values;

    private JsonView(Class<?> type, Map<String, Object> properties, Values values) {
        this.type = type;
        this.properties = properties;
        this.values = values;
    }

    static <T> T of(Class<T> type, Map<String, Object> properties, Values values) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, new JsonView(type, properties, values)));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
        if (ReflectionUtils.isObjectMethod(method)) {
            return objectMethod(proxy, method, arguments);
        }
        String property = StringUtils.uncapitalize(method.getName().substring(GET));
        if (method.isDefault() && !properties.containsKey(property)) {
            return InvocationHandler.invokeDefault(proxy, method, arguments);
        }
        return value(property, method);
    }

    private Object value(String property, Method getter) {
        Object value = properties.get(property);
        if (value == null) {
            return null;
        }
        return isView(getter.getReturnType()) ? of(getter.getReturnType(), values.properties(value), values) : values.read(property, value, getter.getGenericReturnType());
    }

    private static boolean isView(Class<?> type) {
        return type.isInterface() && !Map.class.isAssignableFrom(type) && !Collection.class.isAssignableFrom(type);
    }

    /** The text names no values, because it ends up in logs. */
    private Object objectMethod(Object proxy, Method method, Object[] arguments) {
        return switch (method.getName()) {
            case "equals" -> proxy == arguments[0];
            case "hashCode" -> System.identityHashCode(proxy);
            default -> type.getSimpleName();
        };
    }
}
