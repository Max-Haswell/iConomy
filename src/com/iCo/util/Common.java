package com.iCo.util;

import com.iCo.Constants;
import com.iCo.iConomy;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringWriter;
import java.io.Writer;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.bukkit.entity.Player;

public class Common {

    /**
     * Checks text against two variables, if it equals at least one returns true.
     *
     * @param text The text that we were provided with.
     * @param against The first variable that needs to be checked against
     * @param or The second variable that it could possibly be.
     *
     * @return <code>Boolean</code> - True or false based on text.
     */
    public static boolean matches(String text, String... is) {
        if(text == null || is == null)
            return false;

        for (String s : is)
            if (text.equalsIgnoreCase(s))
                return true;

        return false;
    }

    public static int plural(Double amount) {
        if(amount == null)
            return 0;
        if(amount > 1 || amount < -1)
            return 1;

        return 0;
    }

    public static int plural(Integer amount) {
        if(amount == null)
            return 0;
        // Раньше здесь было `amount != 1 || amount != -1` — всегда true,
        // поэтому единственное число никогда не выбиралось.
        return (amount > 1 || amount < -1) ? 1 : 0;
    }

    public static int plural(Long amount) {
        if(amount == null)
            return 0;
        return (amount > 1 || amount < -1) ? 1 : 0;
    }

    public static String formatted(String amount, List<String> maj, List<String> min) {
        if(amount == null)
            amount = "0";
        if(Constants.Nodes.isSingle.getBoolean())
            if(amount.contains("."))
                amount = amount.split("\\.", 2)[0];

        String formatted;
        String famount = amount.replace(",", "");
        // Публичный метод может получить строку не из DecimalFormat.
        try {
            if(!Common.isFinite(Double.parseDouble(famount))) {
                amount = "0";
                famount = "0";
            }
        } catch (NumberFormatException ex) {
            amount = "0";
            famount = "0";
        }

        if(Constants.Nodes.AllowMinor.getBoolean()) {
            String[] pieces;
            String[] fpieces;

            // split("\\.") отбрасывает хвостовую пустую часть: сумма "1."
            // давала массив из одного элемента и ArrayIndexOutOfBoundsException.
            // Лимит 2 сохраняет пустую дробь, а пустые части нормализуются в "0".
            String[] parts = amount.split("\\.", 2);
            String whole = (parts.length > 0 && !parts[0].isEmpty()) ? parts[0] : "0";
            String fraction = (parts.length > 1 && !parts[1].isEmpty()) ? parts[1] : "0";
            pieces = new String[] { whole, fraction };
            fpieces = new String[] { whole.replace(",", ""), fraction };

            if(Constants.Nodes.isSplit.getBoolean()) {
                String major = currency(maj, pluralForm(fpieces[0]));
                String minor = currency(min, pluralForm(fpieces[1]));

                if(pieces[1].startsWith("0") && !pieces[1].equals("0"))
                    pieces[1] = pieces[1].substring(1, pieces[1].length());

                if(pieces[0].startsWith("0") && !pieces[0].equals("0"))
                    pieces[0] = pieces[0].substring(1, pieces[0].length());

                if(longForm(fpieces[1]) != 0 && longForm(fpieces[0]) != 0)
                    formatted = pieces[0] + " " + major + ", " + pieces[1] + " " + minor;
                else if(longForm(fpieces[0]) != 0)
                    formatted = pieces[0] + " " + major;
                else
                    formatted = pieces[1] + " " + minor;
            } else {
                double value = Double.valueOf(famount).doubleValue();
                // Раньше условие `< 1 || > -1` было истинным для любого числа,
                // поэтому даже крупные суммы назывались минорной валютой.
                String currency = (value < 1.0 && value > -1.0)
                        ? currency(min, pluralForm(fpieces[1]))
                        : currency(maj, plural(Double.valueOf(famount)));
                formatted = amount + " " + currency;
            }
        } else {
            formatted = amount + " " + currency(maj, plural(Double.valueOf(famount)));
        }

        // При Seperate=true сумма "-0.50" теряла знак: целая часть "-0"
        // считалась нулём, в результат попадали только монеты без минуса.
        if(famount.startsWith("-") && !formatted.startsWith("-"))
            formatted = "-" + formatted;

        return formatted;
    }

    /** Одна проверка на NaN/бесконечность для команд, публичного API, процентов и БД. */
    public static boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    /** LIMIT подставляется в SQL числом: отрицательный или огромный ломал запрос. */
    public static int boundedTop(int amount) {
        return Math.max(0, Math.min(amount, 1000));
    }

    /** Безопасный выбор формы названия валюты: конфиг может быть пустым или коротким. */
    private static String currency(List<String> names, int form) {
        if (names == null || names.isEmpty())
            return "";

        int index = form < 0 ? 0 : (form >= names.size() ? names.size() - 1 : form);
        String value = names.get(index);
        return value == null ? "" : value;
    }

    /** Форма числа: Integer → Long → Double, чтобы большие балансы не роняли форматирование. */
    private static int pluralForm(String text) {
        try {
            return plural(Integer.valueOf(text));
        } catch (NumberFormatException e) {
            try {
                return plural(Long.valueOf(text));
            } catch (NumberFormatException e2) {
                return plural(Double.valueOf(text));
            }
        }
    }

    private static long longForm(String text) {
        try {
            return Long.valueOf(text).longValue();
        } catch (NumberFormatException e) {
            return Double.valueOf(text).longValue();
        }
    }

    public static String readableSize(long size) {
        String[] units = new String[] { "B", "KB", "MB", "GB", "TB", "PB" };
        int mod = 1024, i;

        if(size < 0)
            size = 0;

        // Раньше на очень больших размерах индекс выходил за границы массива.
        // Целочисленное деление теряло дробь, а порог > 1024 показывал
        // ровно 1 KiB как «1024 B».
        double value = (double) size;
        for (i = 0; i < units.length - 1 && value >= mod; i++)
            value /= mod;

        return Math.round(value) + " " + units[i];
    }

    public static String readableProfile(long time) {
        int i = 0;
        String[] units = new String[] { "ms", "s", "m", "hr", "day", "week", "mnth", "yr" };
        int[] metric = new int[] { 1000, 60, 60, 24, 7, 30, 12 };
        if(time < 0)
            time = 0;
        long current = TimeUnit.MILLISECONDS.convert(time, TimeUnit.NANOSECONDS);

        for(i = 0; i < metric.length && current >= metric[i]; i++)
            current /= metric[i];

        return current + " " + units[i] + ((current > 1 && i > 1) ? "s" : "");
    }

    /**
     * Язык описаний в генерируемых конфигах: тот же контракт, что у
     * {@code HaswellCoreLang.language()} ядра. Русский включается только
     * явным {@code haswellcore.language=ru*} (или legacy {@code haswell.language=ru*});
     * inject.properties и старые {@code crucible.*}/{@code haswell.*} ключи ядро само
     * зеркалит в System properties до загрузки плагинов. Локаль JVM намеренно
     * не учитывается: без явного запроса администратора остаётся английский.
     */
    public static String languageFrom(String haswellcore, String legacy) {
        String configured = firstNonEmpty(haswellcore, legacy);
        if(configured == null)
            return "en";
        return configured.trim().toLowerCase(Locale.ROOT).startsWith("ru") ? "ru" : "en";
    }

    /** "ru" или "en"; никогда null. */
    public static String language() {
        return languageFrom(systemLanguage("haswellcore.language"),
                systemLanguage("haswell.language"));
    }

    private static String firstNonEmpty(String... values) {
        for(String value: values)
            if(value != null && !value.trim().isEmpty())
                return value;
        return null;
    }

    private static String systemLanguage(String key) {
        try {
            return System.getProperty(key);
        } catch (SecurityException ex) {
            return null;
        }
    }

    /** Config.yml -> Config-ru.yml только при явно запрошенном русском. */
    public static String localizedResourceName(String name) {
        if(!"ru".equals(language()) || name == null)
            return name;
        int dot = name.lastIndexOf('.');
        if(dot <= 0)
            return name;
        return name.substring(0, dot) + "-ru" + name.substring(dot);
    }

    public static void extract(String... names) {
        for(String name: names) {
            if(name == null || name.isEmpty())
                continue;
            File actual = new File(iConomy.directory, name);

            if(actual.exists())
                continue;

            String resource = localizedResourceName(name);
            InputStream input = iConomy.class.getResourceAsStream("/resources/" + resource);
            if(input == null && !resource.equals(name)) {
                // Локализованного ресурса нет: обычный английский файл.
                resource = name;
                input = iConomy.class.getResourceAsStream("/resources/" + name);
            }

            if(input == null) {
                Common.warn("[iCo] В JAR отсутствует файл настроек: " + name);
                continue;
            }

            File temporary = null;
            try {
                new File(iConomy.directory.getPath()).mkdirs();
                temporary = File.createTempFile("." + name + "-", ".tmp", iConomy.directory);
                FileOutputStream output = new FileOutputStream(temporary);
                try {
                    copy(input, output);
                } finally {
                    output.close();
                }

                // Не оставляем обрезанный Config.yml/Template.yml при сбое JVM.
                try {
                    Files.move(temporary.toPath(), actual.toPath(),
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException | UnsupportedOperationException ex) {
                    Files.move(temporary.toPath(), actual.toPath(),
                            StandardCopyOption.REPLACE_EXISTING);
                }
                Common.log("[iCo] Default setup file written: " + name
                        + " [" + resource + "]");
            } catch (IOException e) {
                Common.warn("[iCo] Не удалось записать " + name + ": " + e);
            } finally {
                try { input.close(); }
                catch (IOException e) { Common.warn("[iCo] Не удалось закрыть ресурс " + name + ": " + e); }
                if(temporary != null && temporary.exists() && !temporary.delete())
                    Common.warn("[iCo] Не удалось удалить временный файл " + temporary);
            }
        }
    }

    /** InputStream.read() вправе вернуть 0 до EOF; это не конец ресурса. */
    public static long copy(InputStream input, OutputStream output) throws IOException {
        byte[] buf = new byte[8192];
        long copied = 0L;
        int length;
        while ((length = input.read(buf)) != -1) {
            if(length > 0) {
                output.write(buf, 0, length);
                copied += length;
            }
        }
        return copied;
    }

    public static String resourceToString(String name) {
        InputStream input = iConomy.class.getResourceAsStream("/resources/" + name);
        if(input == null)
            return null;

        Writer writer = new StringWriter();
        char[] buffer = new char[1024];
        Reader reader = new BufferedReader(new InputStreamReader(input, Charset.forName("UTF-8")));

        try {
            int n;
            while ((n = reader.read(buffer)) != -1)
                writer.write(buffer, 0, n);
        } catch (IOException e) {
            Common.warn("[iCo] Не удалось прочитать ресурс " + name + ": " + e);
            return null;
        } finally {
            try { reader.close(); } catch (IOException e) { }
            try { input.close(); } catch (IOException e) { }
        }

        String text = writer.toString().trim();
        text = text.replace("\r\n", " ").replace("\n", " ");
        return text.trim();
    }

    /**
     * Список онлайн-игроков, не зависящий от версии Bukkit API.
     *
     * <p>Плагин компилируется против Bukkit 1.7.9-R0.2, где
     * {@code Server.getOnlinePlayers()} возвращает {@code Player[]}. Ядро
     * HaswellCore (Bukkit 1.7.10-R0.1-SNAPSHOT / CraftBukkit 1.7.10) объявляет
     * тот же метод как {@code Collection<? extends Player>}, а старый вариант
     * оставляет под именем {@code _INVALID_getOnlinePlayers()}. Прямой вызов
     * из скомпилированного плагина приводит к {@code NoSuchMethodError} на
     * ядре, поэтому метод резолвится рефлексией и понимает оба варианта.</p>
     *
     * @return онлайн-игроки; пустой список, если получить их не удалось
     */
    @SuppressWarnings("unchecked")
    public static List<Player> onlinePlayers() {
        if (iConomy.Server != null) {
            try {
                Method method;
                try {
                    method = iConomy.Server.getClass().getMethod("getOnlinePlayers");
                } catch (NoSuchMethodException ex) {
                    method = org.bukkit.Server.class.getMethod("getOnlinePlayers");
                }
                Object result = method.invoke(iConomy.Server);

                if (result instanceof Player[])
                    return Arrays.asList((Player[]) result);

                if (result instanceof Collection)
                    return new ArrayList<Player>((Collection<Player>) result);
            } catch (Exception ex) {
                // Пробуем запасной метод ниже.
            }

            try {
                Method legacy = iConomy.Server.getClass().getMethod("_INVALID_getOnlinePlayers");
                Object result = legacy.invoke(iConomy.Server);

                if (result instanceof Player[])
                    return Arrays.asList((Player[]) result);
            } catch (Exception ex) {
                // Сервер не предоставляет ни одного варианта API.
            }
        }

        return Collections.emptyList();
    }

    /**
     * Логгер плагина. HaswellCore/Forge перенаправляет stdout не так, как логгер
     * Bukkit: сообщения через System.out теряются в server.log и не имеют уровня.
     * До onEnable()/после onDisable() используется резервный логгер.
     */
    private static Logger logger() {
        Logger logger = iConomy.log;
        return logger != null ? logger : Logger.getLogger("iConomy");
    }

    public static void log(Object message) {
        logger().info(String.valueOf(message));
    }

    public static void warn(Object message) {
        logger().warning(String.valueOf(message));
    }

    public static void error(Object message, Throwable thrown) {
        logger().log(Level.SEVERE, String.valueOf(message), thrown);
    }
}
