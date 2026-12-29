package uz.osoncode.zeebeorch.orchestrator.feature.gateway.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class VariableFilterTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"filter\":{\"variables\":[{\"name\":\"card\",\"value\":{\"$like\":\"1*\"}}]}}",
            "{\"filter\":{\"$or\":[{\"state\":\"ACTIVE\"},{\"processInstanceVariables\":[]}]}}",
            "{\"filter\":{\"localVariables\":[]}}",
            "{\"filter\":{\"\\u0076ariables\":[]}}",
            "{\"filter\":{\"Variables\":[]}}",
            "{\"filter\":"})
    void shouldFindAFilter_thatGivesValuesAway(String body) {
        assertThat(VariableFilter.isUsed(body.getBytes(StandardCharsets.UTF_8))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "{\"filter\":{\"state\":\"variables\",\"processInstanceKey\":\"5\"}}"})
    void shouldLetOrdinarySearchesPass(String body) {
        assertThat(VariableFilter.isUsed(body.getBytes(StandardCharsets.UTF_8))).isFalse();
    }
}
