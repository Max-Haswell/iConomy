package com.iCo6.system;

/**
 * Обёртка над {@link com.iCo.system.Accounts}, ожидаемая адаптером LWC.
 *
 * <p>В iConomy 6 метод {@code get(name)} молча создавал отсутствующий счёт;
 * LWC использует это в конструкторе для «центрального банка». Современный
 * {@code com.iCo.system.Accounts.get()} намеренно не создаёт счета, поэтому
 * создание оставлено здесь, только в слое совместимости.
 */
public class Accounts {
    private final com.iCo.system.Accounts delegate = new com.iCo.system.Accounts();

    public Account get(String name) {
        if(name == null || name.trim().isEmpty())
            return null;

        if(!delegate.exists(name))
            delegate.create(name);

        return delegate.exists(name) ? new Account(name) : null;
    }

    public boolean exists(String name) {
        return delegate.exists(name);
    }

    public boolean create(String name) {
        return delegate.create(name);
    }

    public boolean remove(String name) {
        return delegate.remove(name);
    }
}
