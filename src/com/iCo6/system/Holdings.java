package com.iCo6.system;

/** Обёртка над {@link com.iCo.system.Holdings}, ожидаемая адаптером LWC. */
public class Holdings {
    private final com.iCo.system.Holdings delegate;

    public Holdings(com.iCo.system.Holdings delegate) {
        this.delegate = delegate;
    }

    public double getBalance() {
        Double balance = delegate.getBalance();
        return balance == null ? 0.0 : balance.doubleValue();
    }

    public boolean hasEnough(double amount) {
        return delegate.hasEnough(amount);
    }

    public void add(double amount) {
        delegate.add(amount);
    }

    public void subtract(double amount) {
        delegate.subtract(amount);
    }

    public void setBalance(double balance) {
        delegate.setBalance(balance);
    }

    @Override
    public String toString() {
        return delegate.toString();
    }
}
