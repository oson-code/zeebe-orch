package uz.osoncode.zeebeorch.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Fills a {@code long} or text parameter of a {@link ZeebeOrchWorker} method with the key of the process definition. */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface ProcessDefinitionKey {
}
