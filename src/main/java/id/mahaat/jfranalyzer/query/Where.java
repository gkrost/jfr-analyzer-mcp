package id.mahaat.jfranalyzer.query;

import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.openjdk.jmc.common.item.IItem;
import org.openjdk.jmc.common.unit.IQuantity;
import org.openjdk.jmc.common.unit.UnitLookup;

/**
 * The {@code where} argument: a filter on the fields of an event, for example
 * {@code duration>100ms and reader=false}, {@code host~"graph\\..*" or bytesRead>=4KB}, {@code not (eventThread=main)}.
 *
 * <pre>
 *   expr       := term (("or") term)*       and binds tighter than or, not tighter than and, parentheses group
 *   comparison := field op value            op is = != &gt; &gt;= &lt; &lt;= or ~ (regular expression, found anywhere in the text)
 *              |  field in events(type [, expr])
 *   value      := "text" | 'text' | number[unit] | true | false | bareword
 * </pre>
 *
 * A time span is compared in milliseconds: a bare number is milliseconds, and ns, us, ms, s, m and h are understood.
 * A size is compared in bytes: B, KB, MB, GB (1024-based) are understood. Any other number takes no unit.
 * An event without the field never matches, except for {@code !=}.
 *
 * <p>{@code field in events(type, expr)} is a semi-join: it keeps the events whose value of {@code field} also occurs as
 * the same field in the events of {@code type} that match {@code expr} (the whole recording, not the time window).
 * Threads are compared by their thread id, not by name: a name is a label of a chunk and a pool reuses it.
 */
final class Where {

    /** What the service knows about one field of one event type. */
    record Access(String name, Function<IItem, Object> read) {
    }

    /** What a join needs from the service: the keys of another event type, and how to key a value. */
    interface Joins {
        /** The keys of {@code field} in the events of {@code type} matching {@code condition} (null: all); cached by token. */
        Set<String> keys(Object token, String type, Where condition, String field);

        String key(Object value);
    }

    private record Context(Function<String, Access> resolve, Function<Object, String> text, Joins joins) {
    }

    private final Node root;

    private Where(Node root) {
        this.root = root;
    }

    static Where parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Parser parser = new Parser(text);
        Node node = parser.parseOr();
        parser.expectEnd();
        return new Where(node);
    }

    /** Compiles the filter for one event type; {@code resolve} returns null for a field the type does not have. */
    Predicate<IItem> bind(Function<String, Access> resolve, Function<Object, String> text, Joins joins) {
        return root.bind(new Context(resolve, text, joins));
    }

    // ---- syntax tree

    private interface Node {
        Predicate<IItem> bind(Context context);
    }

    private record Or(Node left, Node right) implements Node {
        public Predicate<IItem> bind(Context context) {
            return left.bind(context).or(right.bind(context));
        }
    }

    private record And(Node left, Node right) implements Node {
        public Predicate<IItem> bind(Context context) {
            return left.bind(context).and(right.bind(context));
        }
    }

    private record Not(Node inner) implements Node {
        public Predicate<IItem> bind(Context context) {
            return inner.bind(context).negate();
        }
    }

    /** field in events(type, condition) */
    private record InEvents(String field, String type, Node condition) implements Node {
        public Predicate<IItem> bind(Context context) {
            Access access = context.resolve().apply(field);
            if (access == null) {
                throw new JfrQueryService.QueryException("Unknown field in where: " + field);
            }
            if (context.joins() == null) {
                throw new JfrQueryService.QueryException("in events(...) is not available here");
            }
            Set<String> keys = context.joins().keys(this, type, condition == null ? null : new Where(condition), field);
            return item -> {
                Object value = access.read().apply(item);
                return value != null && keys.contains(context.joins().key(value));
            };
        }
    }

    private record Literal(String raw, boolean quoted, Double number, String unit) {
        boolean isNumber() {
            return !quoted && number != null;
        }
    }

    private record Comparison(String field, String op, Literal literal) implements Node {
        public Predicate<IItem> bind(Context context) {
            Access access = context.resolve().apply(field);
            if (access == null) {
                throw new JfrQueryService.QueryException("Unknown field in where: " + field);
            }
            Pattern regex = null;
            if (op.equals("~")) {
                try {
                    regex = Pattern.compile(literal.raw());
                } catch (PatternSyntaxException exception) {
                    throw new JfrQueryService.QueryException("Bad regular expression in where: " + literal.raw());
                }
            }
            final Pattern pattern = regex;
            return item -> evaluate(access.read().apply(item), context.text(), pattern);
        }

        private boolean evaluate(Object value, Function<Object, String> text, Pattern pattern) {
            if (value == null) {
                return op.equals("!=");
            }
            if (op.equals("~")) {
                String rendered = text.apply(value);
                return rendered != null && pattern.matcher(rendered).find();
            }
            if (value instanceof Boolean flag) {
                return compareBoolean(flag.booleanValue());
            }
            Double number = numeric(value);
            if (number != null) {
                return compare(Double.compare(number.doubleValue(), literalNumber(value)));
            }
            String rendered = text.apply(value);
            if (rendered == null) {
                return op.equals("!=");
            }
            if (!op.equals("=") && !op.equals("==") && !op.equals("!=")) {
                throw new JfrQueryService.QueryException("Field " + field + " is text: use =, != or ~, not " + op);
            }
            boolean same = rendered.equals(literal.raw());
            return op.equals("!=") != same;
        }

        private boolean compareBoolean(boolean actual) {
            String raw = literal.raw().toLowerCase(Locale.ROOT);
            if (literal.quoted() || !(raw.equals("true") || raw.equals("false"))) {
                throw new JfrQueryService.QueryException("Field " + field + " is true or false: compare it with true or false");
            }
            if (!op.equals("=") && !op.equals("==") && !op.equals("!=")) {
                throw new JfrQueryService.QueryException("Field " + field + " is true or false: use = or !=, not " + op);
            }
            return op.equals("!=") != (actual == Boolean.parseBoolean(raw));
        }

        /** The value as a number in the unit the filter speaks: ms for a time span, bytes for a size, else as it is. */
        private static Double numeric(Object value) {
            if (value instanceof IQuantity quantity) {
                if (Units.isTimeSpan(quantity)) {
                    return Double.valueOf(quantity.doubleValueIn(UnitLookup.MILLISECOND));
                }
                if (Units.isMemory(quantity)) {
                    return Double.valueOf(quantity.doubleValueIn(UnitLookup.BYTE));
                }
                return Double.valueOf(quantity.doubleValue());
            }
            if (value instanceof Number number) {
                return Double.valueOf(number.doubleValue());
            }
            return null;
        }

        private double literalNumber(Object value) {
            if (!literal.isNumber()) {
                throw new JfrQueryService.QueryException("Field " + field + " is a number: compare it with a number, not \""
                        + literal.raw() + "\"");
            }
            String unit = literal.unit();
            boolean time = value instanceof IQuantity quantity && Units.isTimeSpan(quantity);
            boolean memory = value instanceof IQuantity quantity && Units.isMemory(quantity);
            if (time) {
                return literal.number().doubleValue() * Units.millisPerUnit(unit, field);
            }
            if (memory) {
                return literal.number().doubleValue() * Units.bytesPerUnit(unit, field);
            }
            if (unit != null && !unit.isEmpty()) {
                throw new JfrQueryService.QueryException("Field " + field + " has no unit; write the number without " + unit);
            }
            return literal.number().doubleValue();
        }

        private boolean compare(int order) {
            return switch (op) {
                case "=", "==" -> order == 0;
                case "!=" -> order != 0;
                case ">" -> order > 0;
                case ">=" -> order >= 0;
                case "<" -> order < 0;
                case "<=" -> order <= 0;
                default -> throw new JfrQueryService.QueryException("Unknown operator in where: " + op);
            };
        }
    }

    // ---- parser

    private static final class Parser {
        private final String text;
        private int position;

        Parser(String text) {
            this.text = text;
        }

        Node parseOr() {
            Node left = parseAnd();
            while (keyword("or")) {
                left = new Or(left, parseAnd());
            }
            return left;
        }

        private Node parseAnd() {
            Node left = parseNot();
            while (keyword("and")) {
                left = new And(left, parseNot());
            }
            return left;
        }

        private Node parseNot() {
            if (keyword("not")) {
                return new Not(parseNot());
            }
            skipSpace();
            if (peek() == '(') {
                position++;
                Node inner = parseOr();
                skipSpace();
                if (peek() != ')') {
                    throw error("a closing parenthesis");
                }
                position++;
                return inner;
            }
            return parseComparison();
        }

        private Node parseComparison() {
            skipSpace();
            int start = position;
            while (position < text.length() && (Character.isLetterOrDigit(text.charAt(position))
                    || text.charAt(position) == '_' || text.charAt(position) == '.')) {
                position++;
            }
            if (position == start) {
                throw error("a field name");
            }
            String field = text.substring(start, position);
            skipSpace();
            if (keyword("in")) {
                return parseInEvents(field);
            }
            String op = operator();
            skipSpace();
            return new Comparison(field, op, literal());
        }

        /** After "field in": events(type [, expr]) */
        private Node parseInEvents(String field) {
            skipSpace();
            if (!text.regionMatches(true, position, "events", 0, 6)) {
                throw error("events(type, condition) after in");
            }
            position += 6;
            skipSpace();
            if (peek() != '(') {
                throw error("an opening parenthesis after events");
            }
            position++;
            skipSpace();
            int start = position;
            while (position < text.length() && (Character.isLetterOrDigit(text.charAt(position))
                    || text.charAt(position) == '_' || text.charAt(position) == '.' || text.charAt(position) == '$')) {
                position++;
            }
            if (position == start) {
                throw error("an event type");
            }
            String type = text.substring(start, position);
            skipSpace();
            Node condition = null;
            if (peek() == ',') {
                position++;
                condition = parseOr();
                skipSpace();
            }
            if (peek() != ')') {
                throw error("a closing parenthesis after events(");
            }
            position++;
            return new InEvents(field, type, condition);
        }

        private String operator() {
            for (String candidate : new String[] {">=", "<=", "!=", "==", "=", ">", "<", "~"}) {
                if (text.startsWith(candidate, position)) {
                    position += candidate.length();
                    return candidate;
                }
            }
            throw error("an operator (= != > >= < <= ~) or in events(...)");
        }

        private Literal literal() {
            if (position >= text.length()) {
                throw error("a value");
            }
            char first = text.charAt(position);
            if (first == '"' || first == '\'') {
                int end = text.indexOf(first, position + 1);
                while (end > 0 && text.charAt(end - 1) == '\\') {
                    end = text.indexOf(first, end + 1);
                }
                if (end < 0) {
                    throw error("the closing quote");
                }
                String raw = text.substring(position + 1, end).replace("\\" + first, String.valueOf(first));
                position = end + 1;
                return new Literal(raw, true, null, null);
            }
            int start = position;
            while (position < text.length() && !Character.isWhitespace(text.charAt(position)) && text.charAt(position) != ')') {
                position++;
            }
            String raw = text.substring(start, position);
            if (raw.isEmpty()) {
                throw error("a value");
            }
            Matcher number = NUMBER.matcher(raw);
            if (number.matches()) {
                return new Literal(raw, false, Double.valueOf(number.group(1)), number.group(2));
            }
            return new Literal(raw, false, null, null);
        }

        private boolean keyword(String word) {
            skipSpace();
            int end = position + word.length();
            if (text.regionMatches(true, position, word, 0, word.length())
                    && (end == text.length() || Character.isWhitespace(text.charAt(end)) || text.charAt(end) == '(')) {
                position = end;
                return true;
            }
            return false;
        }

        void expectEnd() {
            skipSpace();
            if (position < text.length()) {
                throw error("and, or, or the end");
            }
        }

        private void skipSpace() {
            while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
                position++;
            }
        }

        private char peek() {
            return position < text.length() ? text.charAt(position) : '\0';
        }

        private JfrQueryService.QueryException error(String expected) {
            return new JfrQueryService.QueryException("Bad where at position " + position + ": expected " + expected + " in: " + text);
        }
    }

    private static final Pattern NUMBER = Pattern.compile("(-?\\d+(?:\\.\\d+)?)([A-Za-z\\u00b5]*)");

    /** Time-span and size units. */
    static final class Units {
        private Units() {
        }

        static boolean isTimeSpan(IQuantity quantity) {
            return quantity.getUnit() != null && UnitLookup.TIMESPAN.getIdentifier().equals(quantity.getUnit().getContentType().getIdentifier());
        }

        static boolean isMemory(IQuantity quantity) {
            return quantity.getUnit() != null && UnitLookup.MEMORY.getIdentifier().equals(quantity.getUnit().getContentType().getIdentifier());
        }

        static double millisPerUnit(String unit, String field) {
            if (unit == null || unit.isEmpty()) {
                return 1.0d;
            }
            return switch (unit) {
                case "ns" -> 1e-6d;
                case "us", "µs" -> 1e-3d;
                case "ms" -> 1.0d;
                case "s" -> 1_000.0d;
                case "m" -> 60_000.0d;
                case "h" -> 3_600_000.0d;
                default -> throw new JfrQueryService.QueryException(
                        "Field " + field + " is a time span: use ns, us, ms, s, m or h, not " + unit);
            };
        }

        static double bytesPerUnit(String unit, String field) {
            if (unit == null || unit.isEmpty()) {
                return 1.0d;
            }
            return switch (unit.toUpperCase(Locale.ROOT)) {
                case "B" -> 1.0d;
                case "KB", "KIB" -> 1024.0d;
                case "MB", "MIB" -> 1024.0d * 1024.0d;
                case "GB", "GIB" -> 1024.0d * 1024.0d * 1024.0d;
                default -> throw new JfrQueryService.QueryException(
                        "Field " + field + " is a size: use B, KB, MB or GB, not " + unit);
            };
        }
    }
}
