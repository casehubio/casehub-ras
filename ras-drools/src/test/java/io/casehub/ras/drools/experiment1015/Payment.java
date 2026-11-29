package io.casehub.ras.drools.experiment1015;

import java.math.BigDecimal;
import java.time.Instant;

/** THROWAWAY experiment (issue 1015) test model. */
public class Payment {
    private final String id;
    private final Customer customer;
    private final BigDecimal amount;
    private final Instant date;

    public Payment(String id, Customer customer, String amount, Instant date) {
        this.id = id;
        this.customer = customer;
        this.amount = new BigDecimal(amount);
        this.date = date;
    }

    public String getId() { return id; }
    public Customer getCustomer() { return customer; }
    public BigDecimal getAmount() { return amount; }
    public Instant getDate() { return date; }
    /** For the CEP @timestamp variant only. */
    public long getDateMillis() { return date.toEpochMilli(); }

    @Override
    public String toString() { return "Payment(" + id + "," + amount + "," + date + ")"; }
}
