package com.iCo.system;

import com.iCo.Constants;
import com.iCo.IO.InventoryDB;
import com.iCo.iConomy;
import com.iCo.IO.mini.Arguments;
import com.iCo.IO.mini.Mini;
import com.iCo.util.Thrun;
import com.iCo.util.Common;
import com.iCo.system.events.AccountCreation;
import com.iCo.system.events.AccountRemoval;
import com.iCo.system.events.AccountReset;
import com.iCo.system.events.HoldingsSet;
import com.iCo.system.events.HoldingsUpdate;

import org.apache.commons.dbutils.DbUtils;
import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

import org.bukkit.entity.Player;
import org.bukkit.event.Event;

/**
 * Controls all account actions as well as SQL queries.
 *
 * @author Nijikokun
 */
public class Queried {
    static Mini database;
    static InventoryDB inventory;

    static ResultSetHandler<String> returnName = new ResultSetHandler<String>() {
        public String handle(ResultSet rs) throws SQLException {
            if(rs.next())
                return rs.getString("username");

            return null;
        }
    };

    static ResultSetHandler<List<String>> returnList = new ResultSetHandler<List<String>>() {
        private List<String> accounts;
        public List<String> handle(ResultSet rs) throws SQLException {
            accounts = new ArrayList<String>();

            while(rs.next())
                accounts.add(rs.getString("username"));

            return accounts;
        }
    };


    static ResultSetHandler<Boolean> returnBoolean = new ResultSetHandler<Boolean>() {
        public Boolean handle(ResultSet rs) throws SQLException {
            return rs.next();
        }
    };

    static ResultSetHandler<Double> returnBalance = new ResultSetHandler<Double>() {
        public Double handle(ResultSet rs) throws SQLException {
            if(rs.next()) return rs.getDouble("balance");
            return null;
        }
    };

    static ResultSetHandler<Integer> returnStatus = new ResultSetHandler<Integer>() {
        public Integer handle(ResultSet rs) throws SQLException {
            if(rs.next()) return rs.getInt("status");
            return null;
        }
    };

    static boolean useOrbDB() {
        if(!iConomy.Database.getType().toString().equalsIgnoreCase("orbdb"))
            return false;

        if(database == null)
            database = iConomy.Database.getDatabase();

        return true;
    }

    static boolean useMiniDB() {
        if(!iConomy.Database.getType().toString().equalsIgnoreCase("minidb"))
            return false;

        if(database == null)
            database = iConomy.Database.getDatabase();

        return true;
    }
    
    static boolean useInventoryDB() {
        if(!iConomy.Database.getType().toString().equalsIgnoreCase("inventorydb"))
            return false;

        if(inventory == null)
            inventory = iConomy.Database.getInventoryDatabase();

        if(database == null)
            database = iConomy.Database.getDatabase();

        return true;
    }

    /** Один источник истины вместо 12 повторов трёх проверок подряд. */
    static boolean isFlat() {
        return useMiniDB() || useInventoryDB() || useOrbDB();
    }

    /** Имя SQL-таблицы из конфига не должно стать инъекцией. */
    public static String safeTableName(String name) {
        return safeTableName(name, true);
    }

    /** Тот же whitelist без записи в лог: для производных имён таблиц. */
    public static String safeTableName(String name, boolean warn) {
        String candidate = String.valueOf(name).trim();
        if(candidate.matches("[A-Za-z_][A-Za-z0-9_]*"))
            return candidate;

        if(warn)
            Common.warn("[iCo] Недопустимое имя SQL-таблицы: " + candidate
                    + "; используется iConomy");
        return "iConomy";
    }

    static String table() {
        return safeTableName(Constants.Nodes.DatabaseTable.toString());
    }

    /** Сбрасывает кэши хранилищ при /reload и выключении плагина. */
    public static void reset() {
        database = null;
        inventory = null;
    }

    /** Единая точка вызова событий: доступна Holdings и публичному API. */
    static void fire(Event event) {
        if(iConomy.Server == null || !iConomy.Server.isPrimaryThread())
            return;

        try {
            iConomy.Server.getPluginManager().callEvent(event);
        } catch (RuntimeException ex) {
            Common.warn("[iCo] Ошибка вызова события "
                    + event.getClass().getSimpleName() + ": " + ex);
        }
    }

    /** UUID известен только в главном потоке Bukkit; поле nullable. */
    private static String uuidFor(String name) {
        if(iConomy.Server == null || !iConomy.Server.isPrimaryThread())
            return null;

        try {
            org.bukkit.OfflinePlayer offline = iConomy.Server.getOfflinePlayer(name);
            if(offline == null || offline.getUniqueId() == null)
                return null;
            return offline.getUniqueId().toString();
        } catch (Throwable ex) {
            return null;
        }
    }

    private static double argumentDouble(Arguments entry, String key, double fallback) {
        if(entry == null || !entry.hasKey(key))
            return fallback;
        try {
            return entry.getDouble(key).doubleValue();
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static int argumentInt(Arguments entry, String key, int fallback) {
        if(entry == null || !entry.hasKey(key))
            return fallback;
        try {
            return entry.getInteger(key).intValue();
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static int miniStatus(String name) {
        return database.hasIndex(name)
                ? argumentInt(database.getArguments(name), "status", 0) : 0;
    }

    private static void logBalanceChange(String where, String name, double original, double balance) {
        if(!Constants.Nodes.Logging.getBoolean())
            return;

        double gain = balance - original;
        double loss = original - balance;
        if(gain < 0.0) gain = 0.0;
        if(loss < 0.0) loss = 0.0;

        Transactions.insert(new Transaction(where, "System", name)
                .setFromBalance(original)
                .setToBalance(balance)
                .setGain(gain)
                .setLoss(loss)
                .setSet(balance));
    }

    private static void logPayment(String from, String to, double fromBalance, double toBalance, double amount) {
        if(!Constants.Nodes.Logging.getBoolean())
            return;

        Transactions.insert(new Transaction("payment", from, to)
                .setFromBalance(fromBalance)
                .setToBalance(fromBalance - amount)
                .setGain(0.0)
                .setLoss(amount)
                .setSet(fromBalance - amount));
        Transactions.insert(new Transaction("payment", from, to)
                .setFromBalance(toBalance)
                .setToBalance(toBalance + amount)
                .setGain(amount)
                .setLoss(0.0)
                .setSet(toBalance + amount));
    }

    static List<String> accountList() {
        List<String> accounts = new ArrayList<String>();

        if(isFlat()) {
            if (useInventoryDB())
                accounts.addAll(inventory.getAllPlayers());

            if (useOrbDB())
                for(Player p: Common.onlinePlayers())
                    accounts.add(p.getName());

            accounts.addAll(database.getIndices().keySet());

            return accounts == null ? new ArrayList<String>()
                    : new ArrayList<String>(new LinkedHashSet<String>(accounts));
        }

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = table();
                accounts = run.query(c, "SELECT username FROM " + t, returnList);
            } catch (SQLException ex) {
                Common.warn("[iCo] Error issueing SQL query: " + ex);
            } finally {
                DbUtils.close(c);
            }
        } catch (SQLException ex) {
            Common.warn("[iCo] Database Error: " + ex);
        }

        return accounts == null ? new ArrayList<String>()
                : new ArrayList<String>(new LinkedHashSet<String>(accounts));
    }

    static List<Account> topAccounts(int amount) {
        List<Account> accounts = new ArrayList<Account>();
        List<Account> finals = new ArrayList<Account>();
        List<String> total = new ArrayList<String>();

        // LIMIT подставляется в SQL числом из публичного API: отрицательное
        // значение ломало запрос, огромное перегружало сервер.
        amount = Common.boundedTop(amount);
        if(amount == 0)
            return finals;

        if(isFlat()) {
            if (useInventoryDB())
                total.addAll(inventory.getAllPlayers());

            if (useOrbDB())
                for(Player p: Common.onlinePlayers())
                    total.add(p.getName());

            total.addAll(database.getIndices().keySet());
        } else {
            try {
                QueryRunner run = new QueryRunner();
                Connection c = iConomy.Database.getConnection();

                try{
                    String t = table();
                    // NULL-статус означает «не скрыт»; раньше такие счета
                    // пропадали из /money top.
                    total = run.query(c, "SELECT username FROM " + t
                            + " WHERE (status IS NULL OR status <> 1)"
                            + " ORDER BY balance DESC LIMIT " + amount, returnList);
                } catch (SQLException ex) {
                    Common.warn("[iCo] Error issueing SQL query: " + ex);
                } finally {
                    DbUtils.close(c);
                }
            } catch (SQLException ex) {
                Common.warn("[iCo] Database Error: " + ex);
            }
        }

        if(total == null)
            total = new ArrayList<String>();

        // В плоских БД один игрок может попасть и в список .dat, и в индексы
        // MiniDB; убираем дубли и не создаём счета при построении топа.
        total = new ArrayList<String>(new LinkedHashSet<String>(total));
        for (Iterator<String> it = total.iterator(); it.hasNext();) {
            String player = it.next();
            if(isFlat()) {
                accounts.add(new Account(player));
            } else {
                finals.add(new Account(player));
            }
        }
        
        if(isFlat()) {
            Collections.sort(accounts, new MoneyComparator());

            if(amount > accounts.size())
                amount = accounts.size();
                
            // Раньше скрытый счёт делал i-- и вечный цикл на главном потоке
            // сервера: /money top навсегда замораживал HaswellCore.
            for (int i = 0; i < accounts.size() && finals.size() < amount; i++) {
                if(accounts.get(i).getStatus() == 1)
                    continue;

                finals.add(accounts.get(i));
            }
        }

        return finals;
    }

    static boolean createAccount(String name, Double balance, Integer status) {
        boolean created = false;

        if(isFlat()) {
            if(hasAccount(name))
                return false;

            if(useOrbDB())
                if(iConomy.Server.getPlayer(name) != null)
                    return false;

            if(useInventoryDB())
                if(inventory.dataExists(name))
                    return false;

            Arguments Row = new Arguments(name);
            Row.setValue("balance", balance);
            Row.setValue("status", status);

            database.addIndex(Row.getKey(), Row);
            database.update();
            created = true;
        } else {
            try {
                QueryRunner run = new QueryRunner();
                Connection c = iConomy.Database.getConnection();

                try{
                    String t = table();
                    Integer amount = run.update(c, "INSERT INTO " + t
                            + "(username, balance, status, uuid) values (?, ?, ?, ?)",
                            name.toLowerCase(Locale.US), balance, status, uuidFor(name));

                    if(amount > 0)
                        created = true;
                } catch (SQLException ex) {
                    Common.warn("[iCo] Error issueing SQL query: " + ex);
                } finally {
                    DbUtils.close(c);
                }
            } catch (SQLException ex) {
                Common.warn("[iCo] Database Error: " + ex);
            }
        }

        if(created) {
            AccountCreation event = new AccountCreation(name);
            fire(event);
            if(event.isCancelled()) {
                removeAccountQuietly(name);
                return false;
            }
        }

        return created;
    }

    static boolean removeAccount(String name) {
        return removeAccount(name, true);
    }

    private static boolean removeAccountQuietly(String name) {
        return removeAccount(name, false);
    }

    private static boolean removeAccount(String name, boolean announce) {
        Boolean removed = false;

        if(announce) {
            AccountRemoval event = new AccountRemoval(name);
            fire(event);
            if(event.isCancelled())
                return false;
        }

        if(isFlat()) {
            if(database.hasIndex(name)) {
                database.removeIndex(name);
                removed = true;
            }

            if(useInventoryDB() && (inventory.dataExists(name) || iConomy.Server.getPlayer(name) != null)) {
                inventory.setBalance(name, 0);
                removed = true;
            }

            if(useOrbDB()) {
                Player player = iConomy.Server.getPlayer(name);
                if(player != null) {
                    player.setTotalExperience(0);
                    player.setExp(0);
                    removed = true;
                }
            }

            if(removed)
                database.update();

            return removed;
        }

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = table();
                Integer amount = run.update(c, "DELETE FROM " + t + " WHERE username=?", name.toLowerCase(Locale.US));

                if(amount > 0)
                    removed = true;
            } catch (SQLException ex) {
                Common.warn("[iCo] Error issueing SQL query: " + ex);
            } finally {
                DbUtils.close(c);
            }
        } catch (SQLException ex) {
            Common.warn("[iCo] Database Error: " + ex);
        }

        return removed;
    }

    static boolean hasAccount(String name) {
        Boolean exists = false;

        if(isFlat()) {
            if(useInventoryDB())
                if (inventory.dataExists(name) || iConomy.Server.getPlayer(name) != null)
                    return true;

            if(useOrbDB())
                if (iConomy.Server.getPlayer(name) != null)
                    return true;

            return database.hasIndex(name);
        }

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try {
                String t = table();
                exists = run.query(c, "SELECT id FROM " + t + " WHERE username=?", returnBoolean, name.toLowerCase(Locale.US));
            } catch (SQLException ex) {
                Common.warn("[iCo] Error issueing SQL query: " + ex);
            } finally {
                DbUtils.close(c);
            }
        } catch (SQLException ex) {
            Common.warn("[iCo] Database Error: " + ex);
        }

        return exists;
    }

    static double getBalance(String name) {
        Double balance = Constants.Nodes.Balance.getDouble();
        
        if(!hasAccount(name))
            return balance;

        if(isFlat()) {
            if(useInventoryDB())
                if(inventory.dataExists(name) || iConomy.Server.getPlayer(name) != null)
                    return inventory.getBalance(name);

            if(useOrbDB()) {
                Player player = iConomy.Server.getPlayer(name);
                if(player != null)
                    return player.getTotalExperience();
            }

            if(database.hasIndex(name))
                return argumentDouble(database.getArguments(name), "balance", balance);

            return balance;
        }

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = table();
                Double found = run.query(c, "SELECT balance FROM " + t + " WHERE username=?", returnBalance, name.toLowerCase(Locale.US));
                if (found != null)
                    balance = found.doubleValue();
            } catch (SQLException ex) {
                Common.warn("[iCo] Error issueing SQL query: " + ex);
            } finally {
                DbUtils.close(c);
            }
        } catch (SQLException ex) {
            Common.warn("[iCo] Database Error: " + ex);
        }

        return balance;
    }

    static void setBalance(String name, double balance) {
        setBalance(name, balance, "setBalance", true);
    }

    /** Изменение баланса без отдельной записи в журнал (журнал пишет вызывающий). */
    static void setBalanceQuietly(String name, double balance) {
        setBalance(name, balance, "setBalance", false);
    }

    private static void setBalance(String name, double balance, String where, boolean log) {
        // Публичное API (Vault, AccountStorage, /money set) попадает сюда минуя
        // Holdings.math(): неконечное число испортило бы всю экономику сервера.
        if(!Common.isFinite(balance)) {
            Common.warn("[iCo] Попытка записать неконечный баланс " + name + ": " + balance);
            return;
        }

        double original = 0.0;
        boolean logging = log && Constants.Nodes.Logging.getBoolean();
        if(logging)
            original = getBalance(name);

        boolean changed = false;

        if(!hasAccount(name)) {
            createAccount(name, balance, 0);
            changed = true;
        } else if(isFlat()) {
            if(useInventoryDB()) {
                if(inventory.dataExists(name) || iConomy.Server.getPlayer(name) != null) {
                    changed = inventory.setBalance(name, balance);
                } else if(database.hasIndex(name)) {
                    database.setArgument(name, "balance", balance);
                    changed = true;
                }
            } else if(useOrbDB()) {
                Player gainer = iConomy.Server.getPlayer(name);

                if(gainer != null) {
                    long rounded = Math.round(Math.max(0.0, balance));
                    int total = (int) Math.min(rounded, (long) Integer.MAX_VALUE);
                    gainer.setTotalExperience(total);
                    gainer.setExp(0);
                    changed = true;
                } else if(database.hasIndex(name)) {
                    database.setArgument(name, "balance", balance);
                    changed = true;
                }
            } else if(database.hasIndex(name)) {
                database.setArgument(name, "balance", balance);
                changed = true;
            }

            if(changed)
                database.update();
        } else {
            try {
                QueryRunner run = new QueryRunner();
                Connection c = iConomy.Database.getConnection();

                try{
                    String t = table();
                    int update = run.update(c, "UPDATE " + t
                            + " SET balance=? WHERE username=?",
                            balance, name.toLowerCase(Locale.US));
                    changed = update > 0;
                } catch (SQLException ex) {
                    Common.warn("[iCo] Error issueing SQL query: " + ex);
                } finally {
                    DbUtils.close(c);
                }
            } catch (SQLException ex) {
                Common.warn("[iCo] Database Error: " + ex);
            }
        }

        if(changed) {
            fire(new HoldingsSet(name, balance));
            if(logging)
                logBalanceChange(where, name, original, balance);
        }
    }

    /**
     * Атомарный перевод между счетами для /money pay. Раньше списание и
     * зачисление были двумя независимыми запросами: при сбое второго деньги
     * исчезали из экономики. События HoldingsUpdate сохранены — сторонние
     * плагины по-прежнему могут отменить операцию.
     */
    public static boolean transfer(String from, String to, double amount) {
        if (from == null || to == null || from.equalsIgnoreCase(to))
            return false;
        if (Double.isInfinite(amount) || Double.isNaN(amount) || amount <= 0.0)
            return false;
        if (!hasAccount(from) || !hasAccount(to))
            return false;

        double fromBalance = getBalance(from);
        if (fromBalance < amount)
            return false;

        double toBalance = getBalance(to);
        double toEnding = toBalance + amount;
        if (Double.isInfinite(toEnding) || Double.isNaN(toEnding))
            return false;

        HoldingsUpdate debit = new HoldingsUpdate(from, fromBalance, fromBalance - amount, amount);
        HoldingsUpdate credit = new HoldingsUpdate(to, toBalance, toEnding, amount);
        // Прямой callEvent падал при вызове из асинхронного плагина и в
        // утилитах без сервера; общий fire() проверяет главный поток.
        fire(debit);
        fire(credit);
        if (debit.isCancelled() || credit.isCancelled())
            return false;

        if (isFlat()) {
            try {
                setBalanceQuietly(from, fromBalance - amount);
                setBalanceQuietly(to, toEnding);
                logPayment(from, to, fromBalance, toBalance, amount);
                return true;
            } catch (RuntimeException ex) {
                // Откат обоих балансов: частичный перевод недопустим.
                setBalanceQuietly(from, fromBalance);
                setBalanceQuietly(to, toBalance);
                Common.warn("[iCo] Перевод отменён, балансы восстановлены: " + ex);
                return false;
            }
        }

        Connection c = null;
        boolean autocommit = true;
        try {
            c = iConomy.Database.getConnection();
            autocommit = c.getAutoCommit();
            c.setAutoCommit(false);

            QueryRunner run = new QueryRunner();
            String t = table();
            int debited = run.update(c, "UPDATE " + t
                    + " SET balance = balance - ? WHERE username = ? AND balance >= ?",
                    amount, from.toLowerCase(Locale.US), amount);
            if (debited != 1) {
                c.rollback();
                return false;
            }

            int credited = run.update(c, "UPDATE " + t
                    + " SET balance = balance + ? WHERE username = ?",
                    amount, to.toLowerCase(Locale.US));
            if (credited != 1) {
                c.rollback();
                return false;
            }

            c.commit();
            logPayment(from, to, fromBalance, toBalance, amount);
            return true;
        } catch (SQLException ex) {
            Common.warn("[iCo] Ошибка перевода средств: " + ex);
            if (c != null)
                try { c.rollback(); } catch (SQLException ignored) { }
            return false;
        } finally {
            if (c != null) {
                try { c.setAutoCommit(autocommit); } catch (SQLException ignored) { }
                try { DbUtils.close(c); } catch (SQLException ex) {
                    Common.warn("[iCo] Не удалось закрыть соединение: " + ex);
                }
            }
        }
    }

    static void doInterest(final String query, LinkedHashMap<String, HashMap<String, Object>> queries) {
        final Object[][] parameters = new Object[queries.size()][2];

        int i = 0;
        for(String name: queries.keySet()) {
            double balance = (Double) queries.get(name).get("balance");
            double original = 0.0, gain = 0.0, loss = 0.0;
            boolean applied = false;

            if(Constants.Nodes.Logging.getBoolean()) {
                original = getBalance(name);
                gain = balance - original;
                loss = original - balance;
            }

            // We are using a query for MySQL
            if(!useInventoryDB() && !useMiniDB() && !useOrbDB()) {
                parameters[i][0] = balance;
                parameters[i][1] = name.toLowerCase(Locale.US);

                i++;
                applied = true;
            } else if(useMiniDB()) {
                if(!hasAccount(name))
                    continue;

                database.setArgument(name, "balance", balance);
                database.update();
                applied = true;
            } else if(useInventoryDB()) {
                if(inventory.dataExists(name)) {
                    applied = inventory.setBalance(name, balance);
                } else if(database.hasIndex(name)) {
                    database.setArgument(name, "balance", balance);
                    database.update();
                    applied = true;
                }
            } else if(useOrbDB()) {
                if(!hasAccount(name))
                    continue;

                Player gainer = iConomy.Server.getPlayer(name);

                if(gainer != null) {
                    setBalanceQuietly(name, balance);
                    applied = true;
                }
            }

            // Журнал должен отражать только реально применённое изменение:
            // офлайн-OrbDB и переполненный инвентарь раньше получали запись
            // о начислении, которого не было.
            if(applied && Constants.Nodes.Logging.getBoolean()) {
                if(gain < 0.0) gain = 0.0;
                if(loss < 0.0) loss = 0.0;

                Transactions.insert(
                    new Transaction(
                        "Interest", "System", name
                    ).
                    setFromBalance(original).
                    setToBalance(balance).
                    setGain(gain).
                    setLoss(loss).
                    setSet(balance)
                );
            }
        }

        if(!useInventoryDB() && !useMiniDB() && !useOrbDB())
            Thrun.init(new Runnable() {
                public void run() {
                    try {
                        QueryRunner run = new QueryRunner();
                        Connection c = iConomy.Database.getConnection();

                        try{
                            run.batch(c, query, parameters);
                        } catch (SQLException ex) {
                            Common.warn("[iCo] Error with batching: " + ex);
                        } finally {
                            DbUtils.close(c);
                        }
                    } catch (SQLException ex) {
                        Common.warn("[iCo] Database Error: " + ex);
                    }
                }
            });
    }
    
    public static void purgeDatabase() {
        if(isFlat()) {
            // getIndices() возвращает живую карту: удаление при обходе keySet()
            // бросало ConcurrentModificationException на MiniDB (бэкенд по умолчанию).
            for(String index: new ArrayList<String>(database.getIndices().keySet()))
                if(argumentDouble(database.getArguments(index), "balance",
                        Constants.Nodes.Balance.getDouble()) == Constants.Nodes.Balance.getDouble())
                    database.removeIndex(index);
            
            database.update();

            if (useInventoryDB())
                for(Player p: Common.onlinePlayers())
                    if(inventory.dataExists(p.getName()) && inventory.getBalance(p.getName()) == Constants.Nodes.Balance.getDouble())
                        inventory.setBalance(p.getName(), 0);

            if (useOrbDB())
                for(Player p: Common.onlinePlayers())
                    if(p.getTotalExperience() == Constants.Nodes.Balance.getDouble()) {
                        p.setTotalExperience(0);
                        p.setExp(0);
                    }

            return;
        }

        Thrun.init(new Runnable() {
            public void run() {
                try {
                    QueryRunner run = new QueryRunner();
                    Connection c = iConomy.Database.getConnection();

                    try {
                        String t = table();
                        Integer amount = run.update(c, "DELETE FROM " + t + " WHERE balance=?", Constants.Nodes.Balance.getDouble());
                    } catch (SQLException ex) {
                        Common.warn("[iCo] Error issueing SQL query: " + ex);
                    } finally {
                        DbUtils.close(c);
                    }
                } catch (SQLException ex) {
                    Common.warn("[iCo] Database Error: " + ex);
                }
            }
        });
    }

    static void emptyDatabase() {
        AccountReset reset = new AccountReset("*");
        fire(reset);
        if(reset.isCancelled())
            return;

        if(isFlat()) {
            for(String index: new ArrayList<String>(database.getIndices().keySet()))
                database.removeIndex(index);

            database.update();

            if (useInventoryDB())
                for(Player p: Common.onlinePlayers())
                    if(inventory.dataExists(p.getName()))
                        inventory.setBalance(p.getName(), 0);

            if (useOrbDB())
                for(Player p: Common.onlinePlayers()) {
                    p.setTotalExperience(0);
                    p.setExp(0);
                }

            return;
        }

        Thrun.init(new Runnable() {
            public void run() {
                try {
                    QueryRunner run = new QueryRunner();
                    Connection c = iConomy.Database.getConnection();

                    try {
                        String t = table();
                        // DELETE FROM поддерживают H2, SQLite, MySQL и PostgreSQL;
                        // команда очистки таблицы в SQLite отсутствует и ломала /money empty.
                        run.update(c, "DELETE FROM " + t);
                    } catch (SQLException ex) {
                        Common.warn("[iCo] Error issueing SQL query: " + ex);
                    } finally {
                        DbUtils.close(c);
                    }
                } catch (SQLException ex) {
                    Common.warn("[iCo] Database Error: " + ex);
                }
            }
        });
    }

    static Integer getStatus(String name) {
        int status = 0;

        if(!hasAccount(name))
            return -1;

        // Раньше InventoryDB/OrbDB возвращали 1 ("скрыт") любому существующему
        // игроку: /money top был пуст, а /money status игнорировал сохранённый
        // статус. Статус хранится в MiniDB для всех плоских бэкендов.
        if(isFlat())
            return miniStatus(name);

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = table();
                Integer found = run.query(c, "SELECT status FROM " + t + " WHERE username=?", returnStatus, name.toLowerCase(Locale.US));
                if (found != null)
                    status = found.intValue();
            } catch (SQLException ex) {
                Common.warn("[iCo] Error issueing SQL query: " + ex);
            } finally {
                DbUtils.close(c);
            }
        } catch (SQLException ex) {
            Common.warn("[iCo] Database Error: " + ex);
        }

        return status;
    }

    static void setStatus(String name, int status) {
        if(!hasAccount(name))
            return;

        if(useMiniDB()) {
            database.setArgument(name, "status", status);
            database.update();

            return;
        }

        if (useInventoryDB() || useOrbDB()) {
            if(database.hasIndex(name)) {
                database.setArgument(name, "status", status);
                database.update();
            }

            return;
        }

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = table();
                int update = run.update(c, "UPDATE " + t + " SET status=? WHERE username=?", status, name.toLowerCase(Locale.US));
            } catch (SQLException ex) {
                Common.warn("[iCo] Error issueing SQL query: " + ex);
            } finally {
                DbUtils.close(c);
            }
        } catch (SQLException ex) {
            Common.warn("[iCo] Database Error: " + ex);
        }
    }
}

class MoneyComparator implements Comparator<Account> {
    public int compare(Account a, Account b) {
        // Приведение разности double к int теряло дробную часть и делало
        // разные балансы «равными», ломая контракт Comparator.
        return Double.compare(b.getHoldings().getBalance(), a.getHoldings().getBalance());
    }
}