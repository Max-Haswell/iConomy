package com.iCo.system;

import com.iCo.Constants;
import com.iCo.IO.InventoryDB;
import com.iCo.iConomy;
import com.iCo.IO.mini.Arguments;
import com.iCo.IO.mini.Mini;
import com.iCo.util.Thrun;
import com.iCo.util.Common;
import com.iCo.system.events.HoldingsUpdate;

import com.iCo.util.org.apache.commons.dbutils.DbUtils;
import com.iCo.util.org.apache.commons.dbutils.QueryRunner;
import com.iCo.util.org.apache.commons.dbutils.ResultSetHandler;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

import org.bukkit.entity.Player;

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

    static List<String> accountList() {
        List<String> accounts = new ArrayList<String>();

        if(useMiniDB() || useInventoryDB() || useOrbDB()) {
            if (useInventoryDB())
                accounts.addAll(inventory.getAllPlayers());

            if (useOrbDB())
                for(Player p: Common.onlinePlayers())
                    accounts.add(p.getName());

            accounts.addAll(database.getIndices().keySet());

            return accounts;
        }

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = Constants.Nodes.DatabaseTable.toString();
                accounts = run.query(c, "SELECT username FROM " + t, returnList);
            } catch (SQLException ex) {
                Common.warn("[iCo] Error issueing SQL query: " + ex);
            } finally {
                DbUtils.close(c);
            }
        } catch (SQLException ex) {
            Common.warn("[iCo] Database Error: " + ex);
        }

        return accounts;
    }

    static List<Account> topAccounts(int amount) {
        Accounts Accounts = new Accounts();
        List<Account> accounts = new ArrayList<Account>();
        List<Account> finals = new ArrayList<Account>();
        List<String> total = new ArrayList<String>();

        if(useMiniDB() || useInventoryDB() || useOrbDB()) {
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
                    String t = Constants.Nodes.DatabaseTable.toString();
                    total = run.query(c, "SELECT username FROM " + t + " WHERE status <> 1 ORDER BY balance DESC LIMIT " + amount, returnList);
                } catch (SQLException ex) {
                    Common.warn("[iCo] Error issueing SQL query: " + ex);
                } finally {
                    DbUtils.close(c);
                }
            } catch (SQLException ex) {
                Common.warn("[iCo] Database Error: " + ex);
            }
        }

        for (Iterator<String> it = total.iterator(); it.hasNext();) {
            String player = it.next();
            if(useMiniDB() || useInventoryDB() || useOrbDB()) {
                accounts.add(Accounts.get(player));
            } else {
                finals.add(new Account(player));
            }
        }
        
        if(useMiniDB() || useInventoryDB() || useOrbDB()) {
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
        Boolean created = false;

        if(useMiniDB() || useInventoryDB() || useOrbDB()) {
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

            return true;
        }

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = Constants.Nodes.DatabaseTable.toString();
                Integer amount = run.update(c, "INSERT INTO " + t + "(username, balance, status) values (?, ?, ?)", name.toLowerCase(Locale.US), balance, status);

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

        return created;
    }

    static boolean removeAccount(String name) {
        Boolean removed = false;

        if(useMiniDB() || useInventoryDB() || useOrbDB()) {
            if(database.hasIndex(name)) {
                database.removeIndex(name);
                database.update();

                return true;
            }

            return false;
        }

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = Constants.Nodes.DatabaseTable.toString();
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

        if(useMiniDB() || useInventoryDB() || useOrbDB()) {
            if(useInventoryDB())
                if (inventory.dataExists(name))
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
                String t = Constants.Nodes.DatabaseTable.toString();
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

        if(useMiniDB() || useInventoryDB() || useOrbDB()) {
            if(useInventoryDB())
                if(inventory.dataExists(name))
                    return inventory.getBalance(name);

            if(useOrbDB()) {
                Player player = iConomy.Server.getPlayer(name);
                if(player != null)
                    return player.getTotalExperience();
            }

            if(database.hasIndex(name)) {
                Arguments entry = database.getArguments(name);
                if (entry != null && entry.hasKey("balance"))
                    return entry.getDouble("balance");
            }

            return balance;
        }

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = Constants.Nodes.DatabaseTable.toString();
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
        double original = 0.0, gain = 0.0, loss = 0.0;

        if(Constants.Nodes.Logging.getBoolean()) {
            original = getBalance(name);
            gain = balance - original;
            loss = original - balance;
        }

        if(!hasAccount(name)) {
            createAccount(name, balance, 0); 
            
            if(Constants.Nodes.Logging.getBoolean()) {
                if(gain < 0.0) gain = 0.0;
                if(loss < 0.0) loss = 0.0;

                Transactions.insert(
                    new Transaction(
                        "setBalance", "System", name
                    ).
                    setFromBalance(original).
                    setToBalance(balance).
                    setGain(gain).
                    setLoss(loss).
                    setSet(balance)
                );
            }

            return;
        }

        if(useMiniDB() || useInventoryDB() || useOrbDB()) {
            if(useInventoryDB())
                if(inventory.dataExists(name)) {
                    inventory.setBalance(name, balance); return;
                }

            if (useOrbDB()) {
                Player gainer = iConomy.Server.getPlayer(name);

                if(gainer != null) {
                    // Раньше разница баланса отрабатывалась по одному очку
                    // за итерацию (миллионы итераций = зависший сервер) и
                    // портила шкалу опыта: setExp() принимает 0..1, а не 1..N.
                    long rounded = Math.round(Math.max(0.0, balance));
                    int total = (int) Math.min(rounded, (long) Integer.MAX_VALUE);
                    gainer.setTotalExperience(total);
                    gainer.setExp(0);
                }

                return;
            }

            if(database.hasIndex(name)) {
                database.setArgument(name, "balance", balance);
                database.update();
            }


            return;
        }

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = Constants.Nodes.DatabaseTable.toString();
                int update = run.update(c, "UPDATE " + t + " SET balance=? WHERE username=?", balance, name.toLowerCase(Locale.US));
            } catch (SQLException ex) {
                Common.warn("[iCo] Error issueing SQL query: " + ex);
            } finally {
                DbUtils.close(c);
            }
        } catch (SQLException ex) {
            Common.warn("[iCo] Database Error: " + ex);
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
        iConomy.Server.getPluginManager().callEvent(debit);
        iConomy.Server.getPluginManager().callEvent(credit);
        if (debit.isCancelled() || credit.isCancelled())
            return false;

        if (useMiniDB() || useInventoryDB() || useOrbDB()) {
            try {
                setBalance(from, fromBalance - amount);
                setBalance(to, toEnding);
                return true;
            } catch (RuntimeException ex) {
                // Откат обоих балансов: частичный перевод недопустим.
                setBalance(from, fromBalance);
                setBalance(to, toBalance);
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
            String t = Constants.Nodes.DatabaseTable.toString();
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
            } else if(useMiniDB()) {
                if(!hasAccount(name))
                    continue;

                database.setArgument(name, "balance", balance);
                database.update();
            } else if(useInventoryDB()) {
                if(inventory.dataExists(name))
                    inventory.setBalance(name, balance);
                else if(database.hasIndex(name)) {
                    database.setArgument(name, "balance", balance);
                    database.update();
                }
            } else if(useOrbDB()) {
                if(!hasAccount(name))
                    continue;

                Player gainer = iConomy.Server.getPlayer(name);

                if(gainer != null)
                    setBalance(name, balance);
            }

            if(Constants.Nodes.Logging.getBoolean()) {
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
        if(useMiniDB() || useInventoryDB() || useOrbDB()) {
            // getIndices() возвращает живую карту: удаление при обходе keySet()
            // бросало ConcurrentModificationException на MiniDB (бэкенд по умолчанию).
            for(String index: new ArrayList<String>(database.getIndices().keySet()))
                if(database.getArguments(index).getDouble("balance") == Constants.Nodes.Balance.getDouble())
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
                        String t = Constants.Nodes.DatabaseTable.toString();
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
        if(useMiniDB() || useInventoryDB() || useOrbDB()) {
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
                        String t = Constants.Nodes.DatabaseTable.toString();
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

        if(useMiniDB()) {
            Arguments entry = database.getArguments(name);
            return (entry != null && entry.hasKey("status")) ? entry.getInteger("status") : 0;
        }

        if (useInventoryDB()) 
            return (inventory.dataExists(name)) ? 1 : (database.hasIndex(name)) ? database.getArguments(name).getInteger("status") : 0;

        if (useOrbDB())
            return (iConomy.Server.getPlayer(name) != null) ? 1 : (database.hasIndex(name)) ? database.getArguments(name).getInteger("status") : 0;

        try {
            QueryRunner run = new QueryRunner();
            Connection c = iConomy.Database.getConnection();

            try{
                String t = Constants.Nodes.DatabaseTable.toString();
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
                String t = Constants.Nodes.DatabaseTable.toString();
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