package io.casehub.ras.drools.experiment1015;

import io.casehub.ras.drools.experiment1015.Tree.*;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * THROWAWAY experiment (issue 1015). Line-based outline parser + crude regex clause
 * recogniser + reference resolution. Not thread-safe; one instance per parse.
 */
public final class OutlineParser {

    public static final class Rejection extends RuntimeException {
        public Rejection(String message) { super(message); }
    }

    private enum Kind { ALL, ANY, NONE }

    private record Line(int no, int indent, boolean dash, String text) {}

    private record Binding(String var, String type, int line) {}

    /** Lexical scope: all-of shares its parent's scope; each any-of / none-of item gets a child scope. */
    private static final class Scope {
        final Scope parent;
        final List<Binding> bindings = new ArrayList<>();
        Scope(Scope parent) { this.parent = parent; }

        List<Binding> visible(String type) {
            List<Binding> out = new ArrayList<>();
            for (Scope s = this; s != null; s = s.parent) {
                for (Binding b : s.bindings) if (b.type().equals(type)) out.add(b);
            }
            return out;
        }
    }

    // ---- crude schema (would come from a real domain schema) ---------------

    private static final Map<String, String> NOUN_TYPE = Map.of(
            "customer", "Customer", "invoice", "Invoice", "payment", "Payment");
    private static final Map<String, String> MONEY_PROP = Map.of("Invoice", "total", "Payment", "amount");
    private static final Map<String, String> TIME_PROP = Map.of("Payment", "date");
    private static final Map<String, Op> OPS = Map.of(
            "over", Op.GT, "under", Op.LT, "at least", Op.GE, "at most", Op.LE, "exactly", Op.EQ);

    private static final String OP_RX = "(over|under|at least|at most|exactly)";
    private static final String MONEY_RX = "\\$([0-9][0-9,]*(?:\\.[0-9]+)?)";

    // "the customer has had no payment in 90 days"
    private static final Pattern HAS_HAD = Pattern.compile(
            "^the (\\w+) has had (no|a|an) (\\w+) in (\\d+) days$");
    // "a customer has an overdue invoice" / "the customer has a payment over $5,000"
    private static final Pattern HAS = Pattern.compile(
            "^(a|an|the) (\\w+) has (a|an) (?:(overdue|pending|paid) )?(\\w+)(?: " + OP_RX + " " + MONEY_RX + ")?$");
    // "the invoice total is over $10,000"
    private static final Pattern PROP_IS = Pattern.compile(
            "^the (\\w+) (\\w+) is " + OP_RX + " " + MONEY_RX + "$");
    // "the invoice is overdue"
    private static final Pattern IS_STATUS = Pattern.compile("^the (\\w+) is (overdue|pending|paid)$");
    // "escalate the customer to collections" / "notify the customer about the invoice"
    private static final Pattern ACTION = Pattern.compile(
            "^(escalate|flag|notify) the (\\w+) (?:to|for|about) (?:the (\\w+)|([\\w ]+))$");

    private final List<Line> lines = new ArrayList<>();
    private final Map<String, Integer> varCounters = new HashMap<>();
    private final List<Binding> everIntroduced = new ArrayList<>();
    private int pos;

    private OutlineParser(String outline) {
        String[] raw = outline.split("\n", -1);
        for (int i = 0; i < raw.length; i++) {
            String l = raw[i];
            if (l.isBlank()) continue;
            if (l.contains("\t")) throw new Rejection("line " + (i + 1) + ": tab characters are not allowed");
            int indent = 0;
            while (l.charAt(indent) == ' ') indent++;
            String rest = l.substring(indent).stripTrailing();
            boolean dash = rest.startsWith("- ");
            lines.add(new Line(i + 1, indent, dash, dash ? rest.substring(2).strip() : rest));
        }
    }

    public static Rule parse(String ruleName, String outline) {
        return new OutlineParser(outline).parseRule(ruleName);
    }

    private Rule parseRule(String name) {
        if (lines.isEmpty()) throw new Rejection("empty outline");
        Line head = lines.get(0);
        if (head.dash() || head.indent() != 0 || !head.text().equals("When all of the following hold:")) {
            throw new Rejection("line " + head.no() + ": expected 'When all of the following hold:'");
        }
        pos = 1;
        Scope top = new Scope(null);
        if (pos >= lines.size() || !lines.get(pos).dash()) {
            throw new Rejection("line " + head.no() + ": group has no items");
        }
        List<Cond> conds = parseItems(lines.get(pos).indent(), top, Kind.ALL);
        if (pos >= lines.size()) throw new Rejection("missing 'then:' section");
        Line then = lines.get(pos);
        if (then.dash() || then.indent() != 0 || !then.text().equals("then:")) {
            throw new Rejection("line " + then.no() + ": expected 'then:' but found '" + then.text() + "'");
        }
        pos++;
        List<Action> actions = new ArrayList<>();
        int actionIndent = -1;
        while (pos < lines.size()) {
            Line l = lines.get(pos++);
            if (!l.dash()) throw new Rejection("line " + l.no() + ": expected '- <action>'");
            if (actionIndent < 0) actionIndent = l.indent();
            if (l.indent() != actionIndent) throw new Rejection("line " + l.no() + ": unexpected indentation");
            actions.add(action(l, top));
        }
        if (actions.isEmpty()) throw new Rejection("line " + then.no() + ": 'then:' has no actions");
        return new Rule(name, new All(List.copyOf(conds)), List.copyOf(actions));
    }

    private List<Cond> parseItems(int indent, Scope scope, Kind kind) {
        List<Cond> out = new ArrayList<>();
        while (pos < lines.size()) {
            Line l = lines.get(pos);
            if (!l.dash() || l.indent() < indent) break;
            if (l.indent() > indent) throw new Rejection("line " + l.no() + ": unexpected indentation");
            pos++;
            Scope itemScope = kind == Kind.ALL ? scope : new Scope(scope);
            Kind group = switch (l.text()) {
                case "all of:" -> Kind.ALL;
                case "any of:" -> Kind.ANY;
                case "none of:" -> Kind.NONE;
                default -> null;
            };
            if (group != null) {
                if (pos >= lines.size() || !lines.get(pos).dash() || lines.get(pos).indent() <= indent) {
                    throw new Rejection("line " + l.no() + ": group '" + l.text() + "' has no items");
                }
                List<Cond> kids = List.copyOf(parseItems(lines.get(pos).indent(), itemScope, group));
                out.add(switch (group) {
                    case ALL -> new All(kids);
                    case ANY -> new Any(kids);
                    case NONE -> new None(kids);
                });
            } else {
                if (l.text().endsWith(":")) throw new Rejection("line " + l.no() + ": unknown keyword '" + l.text() + "'");
                List<Cond> cs = condition(l, itemScope);
                if (kind == Kind.ALL) out.addAll(cs);
                else out.add(cs.size() == 1 ? cs.get(0) : new All(List.copyOf(cs)));
            }
        }
        return out;
    }

    // ---- reference resolution ---------------------------------------------

    private Ref introduce(String noun, Line l, Scope scope) {
        String type = type(noun, l);
        int n = varCounters.merge(noun, 1, Integer::sum);
        Binding b = new Binding(n == 1 ? noun : noun + n, type, l.no());
        scope.bindings.add(b);
        everIntroduced.add(b);
        return new Ref(b.var(), type);
    }

    private Ref resolve(String noun, Line l, Scope scope) {
        String type = type(noun, l);
        List<Binding> vis = scope.visible(type);
        if (vis.size() == 1) return new Ref(vis.get(0).var(), type);
        if (vis.isEmpty()) {
            String hint = everIntroduced.stream().filter(b -> b.type().equals(type)).findFirst()
                    .map(b -> " (a " + noun + " is introduced on line " + b.line()
                            + ", but inside a branch that is not in scope here)")
                    .orElse(" (no earlier line introduces 'a " + noun + "')");
            throw new Rejection("line " + l.no() + ": unresolved reference 'the " + noun + "'" + hint);
        }
        throw new Rejection("line " + l.no() + ": ambiguous reference 'the " + noun + "' — candidates introduced on lines "
                + vis.stream().map(Binding::line).sorted().toList());
    }

    private static String type(String noun, Line l) {
        String t = NOUN_TYPE.get(noun);
        if (t == null) throw new Rejection("line " + l.no() + ": unknown noun '" + noun + "'");
        return t;
    }

    // ---- crude clause recogniser ------------------------------------------

    private List<Cond> condition(Line l, Scope scope) {
        String text = l.text();
        Matcher m;
        if ((m = HAS_HAD.matcher(text)).matches()) {
            Ref subject = resolve(m.group(1), l, scope);
            String objType = type(m.group(3), l);
            String timeProp = TIME_PROP.get(objType);
            if (timeProp == null) throw new Rejection("line " + l.no() + ": '" + m.group(3) + "' has no time property");
            return List.of(new Exists(m.group(2).equals("no"), objType,
                    List.of(new Constraint(m.group(1), Op.EQ, subject)),
                    new Window(timeProp, Long.parseLong(m.group(4)), ChronoUnit.DAYS)));
        }
        if ((m = HAS.matcher(text)).matches()) {
            List<Cond> out = new ArrayList<>();
            Ref subject;
            if (m.group(1).equals("the")) {
                subject = resolve(m.group(2), l, scope);
            } else {
                subject = introduce(m.group(2), l, scope);
                out.add(new Tree.Pattern(subject.var(), subject.type(), List.of()));
            }
            // resolve subject BEFORE introducing the object, so "the invoice has an invoice" style
            // self-capture cannot happen
            Ref object = introduce(m.group(5), l, scope);
            List<Constraint> cs = new ArrayList<>();
            cs.add(new Constraint(m.group(2), Op.EQ, subject));
            if (m.group(4) != null) cs.add(statusConstraint(object.type(), m.group(4), l));
            if (m.group(6) != null) {
                String prop = MONEY_PROP.get(object.type());
                if (prop == null) throw new Rejection("line " + l.no() + ": '" + m.group(5) + "' has no money property");
                cs.add(new Constraint(prop, OPS.get(m.group(6)), money(m.group(7))));
            }
            out.add(new Tree.Pattern(object.var(), object.type(), List.copyOf(cs)));
            return out;
        }
        if ((m = PROP_IS.matcher(text)).matches()) {
            Ref ref = resolve(m.group(1), l, scope);
            return List.of(new Compare(new Path(ref, m.group(2)), OPS.get(m.group(3)), money(m.group(4))));
        }
        if ((m = IS_STATUS.matcher(text)).matches()) {
            Ref ref = resolve(m.group(1), l, scope);
            Constraint c = statusConstraint(ref.type(), m.group(2), l);
            return List.of(new Compare(new Path(ref, c.property()), Op.EQ, c.value()));
        }
        throw new Rejection("line " + l.no() + ": unrecognised clause '" + text + "'");
    }

    private Action action(Line l, Scope top) {
        Matcher m = ACTION.matcher(l.text());
        if (!m.matches()) throw new Rejection("line " + l.no() + ": unrecognised action '" + l.text() + "'");
        List<Expr> args = new ArrayList<>();
        args.add(resolve(m.group(2), l, top));
        if (m.group(3) != null) args.add(resolve(m.group(3), l, top));
        else args.add(new Str(m.group(4)));
        return new Action(m.group(1), List.copyOf(args));
    }

    private static Constraint statusConstraint(String type, String adjective, Line l) {
        if (!type.equals("Invoice")) throw new Rejection("line " + l.no() + ": '" + adjective + "' does not apply to " + type);
        return new Constraint("status", Op.EQ, new EnumLit("Invoice.Status", adjective.toUpperCase()));
    }

    private static Money money(String digits) {
        return new Money(new BigDecimal(digits.replace(",", "")), "USD");
    }
}
