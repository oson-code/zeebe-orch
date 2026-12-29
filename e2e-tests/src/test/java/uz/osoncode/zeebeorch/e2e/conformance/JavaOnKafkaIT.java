package uz.osoncode.zeebeorch.e2e.conformance;

class JavaOnKafkaIT extends ClientConformance {

    JavaOnKafkaIT() {
        super("kafka", new JavaProgram());
    }
}
