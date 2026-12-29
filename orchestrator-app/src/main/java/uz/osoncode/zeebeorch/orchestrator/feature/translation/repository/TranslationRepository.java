package uz.osoncode.zeebeorch.orchestrator.feature.translation.repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.osoncode.zeebeorch.orchestrator.feature.translation.dto.LanguageView;

@Repository
@RequiredArgsConstructor
public class TranslationRepository {

    private final JdbcClient jdbc;

    public List<LanguageView> findLanguages() {
        return jdbc.sql("SELECT code, native_name FROM language ORDER BY sort_order").query((row, n) -> new LanguageView(row.getString(1), row.getString(2))).list();
    }

    /** @return texts by key; empty for an unknown language. */
    public Map<String, String> findMessages(String language, String namespace) {
        Map<String, String> messages = new LinkedHashMap<>();
        jdbc.sql("SELECT message_key, value FROM message_translation WHERE language_code = ? AND namespace = ? ORDER BY message_key").params(language, namespace)
                .query(row -> {
                    messages.put(row.getString(1), row.getString(2));
                });
        return messages;
    }
}
