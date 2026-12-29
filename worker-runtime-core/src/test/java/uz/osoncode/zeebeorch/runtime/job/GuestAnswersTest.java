package uz.osoncode.zeebeorch.runtime.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import uz.osoncode.zeebeorch.client.OutcomeUnknownException;

class GuestAnswersTest {

    private final GuestAnswers answers = new GuestAnswers(JsonMapper.shared());
    private final Redactor redactor = new Redactor(Map.of("PIN", "4711"));

    @Test
    void shouldReadTheAnswer_whenItIsWellFormed() {
        assertThat(answers.read("{\"type\":\"complete\",\"completion\":{\"variables\":{\"a\":1}}}", redactor)).isNotNull();
        assertThat(answers.read("{\"type\":\"fail\",\"failure\":{\"errorMessage\":\"no\"}}", redactor)).isNotNull();
    }

    /** The code has done its work by then, so failing the job could repeat the work. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "{\"type\":\"other\"} | not an answer",
            "[] | not an answer",
            "{\"type\":\"complete\",\"completion\":{\"variables\":[1]}} | wrong form",
            "{\"type\": | wrong form",
            "{\"type\":\"unknown\",\"message\":\"no answer from the bank\"} | no answer from the bank"})
    void shouldLeaveTheOutcomeOpen_whenTheAnswerMakesNoSense(String answer, String expected) {
        assertThatThrownBy(() -> answers.read(answer, redactor)).isInstanceOf(OutcomeUnknownException.class).hasMessageContaining(expected);
    }

    @Test
    void shouldHideSecrets_whenTheReasonIsShown() {
        assertThatThrownBy(() -> answers.read("{\"type\":\"unknown\",\"message\":\"sent 4711\"}", redactor)).hasMessage("sent ***PIN***");
    }
}
