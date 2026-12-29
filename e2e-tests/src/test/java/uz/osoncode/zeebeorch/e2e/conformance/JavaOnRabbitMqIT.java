package uz.osoncode.zeebeorch.e2e.conformance;

class JavaOnRabbitMqIT extends ClientConformance {

    JavaOnRabbitMqIT() {
        super("rabbitmq", new JavaProgram());
    }
}
