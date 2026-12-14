package com.iCo.IO;

import com.iCo.Constants;
import com.iCo.IO.exceptions.MissingDriver;
import com.iCo.iConomy;
import com.iCo.util.Common;
import com.iCo.IO.mini.Mini;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.commons.dbutils.DbUtils;
import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;

/**
 * Controls access and database types
 * 
 * @author Nijikokun
 */
public class Database {
    public static enum Type { OrbDB, MiniDB, InventoryDB, MySQL, SQLite, Postgre, H2DB };
    private String type;
    private String driver;
    private String url;
    private String username, password;
    /** Пул соединений для SQL-бэкендов; плоские хранилища работают напрямую с файлами. */
    private HikariDataSource pool;
    /** Один Mini на файл: несколько экземпляров перезаписывали бы чужие правки. */
    private Mini flatDatabase;
    private Mini transactionDatabase;
    private InventoryDB inventoryDatabase;

    public Database(String type, String url, String username, String password) throws MissingDriver {
        this.type = type;
        this.url = jdbcUrl(url);
        this.username = username == null ? "" : username;
        this.password = password == null ? "" : password;
        
        // Один источник истины: getType() неизвестный тип превращает в MiniDB,
        // поэтому и драйвер не ищем, и соединение SQL не открываем.
        if(!isSQL())
            return;
        
        if(driverClasses(type).length == 0)
            return;

        // Hikari должен получить РЕАЛЬНО загруженный класс: для старого
        // Connector/J это com.mysql.jdbc.Driver, а не com.mysql.cj.jdbc.Driver.
        String resolved = availableDriverClass(type);
        if(resolved == null)
            throw new MissingDriver("JDBC-драйвер для " + type
                    + " не найден. Драйверы H2/SQLite/MySQL/PostgreSQL упакованы в JAR iConomy;"
                    + " проверьте целостность файла плагина.");
        driver = resolved;

        HikariConfig config = new HikariConfig();
        config.setPoolName("iConomy-" + type);
        config.setJdbcUrl(this.url);
        config.setUsername(this.username);
        config.setPassword(this.password);
        config.setDriverClassName(driver);
        config.setMaximumPoolSize(4);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(10000L);
        // Не подключаемся к БД в конструкторе: старое поведение было ленивым,
        // а временная недоступность MySQL не должна ронять загрузку плагина.
        config.setInitializationFailTimeout(-1L);
        this.pool = new HikariDataSource(config);
    }

    /** URL из Config.yml может уже содержать jdbc:; не удваиваем префикс. */
    public static String jdbcUrl(String url) {
        String candidate = url == null ? "" : url.trim();
        if(candidate.isEmpty())
            return "";
        if(candidate.toLowerCase(Locale.US).startsWith("jdbc:"))
            return candidate;
        return "jdbc:" + candidate;
    }

    /**
     * Имена классов JDBC-драйверов для указанного типа БД.
     * Connector/J 8 называет драйвер {@code com.mysql.cj.jdbc.Driver},
     * но старые конфигурации и сторонний код используют {@code com.mysql.jdbc.Driver}.
     */
    public static String[] driverClasses(String type) {
        if(Common.matches(type, "mysql", "mysqldb"))
            return new String[] { "com.mysql.cj.jdbc.Driver", "com.mysql.jdbc.Driver" };

        if(Common.matches(type, "h2", "h2db", "h2sql"))
            return new String[] { "org.h2.Driver" };

        if(Common.matches(type, "postgresql", "postgre", "postgredb"))
            return new String[] { "org.postgresql.Driver" };

        if(Common.matches(type, "sqlite", "sqlite2", "sqlite3", "sqlitedb"))
            return new String[] { "org.sqlite.JDBC" };

        return new String[0];
    }

    /** Возвращает первый реально загрузившийся класс драйвера. */
    public static String availableDriverClass(String type) {
        for(String className : driverClasses(type))
            try {
                if(DbUtils.loadDriver(className))
                    return className;
            } catch (LinkageError | RuntimeException ex) {
                Common.warn("[iCo] JDBC-драйвер " + className
                        + " загрузился с ошибкой: " + ex);
            }
        return null;
    }

    /** Регистрирует первый доступный драйвер для типа БД. */
    public static boolean loadDriverFor(String type) {
        return availableDriverClass(type) != null;
    }

    public Connection getConnection() throws SQLException {
        if(pool != null)
            return pool.getConnection();

        return (username.isEmpty() && password.isEmpty())
                ? DriverManager.getConnection(url)
                : DriverManager.getConnection(url, username, password);
    }

    /** Закрывает пул и кэши плоских БД при выключении; повторный вызов безопасен. */
    public synchronized void close() {
        flatDatabase = null;
        transactionDatabase = null;
        inventoryDatabase = null;

        if(pool == null)
            return;

        pool.close();
        pool = null;
    }
    
    /**
     * Для tableExists() важен сам факт успешного разбора SELECT: пустая таблица
     * существует, поэтому результат rs.next() намеренно не используется.
     */
    ResultSetHandler<Boolean> querySucceeded = new ResultSetHandler<Boolean>() {
        public Boolean handle(ResultSet rs) {
            try {
                rs.next();
            } catch (SQLException ex) {
                return Boolean.FALSE;
            }

            return Boolean.TRUE;
        }
    };

    public boolean tableExists(String table) {
        // Имя приходит из конфигурации: до SQL его проверяет тот же whitelist,
        // что и основную таблицу счетов.
        if(!com.iCo.system.Queried.safeTableName(table, false).equals(table))
            return false;

        boolean exists = false;

        try {
            Connection conn = getConnection();
            QueryRunner run = new QueryRunner();

            try {
                // WHERE 1=0: не сканируем таблицу и не требуем колонку id
                // (её может не быть в унаследованных схемах).
                exists = run.query(conn, "SELECT 1 FROM " + table + " WHERE 1=0",
                        querySucceeded).booleanValue();
            }  finally {
                DbUtils.close(conn);
            }
        } catch (SQLException e) {
            exists = false;
        }

        return exists;
    }

    /** Проверка наличия колонки нужна для миграции схемы (uuid). */
    public boolean columnExists(String table, String column) {
        if(!isSQL())
            return true;
        if(!com.iCo.system.Queried.safeTableName(table).equals(table))
            return false;
        if(column == null || !column.matches("[A-Za-z_][A-Za-z0-9_]*"))
            return false;

        try {
            Connection conn = getConnection();
            try {
                // Запрос не должен возвращать строки: важен только успешный
                // разбор SQL с указанной колонкой. returnBoolean здесь не
                // подходит — он всегда вернёт false для WHERE 1=0.
                ResultSetHandler<Boolean> present = new ResultSetHandler<Boolean>() {
                    public Boolean handle(ResultSet rs) {
                        return Boolean.TRUE;
                    }
                };
                new QueryRunner().query(conn,
                        "SELECT " + column + " FROM " + table + " WHERE 1=0", present);
                return true;
            } catch (SQLException ex) {
                return false;
            } finally {
                try { DbUtils.close(conn); } catch (SQLException ignored) { }
            }
        } catch (SQLException ex) {
            return false;
        }
    }

    public Type getType() {
        return getType(this.type);
    }

    public static Type getType(String type) {
        if(Common.matches(type, "flatfile", "ff", "mini", "minidb", "flat"))
            return Type.MiniDB;
        
        if(Common.matches(type, "itemdb", "item", "items", "inv", "inventory", "invdb", "inventorydb"))
            return Type.InventoryDB;

        if(Common.matches(type, "orbdb", "orb", "exp", "xp", "xpdb", "expdb"))
            return Type.OrbDB;

        if(Common.matches(type, "mysql", "mysqldb"))
            return Type.MySQL;

        if(Common.matches(type, "h2", "h2db", "h2sql"))
            return Type.H2DB;

        if(Common.matches(type, "postgresql", "postgre", "postgredb"))
            return Type.Postgre;

        if(Common.matches(type, "sqlite", "sqlite2", "sqlite3", "sqlitedb"))
            return Type.SQLite;

        return Type.MiniDB;
    }

    public boolean isSQL() {
        switch (getType()) {
            case MySQL:
            case SQLite:
            case Postgre:
            case H2DB:
                return true;
            default:
                return false;
        }
    }

    public synchronized Mini getDatabase() {
        if(isSQL())
            return null;

        if(flatDatabase == null)
            flatDatabase = new Mini(iConomy.directory.getPath(), "accounts.mini");
        return flatDatabase;
    }

    public synchronized Mini getTransactionDatabase() {
        if(isSQL())
            return null;

        // Раньше каждый insert создавал новый Mini: два экземпляра читали
        // один файл и последний перезаписывал записи первого (lost update).
        if(transactionDatabase == null)
            transactionDatabase = new Mini(iConomy.directory.getPath(), "transactions.mini");
        return transactionDatabase;
    }
    
    public synchronized InventoryDB getInventoryDatabase() {
        if(getType() != Type.InventoryDB)
            return null;

        // Один экземпляр на плагин: dataDir неизменен, а создание при каждом
        // обращении к балансу только перечитывало getWorlds().get(0).
        if(inventoryDatabase == null)
            inventoryDatabase = new InventoryDB();
        return inventoryDatabase;
    }
}