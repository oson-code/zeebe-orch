package uz.osoncode.zeebeorch.e2e.conformance;

class PythonOnRedisIT extends ClientConformance {

    PythonOnRedisIT() {
        super("redis", ContainerProgram.python());
    }
}
