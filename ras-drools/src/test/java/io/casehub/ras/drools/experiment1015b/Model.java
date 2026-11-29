package io.casehub.ras.drools.experiment1015b;

import io.casehub.ras.drools.experiment1015.Customer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** THROWAWAY experiment (issue 1015, round 2) extra test model. */
public final class Model {
    private Model() {}

    public static class Product {
        private final String name;
        public Product(String name) { this.name = name; }
        public String getName() { return name; }
        @Override public String toString() { return "Product(" + name + ")"; }
    }

    public static class Order {
        private final String id;
        private final Customer customer;
        private final Product product;
        private final BigDecimal amount;
        private final Instant date;
        public Order(String id, Customer customer, Product product, String amount, Instant date) {
            this.id = id; this.customer = customer; this.product = product;
            this.amount = new BigDecimal(amount); this.date = date;
        }
        public String getId() { return id; }
        public Customer getCustomer() { return customer; }
        public Product getProduct() { return product; }
        public BigDecimal getAmount() { return amount; }
        public Instant getDate() { return date; }
    }

    /** "now" marker event. */
    public static class Tick {
        private final long ts;
        public Tick(long ts) { this.ts = ts; }
        public long getTs() { return ts; }
    }

    public static class Req {
        private final String id; private final long ts;
        public Req(String id, long ts) { this.id = id; this.ts = ts; }
        public String getId() { return id; }
        public long getTs() { return ts; }
    }

    public static class App {
        private final String id; private final long ts;
        public App(String id, long ts) { this.id = id; this.ts = ts; }
        public String getId() { return id; }
        public long getTs() { return ts; }
    }

    public static class Ev {
        private final String kind; private final String key; private final long ts;
        public Ev(String kind, String key, long ts) { this.kind = kind; this.key = key; this.ts = ts; }
        public String getKind() { return kind; }
        public String getKey() { return key; }
        public long getTs() { return ts; }
        @Override public String toString() { return kind + "@" + ts; }
    }

    public record ActionCall(String rule, int index, String name, List<Object> args) {}
}
