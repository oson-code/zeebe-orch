package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.response.DocumentLinkResponse;
import io.camunda.client.api.response.DocumentReferenceResponse;
import io.camunda.client.jobhandling.DocumentContext;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import uz.osoncode.zeebeorch.client.CamundaApi;
import uz.osoncode.zeebeorch.client.Job;

/** Documents of a job. Their content comes from Camunda through the orchestrator, and only when it is asked for. */
final class CamundaDocuments implements DocumentContext {

    private final List<DocumentEntry> documents;

    private CamundaDocuments(List<DocumentEntry> documents) {
        this.documents = documents;
    }

    static CamundaDocuments of(Job job, List<DocumentReferenceResponse> references) {
        return new CamundaDocuments(references.stream().<DocumentEntry>map(reference -> new Entry(reference, job.camunda())).toList());
    }

    @Override
    public List<DocumentEntry> getDocuments() {
        return documents;
    }

    private record Link(String url, OffsetDateTime expiresAt) implements DocumentLinkResponse {

        @Override
        public String getUrl() {
            return url;
        }

        @Override
        public OffsetDateTime getExpiresAt() {
            return expiresAt;
        }
    }

    private record Entry(DocumentReferenceResponse reference, CamundaApi camunda) implements DocumentEntry {

        @Override
        public DocumentReferenceResponse getDocumentReference() {
            return reference;
        }

        @Override
        public InputStream getDocumentInputStream() {
            byte[] content = camunda.get(path(""), byte[].class);
            return new ByteArrayInputStream(content == null ? new byte[0] : content);
        }

        @Override
        public DocumentLinkResponse getDocumentLink() {
            return camunda.command(UUID.randomUUID().toString(), "POST", path("/links"), Map.of(), Link.class);
        }

        private String path(String part) {
            String hash = reference.getContentHash() == null ? "" : MessageFormat.format("&contentHash={0}", encoded(reference.getContentHash()));
            return MessageFormat.format("/documents/{0}{1}?storeId={2}{3}", encoded(reference.getDocumentId()), part, encoded(reference.getStoreId()), hash);
        }

        private static String encoded(String text) {
            return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
        }
    }
}
