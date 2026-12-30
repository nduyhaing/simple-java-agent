package com.simplejavaagent.tools;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CalculatorToolTest {

    private final CalculatorTool calculator = new CalculatorTool();

    @ParameterizedTest
    @CsvSource({
            "1 + 2 * 3, 7",
            "(1 + 2) * 3, 9",
            "10 - 4 - 3, 3",
            "100 / 8 / 2, 6.25",
            "-(2 + 3) * -2, 10",
            "0.1 + 0.2, 0.3",
            "1000 * 1000, 1000000",
            "5 - 5, 0",
    })
    void calculates(String expression, String expected) {
        assertThat(calculator.calculate(expression)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "1 / 0, Error: division by zero",
            "2 +, Error: the expression is incomplete",
            "(2 + 3, Error: missing ')'",
            "2 $ 3, Error: unexpected '$'",
            "1.2.3, Error: invalid number '1.2.3'",
    })
    void explainsErrors(String expression, String expected) {
        assertThat(calculator.calculate(expression)).isEqualTo(expected);
    }

    @Test
    void refusesLongExpressions() {
        assertThat(calculator.calculate("(".repeat(501))).startsWith("Error");
    }
}
