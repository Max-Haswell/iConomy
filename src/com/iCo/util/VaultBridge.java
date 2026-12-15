package com.iCo.util;

import com.iCo.Constants;
import com.iCo.iConomy;
import com.iCo.system.Account;
import com.iCo.system.Accounts;
import com.iCo.system.Queried;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.ServicePriority;

/**
 * Мост к Vault {@code net.milkbowl.vault.economy.Economy}.
 *
 * <p>Мост реализован через динамический Proxy и reflection: VaultAPI не
 * добавляется в обязательные зависимости, поэтому плагин одинаково
 * загружается на HaswellCore без Vault и на Spigot/Paper с Vault. Если
 * Vault отсутствует, {@link #register(iConomy)} просто ничего не делает.
 *
 * <p>Все вызовы работают через {@link Accounts} и {@link Account}; отдельной
 * копии баланса или обходного пути записи в базу нет. Отрицательные суммы и
 * счета с некорректными именами отклоняются, как и в командах /money.
 */
public final class VaultBridge {
    private static final String ECONOMY = "net.milkbowl.vault.economy.Economy";
    private static final String RESPONSE = "net.milkbowl.vault.economy.EconomyResponse";

    private static Object provider;

    private VaultBridge() { }

    public static void register(iConomy plugin) {
        unregister(plugin);
        Class<?> economyClass = optionalClass(ECONOMY);
        Class<?> responseClass = optionalClass(RESPONSE);
        if(economyClass == null || responseClass == null || plugin == null)
            return;

        try {
            final iConomy target = plugin;
            InvocationHandler handler = new InvocationHandler() {
                public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                    return handle(proxy, target, method, args, responseClass);
                }
            };
            provider = Proxy.newProxyInstance(economyClass.getClassLoader(),
                    new Class<?>[] { economyClass }, handler);
            // Raw Class: тип Economy неизвестен на этапе компиляции,
            // а register(Class<T>, T, ...) с Class<?> не выводится javac.
            @SuppressWarnings({"unchecked", "rawtypes"})
            Class rawEconomy = economyClass;
            plugin.getServer().getServicesManager().register(
                    rawEconomy, provider, plugin, ServicePriority.Normal);
            Common.log("[iConomy] Vault Economy зарегистрирован.");
        } catch (Throwable ex) {
            provider = null;
            Common.warn("[iConomy] Не удалось зарегистрировать Vault Economy: " + ex);
        }
    }

    public static void unregister(iConomy plugin) {
        if(provider != null && plugin != null) {
            try {
                plugin.getServer().getServicesManager().unregister(provider);
            } catch (Throwable ex) {
                Common.warn("[iConomy] Не удалось снять регистрацию Vault: " + ex);
            }
        }
        provider = null;
    }

    private static Class<?> optionalClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException ex) {
            return null;
        } catch (LinkageError ex) {
            return null;
        }
    }

    private static Object handle(Object proxy, iConomy plugin, Method method,
                                 Object[] args, Class<?> responseClass) throws Exception {
        String name = method.getName();

        if(name.equals("isEnabled"))
            return Boolean.TRUE;
        if(name.equals("getName"))
            return "iConomy";
        if(name.equals("hasBankSupport"))
            return Boolean.FALSE;
        if(name.equals("currencyNamePlural"))
            return currency(Constants.Nodes.Major, 1, "Dollars");
        if(name.equals("currencyNameSingular"))
            return currency(Constants.Nodes.Major, 0, "Dollar");
        if(name.equals("fractionalDigits"))
            return Integer.valueOf(-1);
        if(name.equals("format"))
            return plugin.format(doubleArg(args, 0));
        if(name.equals("hasAccount") || name.equals("has") || name.equals("getBalance"))
            return accountAmount(name, args);
        if(name.equals("withdrawPlayer") || name.equals("depositPlayer"))
            return depositOrWithdraw(name, args, responseClass);
        if(name.equals("getBanks") || name.equals("createBank") || name.equals("deleteBank")
                || name.equals("bankBalance") || name.equals("bankHas") || name.equals("bankWithdraw")
                || name.equals("bankDeposit") || name.equals("isBankOwner") || name.equals("isBankMember"))
            return unsupportedBank(name, responseClass);
        if(name.equals("createPlayerAccount"))
            return createAccount(args);
        if(name.equals("hashCode"))
            return Integer.valueOf(identityHash(proxy));
        if(name.equals("equals"))
            return Boolean.valueOf(sameProxy(proxy, args));
        if(name.equals("toString"))
            return "iConomy Vault Economy bridge";

        return defaultValue(method.getReturnType());
    }

    /** Identity прокси, а не статического поля: после unregister поле уже null. */
    public static int identityHash(Object proxy) {
        return System.identityHashCode(proxy);
    }

    public static boolean sameProxy(Object proxy, Object[] args) {
        return args != null && args.length == 1 && args[0] == proxy;
    }

    private static String currency(Constants.Nodes node, int index, String fallback) {
        List<String> values = node.getStringList();
        if(values.isEmpty())
            return fallback;
        int safe = index < values.size() ? index : 0;
        String value = values.get(safe);
        if(value == null || value.trim().isEmpty())
            value = values.get(0);
        return (value == null || value.trim().isEmpty()) ? fallback : value;
    }

    private static double doubleArg(Object[] args, int index) {
        if(args == null || index >= args.length || !(args[index] instanceof Number))
            return 0.0;
        return ((Number) args[index]).doubleValue();
    }

    /** Сумма может быть 2-м или 3-м аргументом (перегрузки с worldName). */
    private static double amountArg(Object[] args) {
        if(args != null)
            for(int i = args.length - 1; i >= 0; i--)
                if(args[i] instanceof Number)
                    return ((Number) args[i]).doubleValue();
        return 0.0;
    }

    private static String accountName(Object[] args) {
        if(args == null || args.length == 0 || args[0] == null)
            return null;
        if(args[0] instanceof OfflinePlayer) {
            OfflinePlayer offline = (OfflinePlayer) args[0];
            String name = offline.getName();
            if(name != null && !name.trim().isEmpty())
                return name;
            // Современные OfflinePlayer могут не знать ник: используем UUID,
            // иначе Vault получал бы счёт с именем "null".
            try {
                UUID id = offline.getUniqueId();
                return id == null ? null : id.toString();
            } catch (Throwable ex) {
                return null;
            }
        }
        return String.valueOf(args[0]);
    }

    private static Object accountAmount(String name, Object[] args) {
        String account = accountName(args);
        if(account == null)
            return name.equals("getBalance") ? Double.valueOf(0.0) : Boolean.FALSE;

        Accounts accounts = iConomy.getAccounts();
        if(name.equals("getBalance")) {
            if(!accounts.exists(account))
                return Double.valueOf(0.0);
            return Double.valueOf(accounts.get(account).getHoldings().getBalance().doubleValue());
        }

        boolean exists = accounts.exists(account);
        if(name.equals("has") && args != null && args.length > 1) {
            double amount = amountArg(args);
            // Отрицательная/неконечная сумма не должна превращаться в true.
            if(!validAmount(amount))
                return Boolean.FALSE;
            return Boolean.valueOf(exists
                    && accounts.get(account).getHoldings().hasEnough(amount));
        }
        return Boolean.valueOf(exists);
    }

    private static Object createAccount(Object[] args) {
        String account = accountName(args);
        if(account == null)
            return Boolean.FALSE;
        return Boolean.valueOf(iConomy.getAccounts().create(account));
    }

    private static Object depositOrWithdraw(String name, Object[] args, Class<?> responseClass)
            throws Exception {
        String account = accountName(args);
        // Math.abs() молча превращал отрицательное списание/зачисление в
        // положительное; Vault ожидает отказ на некорректной сумме.
        double amount = amountArg(args);

        if(account == null || !validAmount(amount) || amount < 0.0)
            return response(responseClass, 0.0, 0.0, 1,
                    "iConomy: некорректное имя счёта или сумма");

        Accounts accounts = iConomy.getAccounts();
        boolean sql = iConomy.Database != null && iConomy.Database.isSQL();
        double balance;
        if(sql) {
            Queried.SqlBalanceSnapshot snapshot = Queried.readSqlBalanceSnapshot(account);
            if(snapshot == null)
                return response(responseClass, 0.0, 0.0, 1, "iConomy: не удалось прочитать баланс");
            if(!snapshot.existed) {
                if(name.equals("withdrawPlayer"))
                    return response(responseClass, 0.0, 0.0, 1, "iConomy: счёт не существует");
                if(!accounts.create(account))
                    return response(responseClass, 0.0, 0.0, 1, "iConomy: не удалось создать счёт");
                snapshot = Queried.readSqlBalanceSnapshot(account);
                if(snapshot == null || !snapshot.existed)
                    return response(responseClass, 0.0, 0.0, 1, "iConomy: не удалось прочитать созданный счёт");
            }
            balance = snapshot.balance;
        } else {
            boolean exists = accounts.exists(account);
            if(name.equals("withdrawPlayer") && !exists)
                return response(responseClass, 0.0, 0.0, 1, "iConomy: счёт не существует");
            if(!exists && (!accounts.create(account) || !accounts.exists(account)))
                return response(responseClass, 0.0, 0.0, 1,
                        "iConomy: не удалось создать счёт");
            Double checked = Queried.readFlatBalanceChecked(account);
            if(checked == null)
                return response(responseClass, 0.0, 0.0, 1, "iConomy: не удалось прочитать баланс");
            balance = checked.doubleValue();
        }
        if(name.equals("withdrawPlayer") && balance < amount)
            return response(responseClass, 0.0, balance, 1, "iConomy: недостаточно средств");

        double updated = name.equals("withdrawPlayer") ? balance - amount : balance + amount;
        if(!Common.isFinite(updated))
            return response(responseClass, 0.0, balance, 1, "iConomy: переполнение баланса");

        boolean saved = sql
                ? Queried.compareAndSetSqlBalance(account, balance, updated)
                : Queried.setBalanceChecked(account, updated);
        if(!saved)
            return response(responseClass, 0.0, balance, 1,
                    "iConomy: не удалось записать баланс или он изменился; повторите операцию");
        return response(responseClass, amount, updated, 0, null);
    }

    private static boolean validAmount(double amount) {
        return !Double.isNaN(amount) && !Double.isInfinite(amount) && amount >= 0.0;
    }

    private static Object unsupportedBank(String name, Class<?> responseClass) throws Exception {
        if(name.equals("getBanks"))
            return new ArrayList<String>();
        if(name.equals("bankBalance") || name.equals("bankHas")
                || name.equals("isBankOwner") || name.equals("isBankMember")
                || name.equals("bankWithdraw") || name.equals("bankDeposit")
                || name.equals("createBank") || name.equals("deleteBank"))
            return response(responseClass, 0.0, 0.0, 2,
                    "iConomy не поддерживает банковские счета Vault");
        return null;
    }

    private static Object response(Class<?> responseClass, double amount, double balance,
                                   int type, String message) throws Exception {
        Class<?> responseType = Class.forName(RESPONSE + "$ResponseType");
        String expected = type == 0 ? "SUCCESS"
                : (type == 1 ? "FAILURE" : "NOT_IMPLEMENTED");
        Object status = null;
        for(Object candidate : responseType.getEnumConstants())
            if(((Enum<?>) candidate).name().equals(expected)) {
                status = candidate;
                break;
            }
        if(status == null)
            status = responseType.getEnumConstants()[0];
        return responseClass.getConstructor(Double.TYPE, Double.TYPE, responseType, String.class)
                .newInstance(Double.valueOf(amount), Double.valueOf(balance), status, message);
    }

    private static Object defaultValue(Class<?> type) {
        if(!type.isPrimitive())
            return null;
        if(type == Boolean.TYPE)
            return Boolean.FALSE;
        if(type == Integer.TYPE)
            return Integer.valueOf(0);
        if(type == Long.TYPE)
            return Long.valueOf(0L);
        if(type == Double.TYPE)
            return Double.valueOf(0.0);
        if(type == Float.TYPE)
            return Float.valueOf(0.0f);
        if(type == Short.TYPE)
            return Short.valueOf((short) 0);
        if(type == Byte.TYPE)
            return Byte.valueOf((byte) 0);
        if(type == Character.TYPE)
            return Character.valueOf('\0');
        return null;
    }
}
