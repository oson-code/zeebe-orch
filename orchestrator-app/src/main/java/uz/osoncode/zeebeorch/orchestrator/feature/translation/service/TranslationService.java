package uz.osoncode.zeebeorch.orchestrator.feature.translation.service;

import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import uz.osoncode.zeebeorch.orchestrator.feature.translation.dto.LanguageView;
import uz.osoncode.zeebeorch.orchestrator.feature.translation.repository.TranslationRepository;

@Service
@RequiredArgsConstructor
public class TranslationService {

    private final TranslationRepository translations;

    public List<LanguageView> languages() {
        return translations.findLanguages();
    }

    public Map<String, String> messages(String language, String namespace) {
        return translations.findMessages(language, namespace);
    }
}
