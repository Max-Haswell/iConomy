package com.iCo;

import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.logging.Logger;

import com.iCo.command.Handler;
import com.iCo.command.Parser;
import com.iCo.command.exceptions.InvalidUsage;
import com.iCo.handlers.*;
import com.iCo.IO.Database;
import com.iCo.IO.exceptions.MissingDriver;
import com.iCo.listeners.players;
import com.iCo.system.Account;
import com.iCo.system.AccountStorage;
import com.iCo.system.Accounts;
import com.iCo.system.Holdings;
import com.iCo.system.Interest;
import com.iCo.system.Queried;
import com.iCo.system.QueriedStorage;
import com.iCo.util.Common;
import com.iCo.util.Messaging;
import com.iCo.util.Template;
import com.iCo.util.Thrun;
import com.iCo.util.VaultBridge;
import org.apache.commons.dbutils.DbUtils;
import org.apache.commons.dbutils.QueryRunner;
import org.apache.commons.dbutils.ResultSetHandler;

import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * iCo by Team iCo
 *
 * @copyright Copyright Nexua LLC (C) 2015
 * @author Nijikokun <nijikokun@gmail.com>
 * @author SpaceManiac
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 2 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
public class iConomy extends JavaPlugin {
    public PluginDescriptionFile info;
    public PluginManager manager;

    /** Текущий экземпляр плагина для сервисов, планировщика и публичного API. */
    public static iConomy plugin;
    private static Accounts Accounts = new Accounts();
    public Parser Commands = new Parser();

    public static boolean TerminalSupport = true;
    public static File directory;
    public static Database Database;
    public static Server Server;
    /** Начисление процентов идёт через планировщик Bukkit в главном потоке. */
    public static BukkitTask InterestTask;
    /** Логгер плагина: сообщения попадают в server.log ядра, а не в stdout. */
    public static Logger log;

    public static iConomy getPlugin() {
        return plugin;
    }

    public static Accounts getAccounts() {
        return Accounts;
    }

    /** Каждое сообщение получает собственный контекст шаблона. */
    public static Template newTemplate() {
        return new Template(directory.getPath(), "Template.yml");
    }

    public void onEnable() {
        final long startTime = System.nanoTime();

        // Логгер нужен до любой работы с конфигурацией и БД.
        log = getLogger();

        // /reload: восстанавливаем ВСЁ, что раньше обнулялось в onDisable.
        plugin = this;
        Accounts = new Accounts();
        Commands = new Parser();
        TerminalSupport = true;
        Queried.reset();

        try {
            Server = getServer();
            manager = getServer().getPluginManager();
            info = getDescription();

            directory = getDataFolder();
            if(!directory.exists() && !directory.mkdirs())
                log.warning("Не удалось создать каталог плагина: " + directory);

            Common.extract("Config.yml", "Template.yml");
            Constants.load(new File(directory, "Config.yml"));
            // Обёртки com.iCo6.* делегируют в эти же узлы, поэтому LWC видит
            // актуальные названия валюты без отдельной инициализации.
            // /reload: сбрасываем кэш разобранного YAML, чтобы правки шаблонов
            // администратором подхватились без перезапуска ядра.
            Template.clearCache();
            Template startupTemplate = new Template(directory.getPath(), "Template.yml");

            // Upgrade Template to 6.0.9b
            LinkedHashMap<String, String> nodes = new LinkedHashMap<String, String>();
            nodes.put("top.opening", "<green>-----[ <white>Wealthiest Accounts <green>]-----");
            nodes.put("top.item", "<gray>+i. <green>+name <gray>- <white>+amount");

            try {
                startupTemplate.update(nodes);
            } catch (IOException ex) {
                Common.warn("Не удалось обновить Template.yml: " + ex.getMessage());
            }

            // JDBC-драйверы упакованы в JAR. Раньше плагин качал их по HTTP
            // с мёртвого mirror.nexua.org в ./lib, но PluginClassLoader ядра
            // HaswellCore не добавляет ./lib в classpath, а само ядро библиотеки
            // не скачивает. Сетевых загрузок при старте больше нет.

            // Setup Commands
            Commands.add("/money +name", new Money(this));
            Commands.setPermission("money", "iConomy.holdings");
            Commands.setPermission("money+", "iConomy.holdings.others");
            Commands.setHelp("money", new String[] { "", "Check your balance." });
            Commands.setHelp("money+", new String[] { " [name]", "Check others balance." });

            Commands.add("/money -h|?|help +command", new Help(this));
            Commands.setPermission("help", "iConomy.help");
            Commands.setHelp("help", new String[] { " (command)", "For Help & Information." });

            Commands.add("/money -t|top", new Top(this));
            Commands.setPermission("top", "iConomy.top");
            Commands.setHelp("top", new String[] { "", "View top economical accounts." });

            Commands.add("/money -p|pay +name +amount:empty", new Payment(this));
            Commands.setPermission("pay", "iConomy.payment");
            Commands.setHelp("pay", new String[] { " [name] [amount]", "Send money to others." });

            Commands.add("/money -c|create +name", new Create(this));
            Commands.setPermission("create", "iConomy.accounts.create");
            Commands.setHelp("create", new String[] { " [name]", "Create an account." });

            Commands.add("/money -r|remove +name", new Remove(this));
            Commands.setPermission("remove", "iConomy.accounts.remove");
            Commands.setHelp("remove", new String[] { " [name]", "Remove an account." });

            Commands.add("/money -g|give +name +amount:empty", new Give(this));
            Commands.setPermission("give", "iConomy.accounts.give");
            Commands.setHelp("give", new String[] { " [name] [amount]", "Give money." });

            Commands.add("/money -take +name +amount:empty", new Take(this));
            Commands.setPermission("take", "iConomy.accounts.take");
            Commands.setHelp("take", new String[] { " [name] [amount]", "Take money." });

            Commands.add("/money -s|set +name +amount:empty", new Set(this));
            Commands.setPermission("set", "iConomy.accounts.set");
            Commands.setHelp("set", new String[] { " [name] [amount]", "Set account balance." });

            Commands.add("/money -u|status +name +status:empty", new Status(this));
            Commands.setPermission("status", "iConomy.accounts.status");
            Commands.setPermission("status+", "iConomy.accounts.status.set");
            Commands.setHelp("status", new String[] { " [name] (status)", "Check/Set account status." });

            Commands.add("/money -x|purge", new Purge(this));
            Commands.setPermission("purge", "iConomy.accounts.purge");
            Commands.setHelp("purge", new String[] { "", "Purge all accounts with initial holdings." });

            Commands.add("/money -e|empty", new Empty(this));
            Commands.setPermission("empty", "iConomy.accounts.empty");
            Commands.setHelp("empty", new String[] { "", "Empty database of accounts." });

            // Setup Database.
            try {
                Database = new Database(
                    Constants.Nodes.DatabaseType.toString(),
                    Constants.Nodes.DatabaseUrl.toString(),
                    Constants.Nodes.DatabaseUsername.toString(),
                    Constants.Nodes.DatabasePassword.toString()
                );

                if(Database.isSQL()) {
                    String table = Queried.safeTableName(Constants.Nodes.DatabaseTable.toString());
                    if(!Database.tableExists(table)) {
                        String SQL = Common.resourceToString("SQL/Core/Create-Table-" + Database.getType().toString().toLowerCase(Locale.US) + ".sql");

                        // Неизвестный тип БД в Config.yml раньше давал
                        // String.format(null, ...) и падение при включении плагина.
                        if (SQL == null) {
                            Common.warn("[iCo] Нет SQL-сценария для типа БД " + Database.getType()
                                    + ": таблица не создана, проверьте System.Database.Type.");
                        } else {
                            SQL = String.format(SQL, table);

                            try {
                                QueryRunner schemaRun = new QueryRunner();
                                Connection schemaConn = iConomy.Database.getConnection();

                                try{
                                    schemaRun.update(schemaConn, SQL);
                                } catch (SQLException ex) {
                                    Common.warn("[iCo] Ошибка создания таблицы: " + ex);
                                } finally {
                                    DbUtils.close(schemaConn);
                                }
                            } catch (SQLException ex) {
                                Common.warn("[iCo] Ошибка подключения к БД: " + ex);
                            }
                        }
                    }

                    // Миграция существующих SQL-баз: колонка uuid появилась в v7.15.
                    if(!Database.columnExists(table, "uuid")) {
                        String migration = Common.resourceToString("SQL/Core/Migrate-Add-UUID.sql");
                        if(migration != null) {
                            try {
                                QueryRunner migrationRun = new QueryRunner();
                                Connection migrationConn = iConomy.Database.getConnection();
                                try {
                                    migrationRun.update(migrationConn, String.format(migration, table));
                                } catch (SQLException ex) {
                                    Common.warn("[iCo] Ошибка миграции uuid: " + ex);
                                } finally {
                                    DbUtils.close(migrationConn);
                                }
                            } catch (SQLException ex) {
                                Common.warn("[iCo] Ошибка подключения к БД: " + ex);
                            }
                        }
                    }

                    // Логирование транзакций на SQL-бэкендах раньше молча
                    // отключалось: таблицы для записей просто не существовало.
                    String txTable = com.iCo.system.Transactions.transactionTable();
                    if(!Database.tableExists(txTable)) {
                        String txSQL = Common.resourceToString("SQL/Core/Create-Table-transactions.sql");

                        if(txSQL == null) {
                            Common.warn("[iCo] Нет SQL-сценария для таблицы транзакций " + txTable);
                        } else {
                            txSQL = String.format(txSQL, txTable);
                            try {
                                QueryRunner txRun = new QueryRunner();
                                Connection txConn = iConomy.Database.getConnection();
                                try {
                                    txRun.update(txConn, txSQL);
                                } catch (SQLException ex) {
                                    Common.warn("[iCo] Ошибка создания таблицы транзакций: " + ex);
                                } finally {
                                    DbUtils.close(txConn);
                                }
                            } catch (SQLException ex) {
                                Common.warn("[iCo] Ошибка подключения к БД: " + ex);
                            }
                        }
                    }
                } else {
                    this.onConversion();
                }
            } catch (MissingDriver ex) {
                // Без БД плагин неработоспособен. Раньше исключение просто
                // печаталось, а в лог всё равно писалось «Enabled».
                Common.error("База данных недоступна: " + ex.getMessage(), ex);
                Common.log("iConomy отключён: проверьте Config.yml и целостность JAR.");
                getServer().getPluginManager().disablePlugin(this);
                return;
            }

            getServer().getPluginManager().registerEvents(new players(), this);

            // Публичное API для других плагинов и мост Vault Economy.
            getServer().getServicesManager().register(
                    com.iCo.system.Accounts.class, Accounts, this, ServicePriority.Normal);
            getServer().getServicesManager().register(
                    AccountStorage.class, new QueriedStorage(), this, ServicePriority.Normal);
            VaultBridge.register(this);
        } catch (RuntimeException ex) {
            Common.error("Не удалось включить iConomy", ex);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        // Проценты считаем задачей Bukkit в главном потоке сервера: java.util.Timer
        // работал в фоновом потоке и обращался к Bukkit API, что на CraftBukkit
        // (HaswellCore) небезопасно; к тому же не-demон Timer вешал stop сервера.
        if(Constants.Nodes.Interest.getBoolean()) {
            long seconds = Math.max(1L, Constants.Nodes.InterestTime.getLong());
            // Long.MAX_VALUE * 20 давал отрицательный период и исключение
            // планировщика Bukkit; ограничиваем до максимального числа тиков.
            long ticks = Math.min(seconds, Long.MAX_VALUE / 20L) * 20L;
            InterestTask = getServer().getScheduler().runTaskTimer(
                    this, new Interest(directory.getPath()), ticks, ticks);
        }

        // Purge тоже трогает инвентари/опыт онлайн-игроков, поэтому выполняется
        // синхронно в onEnable, а не в фоновом Thrun.
        if(Constants.Nodes.Purging.getBoolean()) {
            Queried.purgeDatabase();
            Common.log("[" + info.getName() + " - " + Constants.Nodes.CodeName + "] Purged accounts with default balance.");
        }

        final long duration = System.nanoTime() - startTime;
        Common.log("[" + info.getName() + " - " + Constants.Nodes.CodeName + "] Enabled (" + Common.readableProfile(duration) + ")");
    }

    public void onDisable() {
        String name = (info != null) ? info.getName() : "iConomy";
        Common.log("[" + name + "] Closing general data...");

        final long startTime = System.nanoTime();

        // Сначала гасим фоновую работу, пока статические поля ещё доступны.
        if(InterestTask != null) {
            InterestTask.cancel();
            InterestTask = null;
        }
        Thrun.shutdown();

        if(Database != null)
            Database.close();
        Queried.reset();
        Messaging.clear();
        VaultBridge.unregister(this);
        // Bukkit ServicesManager не снимает регистрации Accounts/AccountStorage
        // при /reload: без unregisterAll накапливаются провайдеры старого плагина.
        try {
            getServer().getServicesManager().unregisterAll(this);
        } catch (RuntimeException ex) {
            Common.warn("[iCo] Не удалось снять регистрации сервисов: " + ex);
        }
        TerminalSupport = true;
        // log оставляем: фоновые потоки могут ещё дописать сообщение.
        // info/Server/manager/Accounts/Commands/Database намеренно НЕ обнуляем:
        // при /reload onEnable() переинициализирует их, а старые кэши не висят.

        final long duration = System.nanoTime() - startTime;
        Common.log("[" + name + "] Disabled. (" + Common.readableProfile(duration) + ")");
    }

    public boolean onConversion() {
        if(!Constants.Nodes.Convert.getBoolean())
            return false;

        final Accounts accounts = new Accounts();

        Thrun.init(new Runnable() {
            public void run() {
                String from = Constants.Nodes.ConvertFrom.toString();
                String table = Queried.safeTableName(Constants.Nodes.ConvertTable.toString());
                String username = Constants.Nodes.ConvertUsername.toString();
                String password = Constants.Nodes.ConvertPassword.toString();
                // Общий helper: конверсия 5.x -> 6.x работает и с URL без jdbc:,
                // и с уже полностью оформленным JDBC-URL.
                String url = Database.jdbcUrl(Constants.Nodes.ConvertURL.toString());

                if(!Common.matches(from, "h2", "h2db", "h2sql", "mysql", "mysqldb",
                        "sqlite", "sqlite2", "sqlite3", "sqlitedb",
                        "postgre", "postgresql", "postgredb"))
                    return;

                if(Common.matches(from, "sqlite", "sqlite2", "sqlite3", "sqlitedb", "h2", "h2sql", "h2db")) {
                    username = "sa";
                    password = "sa";
                }

                // Драйвер уже в JAR; имя класса резолвится по типу БД.
                if(!Database.loadDriverFor(from)) {
                    Common.warn("JDBC-драйвер для " + from + " не найден в JAR iConomy.");
                    return;
                }

                Connection old = null;

                try {
                    old = (username.isEmpty() && password.isEmpty()) ? 
                    DriverManager.getConnection(url) :
                    DriverManager.getConnection(url, username, password);
                } catch (SQLException ex) {
                    Common.log(ex);
                    return;
                }

                QueryRunner run = new QueryRunner();

                try {
                    try{
                        run.query(old, "SELECT * FROM " + table, new ResultSetHandler(){
                            public Object handle(ResultSet rs) throws SQLException {
                                // Раньше читалась только первая строка: все
                                // остальные счета при конверсии 5.x -> 6.x терялись.
                                while (rs.next()) {
                                    String username = rs.getString("username");
                                    double balance = rs.getDouble("balance");
                                    boolean hidden = false;

                                    try {
                                        hidden = rs.getBoolean("hidden");
                                    } catch (SQLException ignored) {
                                        // В старых схемах колонки hidden может не быть.
                                    }

                                    if (accounts.exists(username))
                                        accounts.get(username).getHoldings().setBalance(balance);
                                    else
                                        accounts.create(username, balance);

                                    if (hidden)
                                        accounts.get(username).setStatus(1);
                                }

                                return Boolean.TRUE;
                            }
                        });
                    } catch (SQLException ex) {
                        Common.warn("[iCo] Error issueing SQL query: " + ex);
                    } finally {
                        DbUtils.close(old);
                    }
                } catch (SQLException ex) {
                    Common.warn("[iCo] Database Error: " + ex);
                }

                Common.log("[iCo] Conversion complete. Please update your configuration, change convert to false!");
            }
        });

        return false;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Handler handler = Commands.getHandler(command.getName());
        String split = "/" + command.getName().toLowerCase(Locale.US);

        for (int i = 0; i < args.length; i++) {
            split = split + " " + args[i];
        }

        Messaging.save(sender);
        try {
            Commands.save(split);
            Commands.parse();

            if(Commands.getHandler() != null)
                handler = Commands.getHandler();
            else if(!Commands.hasMatch())
                return false;

            if(handler == null) return false;

            try {
                return handler.perform(sender, Commands.getArguments());
            } catch (InvalidUsage ex) {
                Messaging.send(sender, ex.getMessage());
                return false;
            } catch (RuntimeException ex) {
                Common.error("Необработанная ошибка команды /money", ex);
                Messaging.send(sender, "<rose>Внутренняя ошибка iConomy. Подробности в server.log.");
                return false;
            }
        } finally {
            Messaging.clear();
        }
    }

    /**
     * Проверка прав через Bukkit SuperPerms — единственный мост, который
     * предоставляют PermissionsEx и само ядро. Прямая зависимость от древнего
     * плагина Permissions 2.7.4 (com.nijikokun.*) убрана: на HaswellCore его нет,
     * а ссылка на отсутствующий класс создавала риск NoClassDefFoundError.
     */
    public boolean hasPermissions(CommandSender sender, String command) {
        if(!(sender instanceof Player))
            return true;

        if(!Commands.hasPermission(command))
            return true;

        String node = Commands.getPermission(command);
        if(node == null)
            return true;

        Player player = (Player) sender;
        try {
            if (player.hasPermission(node) || player.hasPermission(node.toLowerCase(Locale.US)))
                return true;

            // Совместимость со старыми конфигами PermissionsEx: раньше код
            // проверял iCo.*, хотя plugin.yml объявлял iConomy.*.
            if (node.startsWith("iConomy.")) {
                String legacy = "iCo." + node.substring("iConomy.".length());
                if (player.hasPermission(legacy))
                    return true;
            }
            return false;
        } catch (RuntimeException ex) {
            return player.isOp();
        }
    }

    /**
     * Formats the holding balance in a human readable form with the currency attached:<br /><br />
     * 20000.53 = 20,000.53 Coin<br />
     * 20000.00 = 20,000 Coin
     *
     * @param account The name of the account you wish to be formatted
     * @return String
     */
    public static String format(String account) {
        return new Holdings(account).toString();
    }

    /**
     * Formats the money in a human readable form with the currency attached:<br /><br />
     * 20000.53 = 20,000.53 Coin<br />
     * 20000.00 = 20,000 Coin
     *
     * @param amount double
     * @return String
     */
    public static String format(double amount) {
        DecimalFormat formatter = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        String formatted = formatter.format(amount);

        return Common.formatted(formatted, Constants.Nodes.Major.getStringList(), Constants.Nodes.Minor.getStringList());
    }
}
