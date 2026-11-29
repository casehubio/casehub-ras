package io.casehub.ras.drools.experiment1015;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * THROWAWAY experiment (issue 1015). Closed, Drools-agnostic tree.
 * Variable names carry no '$'; type names are domain names, not FQCNs.
 */
public final class Tree {
    private Tree() {}

    public enum Op { EQ, GT, GE, LT, LE }

    public record Rule(String name, All when, List<Action> then) {}

    public sealed interface Cond permits All, Any, None, Pattern, Compare, Exists {}

    public record All(List<Cond> items) implements Cond {}
    public record Any(List<Cond> items) implements Cond {}
    public record None(List<Cond> items) implements Cond {}

    /** Binds a typed fact to a variable. */
    public record Pattern(String var, String type, List<Constraint> constraints) implements Cond {}

    public record Constraint(String property, Op op, Expr value) {}

    /** Test on an already-bound fact. */
    public record Compare(Path left, Op op, Expr right) implements Cond {}

    /** exists / not-exists of a typed fact, optionally limited to a trailing time window. */
    public record Exists(boolean negated, String type, List<Constraint> constraints, Window window) implements Cond {}

    public record Window(String timeProperty, long amount, ChronoUnit unit) {}

    public record Action(String name, List<Expr> args) {}

    public sealed interface Expr permits Ref, Path, Money, EnumLit, Str {}

    public record Ref(String var, String type) implements Expr {}
    public record Path(Ref root, String property) implements Expr {}
    public record Money(BigDecimal amount, String currency) implements Expr {}
    public record EnumLit(String type, String value) implements Expr {}
    public record Str(String value) implements Expr {}

    // ---- debug dump -------------------------------------------------------

    public static String dump(Rule r) {
        var sb = new StringBuilder();
        sb.append("Rule \"").append(r.name()).append("\"\n");
        sb.append("  when\n");
        dump(r.when(), 2, sb);
        sb.append("  then\n");
        for (Action a : r.then()) {
            sb.append("    Action ").append(a.name()).append(' ').append(a.args().stream().map(Tree::dump).toList()).append('\n');
        }
        return sb.toString();
    }

    private static void dump(Cond c, int depth, StringBuilder sb) {
        String pad = "  ".repeat(depth);
        switch (c) {
            case All g -> { sb.append(pad).append("All\n"); g.items().forEach(i -> dump(i, depth + 1, sb)); }
            case Any g -> { sb.append(pad).append("Any\n"); g.items().forEach(i -> dump(i, depth + 1, sb)); }
            case None g -> { sb.append(pad).append("None\n"); g.items().forEach(i -> dump(i, depth + 1, sb)); }
            case Pattern p -> sb.append(pad).append("Pattern ").append(p.var()).append(" : ").append(p.type())
                    .append(' ').append(p.constraints().stream().map(Tree::dump).toList()).append('\n');
            case Compare cmp -> sb.append(pad).append("Compare ").append(dump(cmp.left())).append(' ')
                    .append(cmp.op()).append(' ').append(dump(cmp.right())).append('\n');
            case Exists e -> sb.append(pad).append(e.negated() ? "NotExists " : "Exists ").append(e.type()).append(' ')
                    .append(e.constraints().stream().map(Tree::dump).toList())
                    .append(e.window() == null ? "" : " within " + e.window().amount() + " " + e.window().unit()
                            + " on " + e.window().timeProperty())
                    .append('\n');
        }
    }

    private static String dump(Constraint c) {
        return c.property() + " " + c.op() + " " + dump(c.value());
    }

    private static String dump(Expr e) {
        return switch (e) {
            case Ref r -> "Ref(" + r.var() + ":" + r.type() + ")";
            case Path p -> "Path(" + p.root().var() + "." + p.property() + ")";
            case Money m -> "Money(" + m.amount() + " " + m.currency() + ")";
            case EnumLit l -> "Enum(" + l.type() + "." + l.value() + ")";
            case Str s -> "Str(\"" + s.value() + "\")";
        };
    }
}
