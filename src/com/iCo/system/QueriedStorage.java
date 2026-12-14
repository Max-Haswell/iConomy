package com.iCo.system;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;

/** Адаптер от нового интерфейса хранилища к существующему {@link Queried}. */
public class QueriedStorage implements AccountStorage {
    public boolean exists(String name) {
        return Queried.hasAccount(name);
    }

    public Account get(String name) {
        return new Account(name);
    }

    public List<Account> top(int amount) {
        return Queried.topAccounts(amount);
    }

    public List<String> names() {
        return Queried.accountList();
    }

    public boolean create(String name, double balance, int status) {
        return Queried.createAccount(name, Double.valueOf(balance), Integer.valueOf(status));
    }

    public boolean remove(String name) {
        return Queried.removeAccount(name);
    }

    public double balance(String name) {
        return Queried.getBalance(name);
    }

    public void setBalance(String name, double balance) {
        Queried.setBalance(name, balance);
    }

    public int status(String name) {
        return Queried.getStatus(name).intValue();
    }

    public void setStatus(String name, int status) {
        Queried.setStatus(name, status);
    }

    public boolean transfer(String from, String to, double amount) {
        return Queried.transfer(from, to, amount);
    }

    public void interest(String query, LinkedHashMap<String, HashMap<String, Object>> queries) {
        Queried.doInterest(query, queries);
    }

    public void purge() {
        Queried.purgeDatabase();
    }

    public void empty() {
        Queried.emptyDatabase();
    }
}
