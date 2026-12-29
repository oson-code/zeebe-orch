package uz.osoncode.zeebeorch.e2e.conformance;

class JavaOnRedisIT extends ClientConformance {

    JavaOnRedisIT() {
        super("redis", new JavaProgram());
    }
}
