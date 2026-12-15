package com.iCo.util;

import com.iCo.iConomy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.ChatColor;

/**
 * Copyright (C) 2011  Nijikokun <nijikokun@gmail.com>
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
public class Messaging {

    /**
     * Получатель сообщений привязан к потоку команды, а не ко всему плагину:
     * параллельные вызовы больше не перезаписывают друг друга.
     */
    private static final ThreadLocal<CommandSender> SENDER = new ThreadLocal<CommandSender>();

    /** && защищает амперсанд от превращения в цвет; SOH-маркер не бывает в YAML. */
    private static final String ESCAPED_AMPERSAND = "\001iCo-amp\001";
    private static final Pattern COLOR_CODE =
            Pattern.compile("&([0-9A-Fa-fKkLlMmNnOoRrXx])");
    private static final Pattern TEMPLATE_VARIABLE =
            Pattern.compile("\\+([A-Za-z0-9_]+)");

    /**
     * Converts a list of arguments into points.
     *
     * @param original The original string necessary to convert inside of.
     * @param arguments The list of arguments, multiple arguments are seperated by commas for a single point.
     *
     * @return <code>String</code> - The parsed string after converting arguments to variables (points)
     */
    public static String argument(String original, LinkedHashMap<String, Object> arguments) {
        if(original == null)
            return "";
        if(arguments == null || arguments.isEmpty())
            return original;

        // Один проход: значение +name не должно повторно подставляться как
        // +amount, если такой ключ тоже есть в карте аргументов.
        Map<String, Object> aliases = new HashMap<String, Object>();
        for(Map.Entry<String, Object> entry: arguments.entrySet()) {
            if(entry.getKey() == null)
                continue;
            for(String alias: entry.getKey().split(",")) {
                String key = alias.trim();
                if(!key.isEmpty())
                    aliases.put(key, entry.getValue());
            }
        }
        if(aliases.isEmpty())
            return original;

        Matcher matcher = TEMPLATE_VARIABLE.matcher(original);
        StringBuffer out = new StringBuffer();
        while(matcher.find()) {
            Object value = aliases.get(matcher.group(1));
            if(value != null)
                matcher.appendReplacement(out,
                        Matcher.quoteReplacement(String.valueOf(value)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * Converts a list of arguments into points.
     *
     * @param original The original string necessary to convert inside of.
     * @param arguments The list of arguments, multiple arguments are seperated by commas for a single point.
     * @param points The point used to alter the argument.
     *
     * @return <code>String</code> - The parsed string after converting arguments to variables (points)
     */
    public static String argument(String original, Object[] arguments, Object[] points) {
        if(original == null)
            return "";
        if(arguments == null || points == null || arguments.length < 1 || points.length < 1)
            return original;

        // Та же проблема, что и в первой перегрузке: "a" -> "b", затем "b" -> "c"
        // превращало исходное "a b" в "c c". Собираем алиасы и делаем один проход.
        int length = Math.min(arguments.length, points.length);
        Map<String, Object> aliases = new HashMap<String, Object>();
        List<String> keys = new ArrayList<String>();
        for (int i = 0; i < length; i++) {
            if(arguments[i] == null || points[i] == null)
                continue;
            for (String alias : String.valueOf(arguments[i]).split(",")) {
                String key = alias.trim();
                if(key.isEmpty())
                    continue;
                if(!aliases.containsKey(key))
                    keys.add(key);
                aliases.put(key, points[i]);
            }
        }

        if(keys.isEmpty())
            return original;

        // Длинные алиасы должны совпадать раньше коротких префиксов.
        Collections.sort(keys, new Comparator<String>() {
            public int compare(String left, String right) {
                return Integer.compare(right.length(), left.length());
            }
        });

        StringBuilder pattern = new StringBuilder();
        for (String key : keys) {
            if(pattern.length() > 0)
                pattern.append('|');
            pattern.append(Pattern.quote(key));
        }

        Matcher matcher = Pattern.compile(pattern.toString()).matcher(original);
        StringBuffer out = new StringBuffer();
        while(matcher.find()) {
            Object value = aliases.get(matcher.group());
            if(value != null)
                matcher.appendReplacement(out,
                        Matcher.quoteReplacement(String.valueOf(value)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * Parses the original string against color specific codes. This one converts &[code] to §[code]
     * <br /><br />
     * Example:
     * <blockquote><pre>
     * Messaging.parse("Hello &2world!"); // returns: Hello §2world!
     * </pre></blockquote>
     *
     * @param original The original string used for conversions.
     *
     * @return <code>String</code> - The parsed string after conversion.
     */
    public static String parse(String original) {
        return parse(original, false);
    }

    /**
     * @param terminal true готовит ANSI-коды для консоли; игроки ВСЕГДА
     *                 получают обычные §-коды Bukkit, даже вне команды.
     */
    public static String parse(String original, boolean terminal) {
        if(original == null)
            return "";

        original = colorize(original).replace("&&", ESCAPED_AMPERSAND);
        Matcher matcher = COLOR_CODE.matcher(original);
        StringBuffer out = new StringBuffer();
        while(matcher.find())
            matcher.appendReplacement(out, Matcher.quoteReplacement(
                    "\u00A7" + Character.toLowerCase(matcher.group(1).charAt(0))));
        matcher.appendTail(out);

        String parsed = out.toString().replace(ESCAPED_AMPERSAND, "&");
        return terminal ? terminalize(parsed) : parsed;
    }

    /** §[0-9a-f] и §r -> ANSI; вызывается только для консольного получателя. */
    private static String terminalize(String text) {
        final String[] ansi = {
            "\033[0;0m", "\033[0;34m", "\033[0;32m", "\033[1;36m",
            "\033[0;31m", "\033[0;35m", "\033[0;33m", "\033[0;37m",
            "\033[1;30m", "\033[0;34m", "\033[1;32m", "\033[1;36m",
            "\033[1;31m", "\033[1;35m", "\033[1;33m", "\033[1;37m"
        };
        StringBuilder out = new StringBuilder();
        for(int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if(c == '\u00A7' && i + 1 < text.length()) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if(code == 'r') {
                    out.append("\033[0m");
                    i++;
                    continue;
                }
                if(code == 'x' && hasHexColor(text, i)) {
                    // §x§R§R§G§G§B§B: удаляем только ПОЛНУЮ hex-последовательность.
                    i += 13;
                    continue;
                }
                int index = Character.digit(code, 16);
                if(index >= 0 && index < ansi.length) {
                    out.append(ansi[index]);
                    i++;
                    continue;
                }
                // §k..§o и неизвестные коды в консоли не нужны: не оставляем
                // ни служебный символ, ни escape-последовательности игроку.
                i++;
                continue;
            }
            out.append(c);
        }
        return out.append("\033[0m").toString();
    }

    /** Неполный hex (&x&f&0) должен разбираться как обычные цветовые коды. */
    private static boolean hasHexColor(String text, int start) {
        if(start + 13 >= text.length())
            return false;
        for(int n = 0; n < 6; n++)
            if(text.charAt(start + 2 + n * 2) != '\u00A7')
                return false;
        return true;
    }

    /**
     * Converts color codes into the simoleon code. Sort of a HTML format color code tag and `[code]
     * <p>
     * Color codes allowed: black, navy, green, teal, red, purple, gold, silver, gray, blue, lime, aqua, rose, pink, yellow, white.</p>
     * Example:
     * <blockquote<pre>
     * Messaging.colorize("Hello &lt;green>world!"); // returns: Hello $world!
     * </pre></blockquote>
     *
     * @param string Original string to be parsed against group of color names.
     *
     * @return <code>String</code> - The parsed string after conversion.
     */
    public static String colorize(String string) {
        if(string == null)
            return "";

        // Раньше здесь подставлялись ANSI-коды, если ThreadLocal SENDER не
        // был игроком. При рассылке вне команды (проценты, уведомления)
        // SENDER == null, поэтому игрок получал escape-последовательности
        // вместо цветов. Теперь colorize() нейтрален, а ANSI добавляет send().
        string = string.replace("`e", "\u00A7r")
                        .replace("`r", ChatColor.RED.toString())             .replace("`R", ChatColor.DARK_RED.toString())
                        .replace("`y", ChatColor.YELLOW.toString())          .replace("`Y", ChatColor.GOLD.toString())
                        .replace("`g", ChatColor.GREEN.toString())           .replace("`G", ChatColor.DARK_GREEN.toString())
                        .replace("`a", ChatColor.AQUA.toString())            .replace("`A", ChatColor.DARK_AQUA.toString())
                        .replace("`b", ChatColor.BLUE.toString())            .replace("`B", ChatColor.DARK_BLUE.toString())
                        .replace("`p", ChatColor.LIGHT_PURPLE.toString())    .replace("`P", ChatColor.DARK_PURPLE.toString())
                        .replace("`k", ChatColor.BLACK.toString())           .replace("`s", ChatColor.GRAY.toString())
                        .replace("`S", ChatColor.DARK_GRAY.toString())       .replace("`w", ChatColor.WHITE.toString());

        string = string.replace("<r>", "\u00A7r")
                        .replace("<black>", "\u00A70")                       .replace("<navy>", "\u00A71")
                        .replace("<green>", "\u00A72")                       .replace("<teal>", "\u00A73")
                        .replace("<red>", "\u00A74")                         .replace("<purple>", "\u00A75")
                        .replace("<gold>", "\u00A76")                        .replace("<silver>", "\u00A77")
                        .replace("<gray>", "\u00A78")                        .replace("<blue>", "\u00A79")
                        .replace("<lime>", "\u00A7a")                        .replace("<aqua>", "\u00A7b")
                        .replace("<rose>", "\u00A7c")                        .replace("<pink>", "\u00A7d")
                        .replace("<yellow>", "\u00A7e")                      .replace("<white>", "\u00A7f");

        return string;
    }

    /**
     * Helper function to assist with making brackets. Why? Dunno, lazy.
     *
     * @param message The message inside of brackets.
     *
     * @return <code>String</code> - The message inside [brackets]
     */
    public static String bracketize(String message) {
        return "[" + message + "]";
    }

    /**
     * Save the player to be sent messages later. Ease of use sending messages.
     * <br /><br />
     * Example:
     * <blockquote><pre>
     * Messaging.save(player);
     * Messaging.send("This will go to the player saved.");
     * </pre></blockquote>
     *
     * @param player The player we wish to save for later.
     */
    public static void save(Player player) {
        SENDER.set(player);
    }

    /**
     * Save the entity to be sent messages later. Ease of use sending messages.
     * <br /><br />
     * Example:
     * <blockquote><pre>
     * Messaging.save(sender);
     * Messaging.voice("This will go to the entity saved.");
     * </pre></blockquote>
     *
     * @param player The player we wish to save for later.
     */
    public static void save(CommandSender sender) {
        SENDER.set(sender);
    }

    /** Очищает контекст потока после обработки команды. */
    public static void clear() {
        SENDER.remove();
    }

    /**
     * Sends a message to a specific player.
     * <br /><br />
     * Example:
     * <blockquote><pre>
     * Messaging.send(player, "This will go to the player saved.");
     * </pre></blockquote>
     *
     * @param player Player we are sending the message to.
     * @param message The message to be sent.
     */
    public static void send(Player player, String message) {
        if(player != null)
            player.sendMessage(parse(message, false));
    }

    /**
     * Sends a message to an entity
     * <br /><br />
     * Example:
     * <blockquote><pre>
     * Messaging.send(sender, "This will go to the entity specified.");
     * </pre></blockquote>
     *
     * @param sender Entity we are sending the message to.
     * @param message The message to be sent.
     */
    public static void send(CommandSender sender, String message) {
        if(sender != null)
            sender.sendMessage(parse(message,
                    iConomy.TerminalSupport && !(sender instanceof Player)));
    }

    /**
     * Sends a message to the stored entity.
     *
     * @param message The message to be sent.
     * @see Messaging#save(CommandSender)
     */
    public static void send(String message) {
        CommandSender current = SENDER.get();
        if (current != null)
            current.sendMessage(parse(message,
                    iConomy.TerminalSupport && !(current instanceof Player)));
    }
}
