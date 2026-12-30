package com.simplejavaagent.tools;

import java.math.BigDecimal;
import java.math.MathContext;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
class CalculatorTool {

    private static final int MAX_LENGTH = 500;

    @Tool(name = "calculate", description = "Calculate an arithmetic expression exactly. Use it for any calculation.")
    String calculate(@ToolParam(description = "Expression with numbers, + - * / and parentheses, "
            + "for example (12.5 + 3) * 4") String expression) {
        if (expression.length() > MAX_LENGTH) {
            return "Error: the expression is too long";
        }
        try {
            BigDecimal result = new Parser(expression).parse();
            return result.signum() == 0 ? "0" : result.stripTrailingZeros().toPlainString();
        } catch (ArithmeticException | IllegalArgumentException e) {
            return "Error: " + e.getMessage();
        }
    }

    /**
     * Recursive descent parser:
     * <pre>
     * sum     = product (('+' | '-') product)*
     * product = factor (('*' | '/') factor)*
     * factor  = ('+' | '-') factor | '(' sum ')' | number
     * </pre>
     */
    private static final class Parser {

        private final String text;
        private int position;

        Parser(String text) {
            this.text = text.replaceAll("\\s+", "");
        }

        BigDecimal parse() {
            BigDecimal value = sum();
            if (position < text.length()) {
                throw new IllegalArgumentException("unexpected '" + text.charAt(position) + "'");
            }
            return value;
        }

        private BigDecimal sum() {
            BigDecimal value = product();
            while (true) {
                if (accept('+')) {
                    value = value.add(product(), MathContext.DECIMAL128);
                } else if (accept('-')) {
                    value = value.subtract(product(), MathContext.DECIMAL128);
                } else {
                    return value;
                }
            }
        }

        private BigDecimal product() {
            BigDecimal value = factor();
            while (true) {
                if (accept('*')) {
                    value = value.multiply(factor(), MathContext.DECIMAL128);
                } else if (accept('/')) {
                    BigDecimal divisor = factor();
                    if (divisor.signum() == 0) {
                        throw new ArithmeticException("division by zero");
                    }
                    value = value.divide(divisor, MathContext.DECIMAL128);
                } else {
                    return value;
                }
            }
        }

        private BigDecimal factor() {
            if (accept('-')) {
                return factor().negate();
            }
            if (accept('+')) {
                return factor();
            }
            if (accept('(')) {
                BigDecimal value = sum();
                if (!accept(')')) {
                    throw new IllegalArgumentException("missing ')'");
                }
                return value;
            }
            return number();
        }

        private BigDecimal number() {
            int start = position;
            while (position < text.length() && (Character.isDigit(text.charAt(position)) || text.charAt(position) == '.')) {
                position++;
            }
            if (start == position) {
                throw new IllegalArgumentException(position < text.length()
                        ? "unexpected '" + text.charAt(position) + "'"
                        : "the expression is incomplete");
            }
            String number = text.substring(start, position);
            try {
                return new BigDecimal(number);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("invalid number '" + number + "'");
            }
        }

        private boolean accept(char expected) {
            if (position < text.length() && text.charAt(position) == expected) {
                position++;
                return true;
            }
            return false;
        }
    }
}
