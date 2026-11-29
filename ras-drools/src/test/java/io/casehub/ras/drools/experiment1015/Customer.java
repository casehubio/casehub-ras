package io.casehub.ras.drools.experiment1015;

/** THROWAWAY experiment (issue 1015) test model. */
public class Customer {
    private final String id;

    public Customer(String id) { this.id = id; }

    public String getId() { return id; }

    @Override
    public String toString() { return "Customer(" + id + ")"; }
}
