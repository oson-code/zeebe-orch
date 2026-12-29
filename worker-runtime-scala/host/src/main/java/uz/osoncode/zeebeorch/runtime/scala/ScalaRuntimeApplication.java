package uz.osoncode.zeebeorch.runtime.scala;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Import;
import uz.osoncode.zeebeorch.runtime.config.RuntimeConfig;

/** Runs workers written in Scala. */
@SpringBootApplication
@ConfigurationPropertiesScan
@Import(RuntimeConfig.class)
public class ScalaRuntimeApplication {

    public static void main(String[] args) {
        SpringApplication.run(ScalaRuntimeApplication.class, args);
    }
}
