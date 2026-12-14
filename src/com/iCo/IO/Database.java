package com.iCo.IO;

import com.iCo.Constants;
import com.iCo.IO.exceptions.MissingDriver;
import com.iCo.iConomy;
import com.iCo.util.Common;
import com.iCo.IO.mini.Mini;
import com.iCo.util.org.apache.commons.dbutils.DbUtils;
import com.iCo.util.org.apache.commons.dbutils.QueryRunner;
import com.iCo.util.org.apache.commons.dbutils.ResultSetHandler;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;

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

    public Database(String type, String url, String username, String password) throws MissingDriver {
        this.type = type;
        this.url = "jdbc:" + url;
        this.username = username;
        this.password = password;
        
        if(Common.matches(
                type,
                "itemdb", "item", "items", "inventory", "invdb", "inventorydb",
                "flatfile", "ff", "mini", "minidb", "flat",
                "orbdb", "orb", "exp", "xp", "xpdb", "expdb"
            )
        )
            return;
        
        String[] candidates = driverClasses(type);
        if(candidates.length == 0)
            return;

        driver = candidates[0];

        if(!loadDriverFor(type))
            throw new MissingDriver("JDBC-драйвер для " + type
                    + " не найден. Драйверы H2/SQLite/MySQL/PostgreSQL упакованы в JAR iConomy;"
                    + " проверьте целостность файла плагина.");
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

    /** Регистрирует первый доступный драйвер для типа БД. */
    public static boolean loadDriverFor(String type) {
        for(String className : driverClasses(type))
            if(DbUtils.loadDriver(className))
                return true;

        return false;
    }

    public Connection getConnection() throws SQLException {
        return (username.isEmpty() && password.isEmpty()) ? DriverManager.getConnection(url) : DriverManager.getConnection(url, username, password);
    }
    
    ResultSetHandler<Boolean> returnBoolean = new ResultSetHandler<Boolean>() {
        public Boolean handle(ResultSet rs) {
            try {
                rs.next();
            } catch (SQLException ex) {
                return false;
            }
            
            return true;
        }
    };

    public boolean tableExists(String table) {
        boolean exists = false;

        try {
            Connection conn = getConnection();
            QueryRunner run = new QueryRunner();

            try {
                String t = Constants.Nodes.DatabaseTable.toString();
                exists = run.query(conn, "SELECT id FROM " + table, returnBoolean);
            }  finally {
                DbUtils.close(conn);
            }
        } catch (SQLException e) {
            exists = false;
        }

        return exists;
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
        if(!Common.matches(
                type,
                "itemdb", "item", "items", "inventory", "invdb", "inventorydb",
                "flatfile", "ff", "mini", "minidb", "flat",
                "orbdb", "orb", "exp", "xp", "xpdb", "expdb"
            )
        )
            return true;

        return false;
    }

    public Mini getDatabase() {
        if(!Common.matches(
                type,
                "itemdb", "item", "items", "inventory", "invdb", "inventorydb",
                "flatfile", "ff", "mini", "minidb", "flat",
                "orbdb", "orb", "exp", "xp", "xpdb", "expdb"
            )
        )
            return null;

        return new Mini(iConomy.directory.getPath(), "accounts.mini");
    }

    public Mini getTransactionDatabase() {
        if(!Common.matches(
                type,
                "itemdb", "item", "items", "inventory", "invdb", "inventorydb",
                "flatfile", "ff", "mini", "minidb", "flat",
                "orbdb", "orb", "exp", "xp", "xpdb", "expdb"
            )
        )
            return null;

        return new Mini(iConomy.directory.getPath(), "transactions.mini");
    }
    
    public InventoryDB getInventoryDatabase() {
        if(!Common.matches(
                type,
                "itemdb", "item", "items", "inv", "inventory", "invdb", "inventorydb"
            )
        )
            return null;
        
        return new InventoryDB();
    }
}