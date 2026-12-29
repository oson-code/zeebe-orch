package uz.osoncode.zeebeorch.orchestrator.feature.translation.controller;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.osoncode.zeebeorch.orchestrator.feature.translation.dto.LanguageView;
import uz.osoncode.zeebeorch.orchestrator.feature.translation.service.TranslationService;

/** Texts of the UI. Open to everyone, because the sign-in page needs them too. */
@RestController
@RequestMapping("/v1/translations")
@RequiredArgsConstructor
public class TranslationController {

    private static final CacheControl SHORTLY = CacheControl.maxAge(Duration.ofMinutes(5));

    private final TranslationService translations;

    @GetMapping
    public ResponseEntity<Map<String, String>> messages(@RequestParam String locale, @RequestParam(defaultValue = "dashboard") String namespace) {
        return ResponseEntity.ok().cacheControl(SHORTLY).body(translations.messages(locale, namespace));
    }

    @GetMapping("/languages")
    public ResponseEntity<List<LanguageView>> languages() {
        return ResponseEntity.ok().cacheControl(SHORTLY).body(translations.languages());
    }
}
