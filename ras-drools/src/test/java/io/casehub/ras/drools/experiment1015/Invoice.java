package io.casehub.ras.drools.experiment1015;

import java.math.BigDecimal;

/** THROWAWAY experiment (issue 1015) test model. */
public class Invoice {
    public enum Status { PENDING, OVERDUE, PAID }

    private final String id;
    private final Customer customer;
    private final BigDecimal total;
    private final Status status;

    public Invoice(String id, Customer customer, String total, Status status) {
        this.id = id;
        this.customer = customer;
        this.total = new BigDecimal(total);
        this.status = status;
    }

    public String getId() { return id; }
    public Customer getCustomer() { return customer; }
    public BigDecimal getTotal() { return total; }
    public Status getStatus() { return status; }

    @Override
    public String toString() { return "Invoice(" + id + "," + total + "," + status + ")"; }
}
