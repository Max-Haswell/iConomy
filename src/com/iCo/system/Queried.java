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
        public List<String> handle(ResultSet rs) throws SQLException {
            // Handler — singleton: поле accounts делилось между всеми запросами
            // и при параллельном Thrun один список мог вернуться другому потоку.
            List<String> accounts = new ArrayList<String>();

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

    /** Опыт игрока хранится как неотрицательное целое значение int. */
    private static boolean representableOrbBalance(double balance) {
        return Common.isFinite(balance) && balance >= 0.0
                && balance <= Integer.MAX_VALUE && balance == Math.floor(balance);
    }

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

    /**
     * InventoryDB/OrbDB хранят деньги в .dat/опыте — сам носитель удалить
     * нельзя, поэтому удалённый счёт помечается в accounts.mini.
     */
    public static boolean isRemoved(String name) {
        if(!isFlat() || !(useInventoryDB() || useOrbDB()))
            return false;

        return database != null && database.hasIndex(name)
                && argumentInt(database.getArguments(name), "removed", 0) == 1;
    }

    private static void markActive(String name) {
        if(database.hasIndex(name))
            database.setArgument(name, "removed", 0);
    }

    private static void markRemoved(String name) {
        if(database.hasIndex(name)) {
            database.setArgument(name, "removed", 1);
        } else {
            Arguments row = new Arguments(name);
            row.setValue("balance", 0);
            row.setValue("status", 0);
            row.setValue("removed", 1);
            database.addIndex(row.getKey(), row);
        }
    }

    /** Имена из .dat и accounts.mini могут отличаться только регистром. */
    public static List<String> uniqueAccountNames(List<String> names) {
        LinkedHashSet<String> seen = new LinkedHashSet<String>();
        List<String> result = new ArrayList<String>();
        for(String name: names) {
            if(name != null && seen.add(name.toLowerCase(Locale.US)))
                result.add(name);
        }
        return result;
    }

    /** Имя SQL-таблицы из конфига не должно стать инъекцией. */
    public static String safeTableName(String name) {
        return safeTableName(name, true);
    }

    /** Тот же whitelist без записи в лог: для производных имён таблиц. */
    public static String safeTableName(String name, boolean warn) {
        String candidate = name == null ? "" : String.valueOf(name).trim();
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
        if(!Common.isFinite(gain)) gain = 0.0;
        if(!Common.isFinite(loss)) loss = 0.0;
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
        if(!Common.isFinite(amount) || !Common.isFinite(fromBalance)
                || !Common.isFinite(toBalance))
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

            List<String> result = uniqueAccountNames(accounts);
            for(Iterator<String> it = result.iterator(); it.hasNext();)
                if(isRemoved(it.next()))
                    it.remove();
            return result;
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

        return uniqueAccountNames(accounts == null
                ? new ArrayList<String>() : accounts);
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
        total = uniqueAccountNames(total);
        for (Iterator<String> it = total.iterator(); it.hasNext();) {
            String player = it.next();
            if(isRemoved(player))
                continue;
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
        if(name == null || name.trim().isEmpty() || balance == null
                || !Common.isFinite(balance.doubleValue()))
            return false;
        if(iConomy.Database != null && useOrbDB() && !representableOrbBalance(balance.doubleValue())) {
            Common.warn("[iCo] OrbDB принимает только целый баланс опыта от 0 до " + Integer.MAX_VALUE);
            return false;
        }
        if(status == null)
            status = Integer.valueOf(0);
        // Событие создания не должно рассылаться для уже существующего счёта.
        if(hasAccount(name))
            return false;

        // Событие отмены должно срабатывать ДО записи: иначе откат физического
        // баланса удалял счёт и обнулял предыдущие деньги игрока.
        AccountCreation event = new AccountCreation(name);
        fire(event);
        if(event.isCancelled())
            return false;

        boolean created = false;

        if(isFlat()) {
            boolean physical = useInventoryDB() || useOrbDB();
            boolean resurrect = isRemoved(name);
            Player online = iConomy.Server == null ? null : iConomy.Server.getPlayer(name);

            if(!resurrect) {
                if(useOrbDB() && online != null)
                    return false;
                if(useInventoryDB() && inventory.dataExists(name))
                    return false;
            }

            // Проверяем запись ДО снятия метки removed: иначе неудачная
            // очистка инвентаря оставит активный счёт со старыми деньгами.
            boolean physicalCarrier = physical
                    && ((useInventoryDB() && (inventory.dataExists(name) || online != null))
                        || (useOrbDB() && online != null));
            boolean physicalApplied = true;
            if(physicalCarrier) {
                try {
                    if(useInventoryDB())
                        physicalApplied = inventory.setBalance(name, balance);
                    if(useOrbDB() && online != null) {
                        online.setTotalExperience((int) balance.doubleValue());
                        online.setExp(0);
                    }
                } catch (RuntimeException ex) {
                    Common.warn("[iCo] Не удалось записать физический баланс "
                            + name + ": " + ex);
                    physicalApplied = false;
                }
            }
            if(!physicalApplied)
                return false;

            if(resurrect) {
                // Явное повторное создание снимает метку удаления.
                markActive(name);
                database.setArgument(name, "balance", balance);
                database.setArgument(name, "status", status);
            } else {
                Arguments Row = new Arguments(name);
                Row.setValue("balance", balance);
                Row.setValue("status", status);
                database.addIndex(Row.getKey(), Row);
            }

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

        return created;
    }

    static boolean removeAccount(String name) {
        return removeAccount(name, true);
    }

    private static boolean removeAccount(String name, boolean announce) {
        if(name == null || name.trim().isEmpty())
            return false;

        Boolean removed = false;

        if(announce) {
            AccountRemoval event = new AccountRemoval(name);
            fire(event);
            if(event.isCancelled())
                return false;
        }

        if(isFlat()) {
            boolean physical = useInventoryDB() || useOrbDB();
            if(physical) {
                boolean cleared = true;
                if(useInventoryDB() && (inventory.dataExists(name) || iConomy.Server.getPlayer(name) != null))
                    cleared = inventory.setBalance(name, 0);

                // Метку удаления нельзя ставить, пока физические деньги остались.
                if(!cleared)
                    return false;

                if(useOrbDB()) {
                    Player player = iConomy.Server.getPlayer(name);
                    if(player != null) {
                        player.setTotalExperience(0);
                        player.setExp(0);
                    }
                }

                // Без метки hasAccount() сразу видел бы .dat/опыт и счёт
                // «воскресал»: /money remove сообщал об успехе, но ничего
                // не удалял. Метка живёт в accounts.mini и переживает рестарт.
                markRemoved(name);
                database.update();
                return true;
            }

            if(database.hasIndex(name)) {
                database.removeIndex(name);
                removed = true;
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
        if(name == null || name.trim().isEmpty())
            return false;

        Boolean exists = false;

        if(isFlat()) {
            if(isRemoved(name))
                return false;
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
                // SELECT 1 не зависит от наличия/имени суррогатного ключа.
                exists = run.query(c, "SELECT 1 FROM " + t + " WHERE username=?", returnBoolean, name.toLowerCase(Locale.US));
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

    /** Проверенное чтение для физических операций; null при ошибке носителя. */
    public static Double readFlatBalanceChecked(String name) {
        try {
            if(iConomy.Database != null && useInventoryDB()
                    && (inventory.dataExists(name)
                        || (iConomy.Server != null && iConomy.Server.getPlayer(name) != null)))
                return inventory.getBalanceChecked(name);
            double balance = getBalance(name);
            return Common.isFinite(balance) ? Double.valueOf(balance) : null;
        } catch(RuntimeException ex) {
            Common.warn("[iCo] Не удалось проверить баланс " + name + ": " + ex);
            return null;
        }
    }

    static void setBalance(String name, double balance) {
        setBalance(name, balance, "setBalance", true);
    }

    /** Возвращает факт записи для интеграций, которым нельзя сообщать ложный успех. */
    public static boolean setBalanceChecked(String name, double balance) {
        return setBalance(name, balance, "setBalance", true);
    }

    /** Единый снимок для SQL-арифметики; null означает ошибку чтения, а не отсутствие счёта. */
    public static final class SqlBalanceSnapshot {
        public final boolean existed;
        public final double balance;
        SqlBalanceSnapshot(boolean existed, double balance) {
            this.existed = existed;
            this.balance = balance;
        }
    }

    public static SqlBalanceSnapshot readSqlBalanceSnapshot(String name) {
        if(name == null || name.trim().isEmpty() || iConomy.Database == null
                || !iConomy.Database.isSQL()) return null;
        Connection c = null;
        try {
            c = iConomy.Database.getConnection();
            return new QueryRunner().query(c, "SELECT balance FROM " + table() + " WHERE username=?",
                new ResultSetHandler<SqlBalanceSnapshot>() {
                    public SqlBalanceSnapshot handle(ResultSet rs) throws SQLException {
                        if(!rs.next())
                            return new SqlBalanceSnapshot(false, Constants.Nodes.Balance.getDouble());
                        double balance = rs.getDouble(1);
                        if(rs.wasNull() || !Common.isFinite(balance))
                            throw new SQLException("Некорректный SQL-баланс");
                        if(rs.next())
                            throw new SQLException("Дублирующийся SQL-счёт");
                        return new SqlBalanceSnapshot(true, balance);
                    }
                }, name.toLowerCase(Locale.US));
        } catch(SQLException ex) {
            Common.warn("[iCo] Не удалось прочитать SQL-баланс: " + ex);
            return null;
        } finally {
            if(c != null) try { DbUtils.close(c); }
            catch(SQLException ex) { Common.warn("[iCo] Ошибка закрытия соединения: " + ex); }
        }
    }

    /** Одна SQL-запись: при неоднозначном счёте или нескольких строках — откат. */
    private static boolean updateSingleSqlBalance(String name, double balance, Double expected) {
        Connection c = null;
        boolean autocommit = true;
        try {
            c = iConomy.Database.getConnection();
            autocommit = c.getAutoCommit();
            c.setAutoCommit(false);
            QueryRunner run = new QueryRunner();
            String t = table();
            String username = name.toLowerCase(Locale.US);
            Boolean unique = run.query(c, "SELECT username FROM " + t + " WHERE username=?",
                    new ResultSetHandler<Boolean>() {
                        public Boolean handle(ResultSet rs) throws SQLException {
                            return Boolean.valueOf(rs.next() && !rs.next());
                        }
                    }, username);
            if(!unique.booleanValue()) {
                c.rollback();
                return false;
            }
            int count = expected == null
                    ? run.update(c, "UPDATE " + t + " SET balance=? WHERE username=?", balance, username)
                    : run.update(c, "UPDATE " + t + " SET balance=? WHERE username=? AND balance=?", balance, username, expected);
            if(count != 1) {
                c.rollback();
                return false;
            }
            c.commit();
            return true;
        } catch(SQLException ex) {
            Common.warn("[iCo] Ошибка изменения SQL-баланса: " + ex);
            if(c != null) try { c.rollback(); } catch(SQLException ignored) { }
            return false;
        } finally {
            if(c != null) {
                try { c.setAutoCommit(autocommit); } catch(SQLException ignored) { }
                try { DbUtils.close(c); }
                catch(SQLException ex) { Common.warn("[iCo] Ошибка закрытия соединения: " + ex); }
            }
        }
    }

    /** SQL CAS: не затирает баланс, изменённый после чтения вызывающим кодом. */
    public static boolean compareAndSetSqlBalance(String name, double expected, double balance) {
        if(name == null || name.trim().isEmpty() || !Common.isFinite(expected)
                || !Common.isFinite(balance) || iConomy.Database == null
                || !iConomy.Database.isSQL())
            return false;
        boolean changed = updateSingleSqlBalance(name, balance, Double.valueOf(expected));
        if(changed) {
            fire(new HoldingsSet(name, balance));
            logBalanceChange("setBalance", name, expected, balance);
        }
        return changed;
    }

    /** Математическая операция: CAS существующей записи или конкурентно безопасный INSERT. */
    static boolean applySqlSnapshot(String name, double expected, double balance, boolean existed) {
        if(iConomy.Database == null || !iConomy.Database.isSQL()
                || name == null || name.trim().isEmpty()
                || !Common.isFinite(expected) || !Common.isFinite(balance))
            return false;
        if(existed)
            return compareAndSetSqlBalance(name, expected, balance);
        // Не заменять INSERT на setBalanceChecked: между проверкой и записью
        // другой поток может создать счёт с другим балансом.
        if(!createAccount(name, balance, 0))
            return false;
        fire(new HoldingsSet(name, balance));
        logBalanceChange("setBalance", name, expected, balance);
        return true;
    }

    /** Изменение баланса без отдельной записи в журнал (журнал пишет вызывающий). */
    static boolean setBalanceQuietly(String name, double balance) {
        return setBalance(name, balance, "setBalance", false);
    }

    private static boolean setBalance(String name, double balance, String where, boolean log) {
        // Публичное API (Vault, AccountStorage, /money set) попадает сюда минуя
        // Holdings.math(): неконечное число испортило бы всю экономику сервера.
        if(!Common.isFinite(balance)) {
            Common.warn("[iCo] Попытка записать неконечный баланс " + name + ": " + balance);
            return false;
        }

        if(iConomy.Database != null && useOrbDB() && !representableOrbBalance(balance)) {
            Common.warn("[iCo] OrbDB принимает только целый баланс опыта от 0 до " + Integer.MAX_VALUE);
            return false;
        }

        double original = 0.0;
        boolean logging = log && Constants.Nodes.Logging.getBoolean();
        if(logging)
            original = getBalance(name);

        boolean changed = false;

        if(!hasAccount(name)) {
            changed = createAccount(name, balance, 0);
            if(!changed)
                return false;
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
                    gainer.setTotalExperience((int) balance);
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
            changed = updateSingleSqlBalance(name, balance, null);
        }

        if(changed) {
            fire(new HoldingsSet(name, balance));
            if(logging)
                logBalanceChange(where, name, original, balance);
        }
        return changed;
    }

    /** Best-effort откат: не перезаписывать баланс, уже изменённый третьей стороной. */
    private static boolean restoreFlatBalance(String name, double original, double attempted) {
        try {
            if(!hasAccount(name)) return false;
            Double checked = readFlatBalanceChecked(name);
            if(checked == null) return false;
            double current = checked.doubleValue();
            if(Double.compare(current, original) == 0) return true;
            if(Double.compare(current, attempted) != 0) return false;
            return setBalanceQuietly(name, original);
        } catch(RuntimeException ex) {
            Common.warn("[iCo] Не удалось откатить баланс " + name + ": " + ex);
            return false;
        }
    }

    /**
     * Перевод между счетами для /money pay. SQL использует транзакцию,
     * плоские и физические хранилища — только попытку отката при ошибке.
     * События HoldingsUpdate позволяют сторонним плагинам отменить операцию.
     */
    public static boolean transfer(String from, String to, double amount) {
        if (from == null || to == null || from.equalsIgnoreCase(to))
            return false;
        if (Double.isInfinite(amount) || Double.isNaN(amount) || amount <= 0.0)
            return false;
        double fromBalance;
        double toBalance;
        if(iConomy.Database != null && iConomy.Database.isSQL()) {
            SqlBalanceSnapshot source = readSqlBalanceSnapshot(from);
            SqlBalanceSnapshot destination = readSqlBalanceSnapshot(to);
            if(source == null || destination == null || !source.existed || !destination.existed)
                return false;
            fromBalance = source.balance;
            toBalance = destination.balance;
        } else {
            if (!hasAccount(from) || !hasAccount(to))
                return false;
            Double source = readFlatBalanceChecked(from);
            Double destination = readFlatBalanceChecked(to);
            if(source == null || destination == null) return false;
            fromBalance = source.doubleValue();
            toBalance = destination.doubleValue();
        }
        if (fromBalance < amount)
            return false;

        double projected = toBalance + amount;
        if (Double.isInfinite(projected) || Double.isNaN(projected))
            return false;

        HoldingsUpdate debit = new HoldingsUpdate(from, fromBalance, fromBalance - amount, amount);
        HoldingsUpdate credit = new HoldingsUpdate(to, toBalance, projected, amount);
        // Прямой callEvent падал при вызове из асинхронного плагина и в
        // утилитах без сервера; общий fire() проверяет главный поток.
        fire(debit);
        if (debit.isCancelled())
            return false;
        fire(credit);
        if (credit.isCancelled())
            return false;

        // Событие могло изменить сумму: записываем фактические значения.
        double fromEnding = debit.getBalance();
        double toEnding = credit.getBalance();
        double movedFrom = fromBalance - fromEnding;
        double movedTo = toEnding - toBalance;
        if(!Common.isFinite(fromEnding) || !Common.isFinite(toEnding)
                || fromEnding < 0.0 || toEnding < 0.0
                || fromEnding > fromBalance || toEnding < toBalance
                || movedFrom <= 0.0 || movedTo <= 0.0
                || Math.abs(movedFrom - movedTo) > 0.000000001)
            return false;

        // Сумма после обработчиков событий: именно она списана и зачислена.
        double effective = movedFrom;

        if (isFlat()) {
            // Проверить оба результата до первой записи: иначе дробный опыт
            // отклонится на получателе после уже выполненного списания.
            if(useOrbDB() && (!representableOrbBalance(fromEnding)
                    || !representableOrbBalance(toEnding))) {
                Common.warn("[iCo] Перевод OrbDB отменён: опыт должен быть целым int.");
                return false;
            }
            boolean fromAttempted = false;
            boolean toAttempted = false;
            try {
                // Обработчики событий могли изменить баланс до первой записи.
                Double currentFrom = readFlatBalanceChecked(from);
                Double currentTo = readFlatBalanceChecked(to);
                if(!hasAccount(from) || !hasAccount(to)
                        || currentFrom == null || currentTo == null
                        || Double.compare(currentFrom.doubleValue(), fromBalance) != 0
                        || Double.compare(currentTo.doubleValue(), toBalance) != 0) {
                    Common.warn("[iCo] Перевод отменён: баланс изменился после чтения.");
                    return false;
                }
                fromAttempted = true;
                if(!setBalanceQuietly(from, fromEnding))
                    throw new IllegalStateException("списание отклонено хранилищем");
                toAttempted = true;
                if(!setBalanceQuietly(to, toEnding))
                    throw new IllegalStateException("зачисление отклонено хранилищем");
            } catch (RuntimeException ex) {
                // Даже при исключении запись могла частично примениться.
                // Проверяем каждую сторону независимо и не трогаем ту,
                // запись которой не пытались выполнить.
                boolean fromRestored = !fromAttempted || restoreFlatBalance(from, fromBalance, fromEnding);
                boolean toRestored = !toAttempted || restoreFlatBalance(to, toBalance, toEnding);
                Common.warn("[iCo] Перевод отменён; "
                        + (fromRestored && toRestored ? "балансы восстановлены: " : "проверьте балансы вручную: ") + ex);
                return false;
            }
            logPayment(from, to, fromBalance, toBalance, effective);
            return true;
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
                    + " SET balance = ? WHERE username = ? AND balance = ?",
                    fromEnding, from.toLowerCase(Locale.US), fromBalance);
            if (debited != 1) {
                c.rollback();
                return false;
            }

            int credited = run.update(c, "UPDATE " + t
                    + " SET balance = ? WHERE username = ? AND balance = ?",
                    toEnding, to.toLowerCase(Locale.US), toBalance);
            if (credited != 1) {
                c.rollback();
                return false;
            }

            c.commit();
            logPayment(from, to, fromBalance, toBalance, effective);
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

    static void doInterest(String query, LinkedHashMap<String, HashMap<String, Object>> queries) {
        applyInterest(queries);
    }

    /** SQL-начисление откатывается, если условие затронуло больше одной строки. */
    private static boolean applySqlInterest(String name, double original, double balance) {
        SqlBalanceSnapshot snapshot = readSqlBalanceSnapshot(name);
        if(snapshot == null || !snapshot.existed || Double.compare(snapshot.balance, original) != 0)
            return false;
        Connection c = null;
        boolean autocommit = true;
        try {
            c = iConomy.Database.getConnection();
            autocommit = c.getAutoCommit();
            c.setAutoCommit(false);
            int changed = new QueryRunner().update(c, "UPDATE " + table()
                    + " SET balance = ? WHERE username = ? AND balance = ?",
                    balance, name.toLowerCase(Locale.US), original);
            if(changed != 1) {
                c.rollback();
                return false;
            }
            c.commit();
            return true;
        } catch(SQLException ex) {
            Common.warn("[iCo] Ошибка начисления процентов: " + ex);
            if(c != null) try { c.rollback(); } catch(SQLException ignored) { }
            return false;
        } finally {
            if(c != null) {
                try { c.setAutoCommit(autocommit); } catch(SQLException ignored) { }
                try { DbUtils.close(c); }
                catch(SQLException ex) { Common.warn("[iCo] Ошибка закрытия соединения: " + ex); }
            }
        }
    }

    /** Применяет только не устаревшие начисления и возвращает успешно записанные счета. */
    static List<String> applyInterest(LinkedHashMap<String, HashMap<String, Object>> queries) {
        List<String> applied = new ArrayList<String>();
        if(queries == null) return applied;
        for(java.util.Map.Entry<String, HashMap<String, Object>> entry : queries.entrySet()) {
            String name = entry.getKey();
            HashMap<String, Object> data = entry.getValue();
            if(name == null || data == null || !(data.get("balance") instanceof Number)
                    || !(data.get("original") instanceof Number)) continue;
            double original = ((Number) data.get("original")).doubleValue();
            double balance = ((Number) data.get("balance")).doubleValue();
            try {
                if(!Common.isFinite(original) || !Common.isFinite(balance) || balance < 0.0
                        || !hasAccount(name) || isRemoved(name)) continue;
                boolean changed = false;
                if(isFlat()) {
                    // Проверенное чтение не подменяет ошибку NBT начальным балансом.
                    Double current = readFlatBalanceChecked(name);
                    if(current != null && Double.compare(current.doubleValue(), original) == 0)
                        changed = setBalanceQuietly(name, balance);
                } else {
                    changed = applySqlInterest(name, original, balance);
                }
                if(changed) {
                    applied.add(name);
                    logBalanceChange("Interest", name, original, balance);
                }
            } catch(RuntimeException ex) {
                Common.warn("[iCo] Начисление для " + name + " отклонено: " + ex);
            }
        }
        return applied;
    }

    public static void purgeDatabase() {
        if(isFlat()) {
            // getIndices() возвращает живую карту: удаление при обходе keySet()
            // бросало ConcurrentModificationException на MiniDB (бэкенд по умолчанию).
            for(String index: new ArrayList<String>(database.getIndices().keySet()))
                if(!isRemoved(index)
                        && argumentDouble(database.getArguments(index), "balance",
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
            // Метки удалённых физических счетов должны пережить /money empty.
            List<String> tombstones = new ArrayList<String>();
            for(String index: database.getIndices().keySet())
                if(isRemoved(index))
                    tombstones.add(index);

            for(String index: new ArrayList<String>(database.getIndices().keySet()))
                database.removeIndex(index);

            for(String index: tombstones)
                markRemoved(index);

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
        // Публичный API не должен писать произвольный код: /money top
        // считает скрытым только статус 1.
        if(status != 0 && status != 1)
            status = 0;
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
            } else {
                // У физического счёта может не быть строки в accounts.mini:
                // раньше /money status молча терял новый статус.
                Arguments row = new Arguments(name);
                row.setValue("balance", getBalance(name));
                row.setValue("status", status);
                database.addIndex(row.getKey(), row);
            }
            database.update();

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