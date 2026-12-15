package ds.cooltool.metrics

/** Small arithmetic grammar, not a general-purpose expression interpreter. */
class CustomFormula private constructor(private val root: Node) {
    fun evaluate(x: Double): Double {
        need(x.isFinite()) { ProblemKind.NonFiniteInput() }
        return root.evaluate(x)
    }

    private sealed interface Node {
        fun evaluate(x: Double): Double
        data class Constant(val value: Double) : Node { override fun evaluate(x: Double) = value }
        data object Input : Node { override fun evaluate(x: Double) = x }
        data class Negate(val child: Node) : Node { override fun evaluate(x: Double) = -child.evaluate(x) }
        data class Binary(val op: Char, val left: Node, val right: Node) : Node {
            override fun evaluate(x: Double): Double {
                val a = left.evaluate(x); val b = right.evaluate(x)
                need(op != '/' || b != 0.0) { ProblemKind.DivisionByZero() }
                val result = when (op) { '+' -> a + b; '-' -> a - b; '*' -> a * b; else -> a / b }
                need(result.isFinite()) { ProblemKind.ArithmeticOverflow() }
                need(!(op in "*/" && a != 0.0 && b != 0.0 && result == 0.0)) { ProblemKind.ArithmeticUnderflow() }
                return result
            }
        }
    }

    private class Parser(val text: String) {
        var position = 0
        var tokens = 0
        fun space() { while (position < text.length && text[position] in " \t\r\n") position++ }
        fun peek(): Char? { space(); return text.getOrNull(position) }
        fun take(): Char { need(++tokens <= 128) { ProblemKind.FormulaTooLong(128) }; return text[position++] }
        fun expression(depth: Int = 0): Node {
            var node = term(depth)
            while (peek() == '+' || peek() == '-') node = Node.Binary(take(), node, term(depth))
            return node
        }
        fun term(depth: Int): Node {
            var node = unary(depth)
            while (peek() == '*' || peek() == '/') node = Node.Binary(take(), node, unary(depth))
            return node
        }
        fun unary(depth: Int): Node {
            need(depth < 32) { ProblemKind.FormulaTooDeep(32) }
            return when (peek()) {
                '-' -> { take(); Node.Negate(unary(depth + 1)) }
                '(' -> {
                    take()
                    val inner = expression(depth + 1)
                    need(peek() == ')') { ProblemKind.MissingParenthesis() }; take(); inner
                }
                'x' -> { take(); Node.Input }
                else -> {
                    space()
                    val start = position
                    while (position < text.length && (text[position] in '0'..'9' || text[position] == '.')) position++
                    need(++tokens <= 128) { ProblemKind.FormulaTooLong(128) }
                    Node.Constant(number(text.substring(start, position)))
                }
            }
        }
    }

    companion object {
        private val decimal = Regex("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)")
        fun number(text: String): Double {
            need(text.length in 1..64 && decimal.matches(text)) { ProblemKind.NotADecimal() }
            val value = text.toDouble()
            need(value.isFinite()) { ProblemKind.NonFiniteDecimal() }
            need(value != 0.0 || text.none { it in '1'..'9' }) { ProblemKind.DecimalUnderflow() }
            return value
        }
        fun compile(text: String): CustomFormula {
            need(text.length <= 256) { ProblemKind.UpToCharacters(256) }
            val parser = Parser(text.ifBlank { "x" })
            val root = parser.expression()
            need(parser.peek() == null) { ProblemKind.UnexpectedFormulaToken() }
            return CustomFormula(root)
        }
    }
}
