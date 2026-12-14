package com.iCo.system;

import com.iCo.Constants;
import java.util.List;

public class Accounts {
    public Accounts() { }

    public boolean exists(String name) {
        return Queried.hasAccount(name);
    }

    public Account get(String name) {
        // Раньше чтение счёта могло молча завести новый аккаунт.
        // Создание остаётся только в явном методе create().
        return new Account(name);
    }

    public List<Account> getTopAccounts(int amount) {
        return Queried.topAccounts(amount);
    }

    public boolean create(String name) {
        return create(name, Constants.Nodes.Balance.getDouble());
    }

    public boolean create(String name, Double balance) {
        return create(name, balance, 0);
    }

    public boolean create(String name, Double balance, Integer status) {
        if(!Queried.hasAccount(name))
            return Queried.createAccount(name, balance, status);

        return false;
    }

    public boolean remove(String... name) {
        // Раньше success перезаписывался на каждом имени и возвращался только
        // результат последнего: неудачи первых счетов скрывались от вызывающего.
        if(name == null || name.length == 0)
            return false;

        boolean success = true;
        for(String n: name)
            if(!Queried.hasAccount(n) || !Queried.removeAccount(n))
                success = false;

        return success;
    }

    public void purge() {
        Queried.purgeDatabase();
    }

    public void empty() {
        Queried.emptyDatabase();
    }
}