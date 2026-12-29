package uz.osoncode.zeebeorch.e2e.conformance;

class PythonOnActiveMqIT extends ClientConformance {

    PythonOnActiveMqIT() {
        super("activemq", ContainerProgram.python());
    }
}
