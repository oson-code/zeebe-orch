package uz.osoncode.zeebeorch.spring;

import io.camunda.client.CamundaClient;
import io.camunda.client.api.response.DocumentMetadata;
import io.camunda.client.api.response.DocumentReferenceResponse;
import io.camunda.client.jobhandling.DocumentContext;
import io.camunda.client.jobhandling.result.ResultDocumentContext;
import java.lang.reflect.Field;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.util.ReflectionUtils;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;

/** Documents that a worker method returns in a map or as fields of an object. They are uploaded, and the variable gets their references. */
final class CamundaNewDocuments {

    private final Supplier<CamundaClient> camunda;
    private final Values values;

    CamundaNewDocuments(Supplier<CamundaClient> camunda, Values values) {
        this.camunda = camunda;
        this.values = values.with(new SimpleModule().addSerializer(DocumentContext.class, new References()));
    }

    /** @return the documents of a result. */
    static List<DocumentContext> in(Object result) {
        List<Object> parts = new ArrayList<>();
        if (result instanceof Map<?, ?> map) {
            parts.addAll(map.values());
        } else {
            ReflectionUtils.doWithFields(result.getClass(), field -> parts.add(read(field, result)), field -> DocumentContext.class.isAssignableFrom(field.getType()));
        }
        return parts.stream().filter(DocumentContext.class::isInstance).map(DocumentContext.class::cast).toList();
    }

    private static Object read(Field field, Object result) {
        ReflectionUtils.makeAccessible(field);
        return ReflectionUtils.getField(field, result);
    }

    /** @return the result as variables, with the documents uploaded. */
    Map<String, Object> variables(Object result) {
        in(result).stream().filter(ResultDocumentContext.class::isInstance).map(ResultDocumentContext.class::cast).forEach(this::upload);
        return values.properties(result);
    }

    private void upload(ResultDocumentContext documents) {
        if (!documents.processDocumentBuilders(camunda.get()).isSuccessful()) {
            throw new IllegalStateException(MessageFormat.format("these documents could not be uploaded: {0}", documents.getFailedDocumentBuilders().keySet()));
        }
    }

    /** Writes documents as the references that Camunda keeps in variables. */
    private static final class References extends StdSerializer<DocumentContext> {

        private References() {
            super(DocumentContext.class);
        }

        @Override
        public void serialize(DocumentContext documents, JsonGenerator json, SerializationContext context) {
            json.writePOJO(references(documents).stream().map(References::reference).toList());
        }

        private static List<DocumentReferenceResponse> references(DocumentContext documents) {
            return documents instanceof ResultDocumentContext uploaded ? uploaded.getResponse().getCreatedDocuments() : documents.getDocuments().stream().map(DocumentContext.DocumentEntry::getDocumentReference).toList();
        }

        private static Map<String, Object> reference(DocumentReferenceResponse document) {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("camunda.document.type", document.getDocumentType());
            fields.put("documentId", document.getDocumentId());
            fields.put("storeId", document.getStoreId());
            fields.put("contentHash", document.getContentHash());
            fields.put("metadata", metadata(document.getMetadata()));
            return fields;
        }

        private static Map<String, Object> metadata(DocumentMetadata metadata) {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("fileName", metadata.getFileName());
            fields.put("contentType", metadata.getContentType());
            fields.put("size", metadata.getSize());
            fields.put("expiresAt", metadata.getExpiresAt() == null ? null : metadata.getExpiresAt().toString());
            fields.put("processDefinitionId", metadata.getProcessDefinitionId());
            fields.put("processInstanceKey", metadata.getProcessInstanceKey() == null ? null : metadata.getProcessInstanceKey().toString());
            fields.put("customProperties", metadata.getCustomProperties());
            return fields;
        }
    }
}
