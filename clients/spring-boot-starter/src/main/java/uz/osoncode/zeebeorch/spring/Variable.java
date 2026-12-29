package uz.osoncode.zeebeorch.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.core.annotation.AliasFor;

/** Fills a parameter of a {@link ZeebeOrchWorker} method with a process variable, converted to the type of the parameter. */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Variable {

    /** @return the name of the variable; the name of the parameter unless set. */
    @AliasFor("name")
    String value() default "";

    /** @return the same as {@link #value()}. */
    @AliasFor("value")
    String name() default "";

    /** @return whether the variable may be missing or null. If not, the job fails before the method runs. */
    boolean optional() default true;
}
