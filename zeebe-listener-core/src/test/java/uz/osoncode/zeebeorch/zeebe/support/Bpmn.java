package uz.osoncode.zeebeorch.zeebe.support;

import java.text.MessageFormat;

/** Small BPMN models as text. Every process gets a unique id, so tests can share one Camunda. */
public final class Bpmn {

    private Bpmn() {
    }

    /** Wraps elements into a deployable process. */
    public static String process(String id, String elements) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:zeebe="http://camunda.org/schema/zeebe/1.0" id="defs" targetNamespace="http://test">
                  <bpmn:error id="err" name="err" errorCode="BIZ"/>
                  <bpmn:process id="PROCESS" isExecutable="true">
                ELEMENTS
                  </bpmn:process>
                </bpmn:definitions>
                """.replace("PROCESS", id).replace("ELEMENTS", elements);
    }

    /** start, one service task with header region=eu and a boundary event for error BIZ, end. */
    public static String serviceTask(String id, String jobType, String extensions) {
        return process(id, """
                <bpmn:startEvent id="start"/><bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="task"/>
                <bpmn:serviceTask id="task"><bpmn:extensionElements>
                  <zeebe:taskDefinition type="TYPE" retries="3"/><zeebe:taskHeaders><zeebe:header key="region" value="eu"/></zeebe:taskHeaders>EXTENSIONS
                </bpmn:extensionElements></bpmn:serviceTask>
                <bpmn:sequenceFlow id="f2" sourceRef="task" targetRef="end"/><bpmn:endEvent id="end"/>
                <bpmn:boundaryEvent id="caught" attachedToRef="task"><bpmn:errorEventDefinition id="ed" errorRef="err"/></bpmn:boundaryEvent>
                <bpmn:sequenceFlow id="f3" sourceRef="caught" targetRef="end-error"/><bpmn:endEvent id="end-error"/>
                """.replace("TYPE", jobType).replace("EXTENSIONS", extensions));
    }

    /** start, one user task with a listener for each given event, end. */
    public static String userTask(String id, String jobType, String... events) {
        StringBuilder listeners = new StringBuilder();
        for (String event : events) {
            listeners.append(MessageFormat.format("<zeebe:taskListener eventType=\"{0}\" type=\"{1}\" retries=\"3\"/>", event, jobType));
        }
        return process(id, """
                <bpmn:startEvent id="start"/><bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="review"/>
                <bpmn:userTask id="review"><bpmn:extensionElements><zeebe:userTask/><zeebe:taskListeners>LISTENERS</zeebe:taskListeners></bpmn:extensionElements></bpmn:userTask>
                <bpmn:sequenceFlow id="f2" sourceRef="review" targetRef="end"/><bpmn:endEvent id="end"/>
                """.replace("LISTENERS", listeners));
    }

    /** start, an ad-hoc sub-process driven by jobs with one inner service task, end. */
    public static String adHoc(String id, String jobType, String innerType) {
        return process(id, """
                <bpmn:startEvent id="start"/><bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="agent"/>
                <bpmn:adHocSubProcess id="agent"><bpmn:extensionElements><zeebe:taskDefinition type="TYPE"/></bpmn:extensionElements>
                  <bpmn:serviceTask id="tool"><bpmn:extensionElements><zeebe:taskDefinition type="INNER"/></bpmn:extensionElements></bpmn:serviceTask>
                </bpmn:adHocSubProcess>
                <bpmn:sequenceFlow id="f2" sourceRef="agent" targetRef="end"/><bpmn:endEvent id="end"/>
                <bpmn:boundaryEvent id="caught" attachedToRef="agent"><bpmn:errorEventDefinition id="ed" errorRef="err"/></bpmn:boundaryEvent>
                <bpmn:sequenceFlow id="f3" sourceRef="caught" targetRef="end-error"/><bpmn:endEvent id="end-error"/>
                """.replace("TYPE", jobType).replace("INNER", innerType));
    }
}
