package uz.osoncode.zeebeorch.runtime.job;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class RedactorTest {

    private final Redactor redactor = new Redactor(Map.of("PASSWORD", "p@ss \"word\"", "TOKEN", "abc", "LONG_TOKEN", "abcdef", "EMPTY", ""));

    @Test
    void shouldHideTheValue_inAllItsUsualForms() {
        String text = "p@ss \"word\" | p@ss \\\"word\\\" | p%40ss+%22word%22 | p%40ss%20%22word%22 | cEBzcyAid29yZCI=";

        assertThat(redactor.clean(text)).doesNotContain("word").isEqualTo("***PASSWORD*** | ***PASSWORD*** | ***PASSWORD*** | ***PASSWORD*** | ***PASSWORD***");
    }

    @Test
    void shouldHideTheLongerValue_whenItContainsTheShorterOne() {
        assertThat(redactor.clean("abcdef and abc")).isEqualTo("***LONG_TOKEN*** and ***TOKEN***");
    }

    @Test
    void shouldKeepOtherTexts() {
        assertThat(redactor.clean("nothing here")).isEqualTo("nothing here");
        assertThat(redactor.clean(null)).isNull();
    }
}
