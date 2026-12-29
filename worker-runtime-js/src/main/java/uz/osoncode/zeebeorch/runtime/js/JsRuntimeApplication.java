package uz.osoncode.zeebeorch.runtime.js;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;
import uz.osoncode.zeebeorch.runtime.config.RuntimeConfig;

/** Runs workers written in JavaScript. */
@SpringBootApplication
@Import(RuntimeConfig.class)
public class JsRuntimeApplication {

    public static void main(String[] args) {
        SpringApplication.run(JsRuntimeApplication.class, args);
    }
}
