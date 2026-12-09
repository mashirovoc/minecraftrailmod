package msr3.railmod.signal;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A condition of a signal block, such as <code>cross.passes &lt; 30 or (a.occupied and not b.departs &lt; 10)</code>.
 * Values are numbers; true is 1 and false 0. A reading is written <code>name.attribute</code>.
 */
public final class Expr {
	/** Where readings come from. NaN means the name or attribute is not known. */
	public interface Env {
		double value(String name, String attribute);
	}

	public static final class ParseException extends Exception {
		public ParseException(String message, int position) {
			super(message + " (" + (position + 1) + ")");
		}
	}

	private interface Node {
		double eval(Env env);
	}

	private enum Kind {
		NUMBER, NAME, DOT, OP, OPEN, CLOSE, END
	}

	private record Token(Kind kind, String text, int at) {
	}

	private final Node root;
	private final Set<String> names = new LinkedHashSet<>();

	private Expr(Node root) {
		this.root = root;
	}

	/** Names the expression reads from, in order of appearance. */
	public Set<String> names() {
		return names;
	}

	public double eval(Env env) {
		return root.eval(env);
	}

	public boolean test(Env env) {
		double value = eval(env);
		return !Double.isNaN(value) && value != 0;
	}

	public static Expr parse(String text) throws ParseException {
		if (text.length() > 300) {
			throw new ParseException("too long", 0);
		}
		Parser parser = new Parser(tokens(text));
		Node node = parser.or();
		if (parser.peek().kind() != Kind.END) {
			throw new ParseException("unexpected " + parser.peek().text(), parser.peek().at());
		}
		Expr expr = new Expr(node);
		expr.names.addAll(parser.names);
		return expr;
	}

	private static List<Token> tokens(String text) throws ParseException {
		List<Token> tokens = new ArrayList<>();
		int i = 0;
		while (i < text.length()) {
			char c = text.charAt(i);
			if (Character.isWhitespace(c) || c == '　') {
				i++;
			} else if (Character.isDigit(c)) {
				int start = i;
				while (i < text.length() && (Character.isDigit(text.charAt(i)) || text.charAt(i) == '.'
						&& i + 1 < text.length() && Character.isDigit(text.charAt(i + 1)))) {
					i++;
				}
				tokens.add(new Token(Kind.NUMBER, text.substring(start, i), start));
			} else if (Character.isLetter(c) || c == '_') {
				int start = i;
				while (i < text.length() && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '_')) {
					i++;
				}
				String word = text.substring(start, i);
				boolean operator = word.equals("and") || word.equals("or") || word.equals("not");
				tokens.add(new Token(operator ? Kind.OP : Kind.NAME, word, start));
			} else if (c == '.') {
				tokens.add(new Token(Kind.DOT, ".", i++));
			} else if (c == '(' || c == '（') {
				tokens.add(new Token(Kind.OPEN, "(", i++));
			} else if (c == ')' || c == '）') {
				tokens.add(new Token(Kind.CLOSE, ")", i++));
			} else {
				String two = i + 1 < text.length() ? text.substring(i, i + 2) : "";
				if (two.equals("<=") || two.equals(">=") || two.equals("==") || two.equals("!=")
						|| two.equals("&&") || two.equals("||")) {
					tokens.add(new Token(Kind.OP, two.equals("&&") ? "and" : two.equals("||") ? "or" : two, i));
					i += 2;
				} else if (c == '<' || c == '>' || c == '!') {
					tokens.add(new Token(Kind.OP, c == '!' ? "not" : String.valueOf(c), i++));
				} else {
					throw new ParseException("cannot read '" + c + "'", i);
				}
			}
		}
		tokens.add(new Token(Kind.END, "end", text.length()));
		return tokens;
	}

	private static final class Parser {
		private final List<Token> tokens;
		private int at;
		private int depth;
		final Set<String> names = new LinkedHashSet<>();

		Parser(List<Token> tokens) {
			this.tokens = tokens;
		}

		Token peek() {
			return tokens.get(at);
		}

		private boolean op(String text) {
			if (peek().kind() == Kind.OP && peek().text().equals(text)) {
				at++;
				return true;
			}
			return false;
		}

		Node or() throws ParseException {
			Node left = and();
			while (op("or")) {
				Node a = left;
				Node b = and();
				left = env -> truth(a.eval(env)) || truth(b.eval(env)) ? 1 : 0;
			}
			return left;
		}

		private Node and() throws ParseException {
			Node left = not();
			while (op("and")) {
				Node a = left;
				Node b = not();
				left = env -> truth(a.eval(env)) && truth(b.eval(env)) ? 1 : 0;
			}
			return left;
		}

		private Node not() throws ParseException {
			if (op("not")) {
				if (++depth > 30) {
					throw new ParseException("too deep", peek().at());
				}
				Node inner = not();
				depth--;
				return env -> truth(inner.eval(env)) ? 0 : 1;
			}
			return comparison();
		}

		private Node comparison() throws ParseException {
			Node left = term();
			Token t = peek();
			if (t.kind() == Kind.OP && List.of("<", "<=", ">", ">=", "==", "!=").contains(t.text())) {
				at++;
				Node right = term();
				String operator = t.text();
				return env -> {
					double a = left.eval(env);
					double b = right.eval(env);
					if (Double.isNaN(a) || Double.isNaN(b)) {
						return 0;
					}
					return switch (operator) {
						case "<" -> a < b;
						case "<=" -> a <= b;
						case ">" -> a > b;
						case ">=" -> a >= b;
						case "==" -> a == b;
						default -> a != b;
					} ? 1 : 0;
				};
			}
			return left;
		}

		private Node term() throws ParseException {
			Token t = peek();
			switch (t.kind()) {
				case NUMBER -> {
					at++;
					double value = Double.parseDouble(t.text());
					return env -> value;
				}
				case OPEN -> {
					at++;
					if (++depth > 30) {
						throw new ParseException("too deep", t.at());
					}
					Node inner = or();
					depth--;
					if (peek().kind() != Kind.CLOSE) {
						throw new ParseException("')' is missing", peek().at());
					}
					at++;
					return inner;
				}
				case NAME -> {
					at++;
					if (t.text().equals("true") || t.text().equals("false")) {
						double value = t.text().equals("true") ? 1 : 0;
						return env -> value;
					}
					if (peek().kind() != Kind.DOT) {
						throw new ParseException("write " + t.text() + ".occupied, .departs, .passes or .aspect", t.at());
					}
					at++;
					Token attribute = peek();
					if (attribute.kind() != Kind.NAME) {
						throw new ParseException("a name after '.'", attribute.at());
					}
					at++;
					names.add(t.text());
					String name = t.text();
					String attr = attribute.text();
					return env -> env.value(name, attr);
				}
				default -> throw new ParseException("unexpected " + t.text(), t.at());
			}
		}

		private static boolean truth(double value) {
			return !Double.isNaN(value) && value != 0;
		}
	}
}
