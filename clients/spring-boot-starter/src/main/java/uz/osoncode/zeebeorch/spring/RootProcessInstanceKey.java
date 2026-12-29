package uz.osoncode.zeebeorch.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Fills a {@code Long} or text parameter of a {@link ZeebeOrchWorker} method with the key of the top-level process instance, or null when Camunda does not tell it. */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RootProcessInstanceKey {
}
