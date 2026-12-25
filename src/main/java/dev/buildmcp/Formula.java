package dev.buildmcp;

@FunctionalInterface
interface Formula {
    double eval(int x, int y, int z);

    static Formula parse(String expression) {
        if (expression == null || expression.isBlank() || expression.length() > 160) {
            throw new IllegalArgumentException("expression deve ter entre 1 e 160 caracteres.");
        }
        var parser = new Parser(expression);
        Formula result = parser.sum();
        if (parser.peek() != '\0' || parser.position != expression.length()) throw parser.error();
        return result;
    }

    final class Parser {
        private final String source;
        private int position;

        Parser(String source) { this.source = source; }

        char peek() {
            while (position < source.length() && Character.isWhitespace(source.charAt(position))) position++;
            return position == source.length() ? '\0' : source.charAt(position);
        }

        boolean take(char ch) {
            if (peek() != ch) return false;
            position++;
            return true;
        }

        IllegalArgumentException error() {
            return new IllegalArgumentException("Fórmula inválida no caractere " + (position + 1) + ".");
        }

        Formula sum() {
            Formula value = product();
            while (peek() == '+' || peek() == '-') {
                char op = source.charAt(position++);
                Formula left = value;
                Formula right = product();
                value = (x, y, z) -> op == '+' ? left.eval(x, y, z) + right.eval(x, y, z)
                    : left.eval(x, y, z) - right.eval(x, y, z);
            }
            return value;
        }

        Formula product() {
            Formula value = unary();
            while (peek() == '*' || peek() == '/' || peek() == '%') {
                char op = source.charAt(position++);
                Formula left = value;
                Formula right = unary();
                value = (x, y, z) -> {
                    double a = left.eval(x, y, z);
                    double b = right.eval(x, y, z);
                    return switch (op) {
                        case '*' -> a * b;
                        case '/' -> a / b;
                        default -> a % b;
                    };
                };
            }
            return value;
        }

        Formula unary() {
            if (take('-')) {
                Formula operand = unary();
                return (x, y, z) -> -operand.eval(x, y, z);
            }
            Formula base = atom();
            if (!take('^')) return base;
            Formula exponent = unary();
            return (x, y, z) -> Math.pow(base.eval(x, y, z), exponent.eval(x, y, z));
        }

        Formula atom() {
            if (take('(')) {
                Formula value = sum();
                if (!take(')')) throw error();
                return value;
            }
            char first = peek();
            int start = position;
            if (first == '.' || Character.isDigit(first)) {
                while (position < source.length()) {
                    char ch = source.charAt(position);
                    if (ch != '.' && !Character.isDigit(ch)) break;
                    position++;
                }
                try {
                    double number = Double.parseDouble(source.substring(start, position));
                    return (x, y, z) -> number;
                } catch (NumberFormatException ex) {
                    throw error();
                }
            }
            while (position < source.length() && Character.isLetter(source.charAt(position))) position++;
            String name = source.substring(start, position);
            return switch (name) {
                case "x" -> (x, y, z) -> x;
                case "y" -> (x, y, z) -> y;
                case "z" -> (x, y, z) -> z;
                case "pi" -> (x, y, z) -> Math.PI;
                default -> function(name);
            };
        }

        Formula function(String name) {
            if (!take('(')) throw error();
            Formula argument = sum();
            if (!take(')')) throw error();
            var operator = switch (name) {
                case "sin" -> (java.util.function.DoubleUnaryOperator) Math::sin;
                case "cos" -> (java.util.function.DoubleUnaryOperator) Math::cos;
                case "abs" -> (java.util.function.DoubleUnaryOperator) Math::abs;
                case "sqrt" -> (java.util.function.DoubleUnaryOperator) Math::sqrt;
                case "floor" -> (java.util.function.DoubleUnaryOperator) Math::floor;
                case "ceil" -> (java.util.function.DoubleUnaryOperator) Math::ceil;
                default -> throw error();
            };
            return (x, y, z) -> operator.applyAsDouble(argument.eval(x, y, z));
        }
    }
}
