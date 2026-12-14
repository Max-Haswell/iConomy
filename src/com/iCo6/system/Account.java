package com.iCo6.system;

import java.util.UUID;

/** Обёртка над {@link com.iCo.system.Account}, ожидаемая адаптером LWC. */
public class Account {
    private final com.iCo.system.Account delegate;

    public Account(String name) {
        this.delegate = new com.iCo.system.Account(name);
    }

    public String getName() {
        return delegate.name;
    }

    public UUID getUniqueId() {
        return delegate.getUniqueId();
    }

    public Holdings getHoldings() {
        return new Holdings(delegate.getHoldings());
    }

    public Integer getStatus() {
        return delegate.getStatus();
    }
}
