package uz.osoncode.zeebeorch.e2e.conformance;

class PythonOnKafkaIT extends ClientConformance {

    PythonOnKafkaIT() {
        super("kafka", ContainerProgram.python());
    }
}
