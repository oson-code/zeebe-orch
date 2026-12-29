package uz.osoncode.zeebeorch.e2e.conformance;

class PythonOnRabbitMqIT extends ClientConformance {

    PythonOnRabbitMqIT() {
        super("rabbitmq", ContainerProgram.python());
    }
}
