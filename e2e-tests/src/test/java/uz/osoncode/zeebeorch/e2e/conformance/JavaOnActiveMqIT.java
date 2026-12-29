package uz.osoncode.zeebeorch.e2e.conformance;

class JavaOnActiveMqIT extends ClientConformance {

    JavaOnActiveMqIT() {
        super("activemq", new JavaProgram());
    }
}
