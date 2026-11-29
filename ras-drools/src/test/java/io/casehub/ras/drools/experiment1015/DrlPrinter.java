package io.casehub.ras.drools.experiment1015;

import io.casehub.ras.drools.experiment1015.Tree.*;

import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * THROWAWAY experiment (issue 1015). Tree -> DRL text, one method per node type.
 * All Drools / ganglion knowledge lives here: imports, '$' variables, the "now" source
 * (the CloudEvent the ganglion inserts), and the results channel as the only way out.
 */
public final class DrlPrinter {

    private static final String NOW_VAR = "$_now";
    private static final String IN = "    ";

    private final String drlPackage;
    private final String ganglionId;
    /** domain type name -> FQCN */
    private final Map<String, String> imports;

    public DrlPrinter(String drlPackage, String ganglionId, Map<String, String> imports) {
        this.drlPackage = drlPackage;
        this.ganglionId = ganglionId;
        this.imports = imports;
    }

    public String rule(Rule r) {
        var sb = new StringBuilder();
        sb.append("package ").append(drlPackage).append(";\n\n");
        sb.append("import io.cloudevents.CloudEvent;\n");
        sb.append("import io.casehub.ras.api.DetectionResult;\n");
        sb.append("import io.casehub.ras.api.DetectionSignal;\n");
        sb.append("import java.util.Map;\n");
        sb.append("import java.util.List;\n");
        imports.values().stream().sorted().forEach(fq -> sb.append("import ").append(fq).append(";\n"));
        sb.append("\nrule \"").append(r.name()).append("\"\nwhen\n");
        if (usesWindow(r.when())) {
            sb.append(IN).append(NOW_VAR).append(" : CloudEvent( time != null )\n");
        }
        // top-level all-of: implicit 'and' between lines
        for (Cond c : r.when().items()) sb.append(cond(c, 1)).append('\n');
        sb.append("then\n");
        for (Action a : r.then()) sb.append(action(a)).append('\n');
        sb.append("end\n");
        return sb.toString();
    }

    private String cond(Cond c, int depth) {
        return switch (c) {
            case All g -> all(g, depth);
            case Any g -> any(g, depth);
            case None g -> none(g, depth);
            case Tree.Pattern p -> pattern(p, depth);
            case Compare cmp -> compare(cmp, depth);
            case Exists e -> exists(e, depth);
        };
    }

    private String all(All g, int depth) {
        return group(g.items(), "and", depth);
    }

    private String any(Any g, int depth) {
        return group(g.items(), "or", depth);
    }

    private String group(List<Cond> items, String op, int depth) {
        String pad = IN.repeat(depth);
        return pad + "(\n"
                + items.stream().map(i -> cond(i, depth + 1)).collect(Collectors.joining("\n" + pad + IN + op + "\n"))
                + "\n" + pad + ")";
    }

    /** none-of [a, b] == not a and not b: one 'not' per item. */
    private String none(None g, int depth) {
        String pad = IN.repeat(depth);
        return g.items().stream()
                .map(i -> pad + "not (\n" + cond(i, depth + 1) + "\n" + pad + ")")
                .collect(Collectors.joining("\n"));
    }

    private String pattern(Tree.Pattern p, int depth) {
        return IN.repeat(depth) + "$" + p.var() + " : " + p.type() + "( " + constraints(p.constraints()) + " )";
    }

    /** A test on an already-bound fact has no standalone DRL form: re-match the fact by identity. */
    private String compare(Compare c, int depth) {
        return IN.repeat(depth) + c.left().root().type() + "( this == $" + c.left().root().var() + ", "
                + c.left().property() + " " + op(c.op()) + " " + expr(c.right()) + " )";
    }

    private String exists(Exists e, int depth) {
        String cs = constraints(e.constraints());
        if (e.window() != null) {
            cs += (cs.isEmpty() ? "" : ", ") + window(e.window());
        }
        return IN.repeat(depth) + (e.negated() ? "not " : "exists ") + e.type() + "( " + cs + " )";
    }

    /** Trailing window relative to "now" == time of the CloudEvent being detected. */
    private String window(Window w) {
        String dur = w.unit() == ChronoUnit.DAYS
                ? "java.time.Duration.ofDays(" + w.amount() + ")"
                : "java.time.Duration.of(" + w.amount() + ", java.time.temporal.ChronoUnit." + w.unit().name() + ")";
        return w.timeProperty() + ".isAfter(" + NOW_VAR + ".getTime().toInstant().minus(" + dur + "))";
    }

    private String constraints(List<Constraint> cs) {
        return cs.stream().map(this::constraint).collect(Collectors.joining(", "));
    }

    private String constraint(Constraint c) {
        return c.property() + " " + op(c.op()) + " " + expr(c.value());
    }

    private String action(Action a) {
        String key = "\"action:" + a.name() + "\"" + a.args().stream()
                .map(x -> " + \":\" + " + actionArg(x)).collect(Collectors.joining());
        String args = a.args().stream().map(this::actionArg).collect(Collectors.joining(", "));
        return IN + "channels[\"results\"].send(new DetectionResult(\"" + ganglionId
                + "\", 1.0, DetectionSignal.DETECTED,\n" + IN + IN + "Map.of(" + key + ", List.of(" + args + "))));";
    }

    /** Evidence must be plain data, so facts are passed by id. */
    private String actionArg(Expr e) {
        return e instanceof Ref r ? "$" + r.var() + ".getId()" : expr(e);
    }

    private String expr(Expr e) {
        return switch (e) {
            case Ref r -> ref(r);
            case Path p -> path(p);
            case Money m -> money(m);
            case EnumLit l -> enumLit(l);
            case Str s -> str(s);
        };
    }

    private String ref(Ref r) { return "$" + r.var(); }
    private String path(Path p) { return "$" + p.root().var() + "." + p.property(); }
    /** BigDecimal literal; currency is dropped (nothing in the model carries one). */
    private String money(Money m) { return m.amount().toPlainString() + "B"; }
    private String enumLit(EnumLit l) { return l.type() + "." + l.value(); }
    private String str(Str s) { return "\"" + s.value().replace("\\", "\\\\").replace("\"", "\\\"") + "\""; }

    private static String op(Op op) {
        return switch (op) {
            case EQ -> "==";
            case GT -> ">";
            case GE -> ">=";
            case LT -> "<";
            case LE -> "<=";
        };
    }

    private static boolean usesWindow(Cond c) {
        return switch (c) {
            case All g -> g.items().stream().anyMatch(DrlPrinter::usesWindow);
            case Any g -> g.items().stream().anyMatch(DrlPrinter::usesWindow);
            case None g -> g.items().stream().anyMatch(DrlPrinter::usesWindow);
            case Exists e -> e.window() != null;
            case Tree.Pattern p -> false;
            case Compare cmp -> false;
        };
    }
}
