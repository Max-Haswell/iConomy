package com.iCo.system;

import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;

/**
 * Публичный контракт хранилища счетов. Раньше вызывающие классы напрямую
 * дёргали статические методы {@link Queried}; теперь зависимости можно
 * подменить, а сам интерфейс регистрируется в Bukkit ServicesManager.
 */
public interface AccountStorage {
    boolean exists(String name);

    Account get(String name);

    List<Account> top(int amount);

    List<String> names();

    boolean create(String name, double balance, int status);

    boolean remove(String name);

    double balance(String name);

    void setBalance(String name, double balance);

    int status(String name);

    void setStatus(String name, int status);

    boolean transfer(String from, String to, double amount);

    void interest(String query, LinkedHashMap<String, HashMap<String, Object>> queries);

    void purge();

    void empty();
}
