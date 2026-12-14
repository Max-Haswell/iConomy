package com.iCo.system;

import com.iCo.Constants;
import com.iCo.util.Common;
import java.util.List;

public class Accounts {
    private static final AccountStorage STORAGE = new QueriedStorage();

    public Accounts() { }

    public boolean exists(String name) {
        return STORAGE.exists(name);
    }

    public Account get(String name) {
        // Раньше чтение счёта могло молча завести новый аккаунт.
        // Создание остаётся только в явном методе create().
        return STORAGE.get(name);
    }

    public List<Account> getTopAccounts(int amount) {
        return STORAGE.top(amount);
    }

    public boolean create(String name) {
        return create(name, Constants.Nodes.Balance.getDouble());
    }

    public boolean create(String name, Double balance) {
        return create(name, balance, 0);
    }

    public boolean create(String name, Double balance, Integer status) {
        if(name == null || name.trim().isEmpty() || STORAGE.exists(name))
            return false;

        double initial = (balance == null || !Common.isFinite(balance.doubleValue()))
                ? Constants.Nodes.Balance.getDouble() : balance.doubleValue();
        int state = status == null ? 0 : status.intValue();
        return STORAGE.create(name, initial, state);
    }

    public boolean remove(String... name) {
        // Раньше success перезаписывался на каждом имени и возвращался только
        // результат последнего: неудачи первых счетов скрывались от вызывающего.
        if(name == null || name.length == 0)
            return false;

        boolean success = true;
        for(String n: name)
            if(!STORAGE.exists(n) || !STORAGE.remove(n))
                success = false;

        return success;
    }

    public void purge() {
        STORAGE.purge();
    }

    public void empty() {
        STORAGE.empty();
    }
}