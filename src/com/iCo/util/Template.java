package com.iCo.util;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

public class Template {
    private File tplFile = null;
    private FileConfiguration tpl = null;
    private LinkedHashMap<String, Object> arguments;
    private String currentKey;

    /** Один разобранный YAML на файл: новый экземпляр Template больше не
     *  перечитывает диск на каждое сообщение. */
    private static final Map<String, FileConfiguration> CACHE =
            new ConcurrentHashMap<String, FileConfiguration>();

    public Template(String directory, String filename) {
        this.tplFile = new File(directory, filename);
        String path = this.tplFile.getAbsolutePath();
        FileConfiguration cached = CACHE.get(path);
        if(cached == null) {
            cached = YamlConfiguration.loadConfiguration(tplFile);
            CACHE.put(path, cached);
        }
        this.tpl = cached;
        this.arguments = new LinkedHashMap<String, Object>();
    }

    /** Сбрасывает кэш при /reload, чтобы правки Template.yml подхватились. */
    public static void clearCache() {
        CACHE.clear();
    }

    public void update(LinkedHashMap<String, String> nodes) throws IOException {
        if(nodes.isEmpty())
            return;

        boolean changed = false;
        for(String node : nodes.keySet()) {
            // Добавляем только отсутствующие узлы. Раньше любая правка
            // администратора в top.* перезаписывалась при каждом старте ядра.
            if(!this.tpl.contains(node)) {
                Common.log(" Updating Template Node [" + node + "] due to missing node.");
                this.tpl.set(node, nodes.get(node));
                changed = true;
            }
        }

        // Без новых узлов сохранять нечего: повторная запись YAML стирала
        // комментарии и форматирование, внесённые администратором вручную.
        if(changed)
            this.tpl.save(this.tplFile);
    }

    public String raw(String key) {
        return this.tpl.getString(key);
    }

    public String raw(Node key) {
        return this.tpl.getString(key.getKey());
    }

    /** Префикс сообщений: удалённый администратором tag.money не даёт "null". */
    public String tag() {
        String value = this.raw(Node.TAG_MONEY);
        return value == null ? "" : value;
    }

    public String raw(String key, String line) {
        return this.tpl.getString(key, line);
    }

    public void save(String key, String line) throws IOException {
        this.tpl.set(key, line);
        this.tpl.save(this.tplFile);
    }

    public Template set(String key) {
        this.currentKey = key;
        // Аргументы от предыдущей команды не должны попадать в новое сообщение.
        this.arguments.clear();
        return this;
    }

    public Template set(Node node) {
        this.currentKey = node.getKey();
        this.arguments.clear();
        return this;
    }

    public Template add(String key, Object value) {
        this.arguments.put(key, value);
        return this;
    }

    public String color() {
        if(this.currentKey == null)
            return null;

        return Messaging.parse(Messaging.colorize(this.raw(this.currentKey)));
    }

    public String parse() {
        if(this.currentKey == null)
            return null;

        return Messaging.parse(Messaging.colorize(Messaging.argument(this.raw(this.currentKey), this.arguments)));
    }

    public String color(String key) {
        return Messaging.parse(Messaging.colorize(this.raw(key)));
    }

    public String color(Node key) {
        return Messaging.parse(Messaging.colorize(this.raw(key.getKey())));
    }

    public String parse(String key, Object[] argument, Object[] points) {
        return Messaging.parse(Messaging.colorize(Messaging.argument(this.raw(key), argument, points)));
    }

    public String parse(String key, String line, Object[] argument, Object[] points) {
        return Messaging.parse(Messaging.colorize(Messaging.argument(this.raw(key, line), argument, points)));
    }

    public String parseRaw() {
        // Без выбранного узла raw(null) может уронить YamlConfiguration.
        if(this.currentKey == null)
            return null;

        return Messaging.argument(this.raw(this.currentKey), this.arguments);
    }

    public static enum Node {
        TAG_MONEY("tag.money"),

        PERSONAL_BALANCE("personal.balance"),
        PERSONAL_RESET("personal.reset"),
        PERSONAL_RANK("personal.rank"),
        PERSONAL_SET("personal.set"),
        PERSONAL_DEBIT("personal.debit"),
        PERSONAL_CREDIT("personal.credit"),
        PERSONAL_STATUS("personal.status"),

        PLAYER_BALANCE("player.balance"),
        PLAYER_RANK("player.rank"),
        PLAYER_RESET("player.reset"),
        PLAYER_SET("player.set"),
        PLAYER_CREDIT("player.credit"),
        PLAYER_DEBIT("player.debit"),
        PLAYER_STATUS("player.status"),

        PAYMENT_SELF("payment.self"),
        PAYMENT_TO("payment.to"),
        PAYMENT_FROM("payment.from"),

        STATISTICS_OPENING("statistics.opening"),
        STATISTICS_TOTAL("statistics.total"),
        STATISTICS_AVERAGE("statistics.average"),
        STATISTICS_ACCOUNTS("statistics.accounts"),

        INTEREST_ANNOUNCEMENT("interest.announcement"),

        ACCOUNTS_EMPTY("accounts.empty"),
        ACCOUNTS_PURGE("accounts.purge"),
        ACCOUNTS_CREATE("accounts.create"),
        ACCOUNTS_REMOVE("accounts.remove"),
        ACCOUNTS_STATUS("accounts.status"),

        TOP_OPENING("top.opening"),
        TOP_ITEM("top.item"),

        ERROR_ONLINE("error.online"),
        ERROR_EXISTS("error.exists"),
        ERROR_ACCOUNT("error.account"),
        ERROR_FUNDS("error.funds"),
        ERROR_CREATE("error.create"),
        ERROR_REMOVE("error.remove"),
        ;

        private String key;

        Node(String key) {
            this.key = key;
        }

        String getKey() {
            return this.key;
        }

        @Override
        public String toString() {
            return this.key;
        }
    }
}
