package uz.osoncode.zeebeorch.e2e.conformance;

import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** Tests a client that is not part of this project: give its image and a broker as {@code conformance.image} and {@code conformance.broker}. */
@EnabledIfSystemProperty(named = "conformance.image", matches = ".+")
class OtherClientIT extends ClientConformance {

    OtherClientIT() {
        super(System.getProperty("conformance.broker", "redis"), ContainerProgram.ofImage(System.getProperty("conformance.image")));
    }
}
