package com.iCo.system;

import com.iCo.Constants;
import org.bukkit.entity.Player;

import com.iCo.iConomy;
import com.iCo.util.Template;
import com.iCo.util.Common;
import com.iCo.util.Messaging;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class Interest implements Runnable {
    private final String directory;

    public Interest(String directory) {
        this.directory = directory;
    }

    @Override
    public void run() {
        Accounts Accounts = new Accounts();
        // Явная локаль: Locale.setDefault(Locale.US) больше не меняет JVM целиком.
        DecimalFormat DecimalFormat = new DecimalFormat("#.##", DecimalFormatSymbols.getInstance(Locale.US));
        List<String> players = new ArrayList<String>();
        LinkedHashMap<String, HashMap<String, Object>> queries = new LinkedHashMap<String, HashMap<String, Object>>();

        if(Constants.Nodes.InterestOnline.getBoolean()) {
            List<Player> player = Common.onlinePlayers();

            for(Player p : player) {
                players.add(p.getName());
            }
        } else {
            players.addAll(Queried.accountList());
        }

        double cutoff = Constants.Nodes.InterestCutoff.getDouble(),
               percentage = Constants.Nodes.InterestPercentage.getDouble(),
               min = Constants.Nodes.InterestMin.getDouble(),
               max = Constants.Nodes.InterestMax.getDouble();
        
        for(String name: players) {
            Double balance;
            try {
                if(iConomy.Database != null && iConomy.Database.isSQL()) {
                    Queried.SqlBalanceSnapshot snapshot = Queried.readSqlBalanceSnapshot(name);
                    if(snapshot == null || !snapshot.existed) continue;
                    balance = Double.valueOf(snapshot.balance);
                } else {
                    if(!Accounts.exists(name)) continue;
                    balance = Queried.readFlatBalanceChecked(name);
                    if(balance == null) continue;
                }
            } catch(RuntimeException ex) {
                Common.warn("[iCo] Не удалось прочитать баланс для начисления " + name + ": " + ex);
                continue;
            }

            // Без фигурных скобок else относился к внутреннему if: отрицательный
            // cutoff вообще не проверялся (dangling else).
            if(cutoff > 0.0) {
                if(balance >= cutoff)
                    continue;
            } else if(cutoff < 0.0) {
                if(balance <= cutoff)
                    continue;
            }

            LinkedHashMap<String, Object> data = new LinkedHashMap<String, Object>();
            double amount = 0.0;

            try {
                if(percentage != 0.0) {
                    amount = Double.valueOf(DecimalFormat.format((percentage * balance) / 100));
                } else {
                    // Раньше одно случайное значение начислялось всем игрокам подряд.
                    // В старых конфигах Minimum/Maximum могли быть перепутаны:
                    // отрицательный диапазон вычитал проценты у всех игроков.
                    double low = Math.min(min, max);
                    double high = Math.max(min, max);
                    amount = (low != high)
                            ? Double.valueOf(DecimalFormat.format(Math.random() * (high - low) + low))
                            : high;
                }
            } catch (NumberFormatException e) {
                continue;
            }

            // Ошибочный процент/диапазон не должен записать NaN или
            // бесконечность ни в баланс, ни в журнал транзакций.
            double updated = balance + amount;
            if(!Common.isFinite(amount) || !Common.isFinite(balance + amount)
                    || !nonNegativeBalance(balance, amount))
                continue;

            data.put("original", balance);
            data.put("balance", updated);
            queries.put(name, data);
        }

        if(queries.isEmpty())
            return;

        List<String> applied = Queried.applyInterest(queries);

        // System.Interest.Announce.Enabled раньше читался из конфигурации,
        // но нигде не использовался: узел interest.announcement оставался мёртвым.
        if(Constants.Nodes.InterestAnnounce.getBoolean())
            announce(queries, applied);
    }

    /** Отрицательный процент не должен создавать долг. */
    public static boolean nonNegativeBalance(double balance, double amount) {
        return balance + amount >= 0.0;
    }

    private void announce(LinkedHashMap<String, HashMap<String, Object>> queries, List<String> applied) {
        if(iConomy.Server == null)
            return;
        for(java.util.Map.Entry<String, HashMap<String, Object>> entry : queries.entrySet()) {
            if(!applied.contains(entry.getKey()))
                continue;
            org.bukkit.entity.Player player = iConomy.Server.getPlayer(entry.getKey());
            if(player == null)
                continue;

            double original = ((Number) entry.getValue().get("original")).doubleValue();
            double updated = ((Number) entry.getValue().get("balance")).doubleValue();
            double gain = updated - original;
            if(gain <= 0.0)
                continue;

            Template template = new Template(directory, "Template.yml");
            template.set(Template.Node.INTEREST_ANNOUNCEMENT);
            template.add("amount", iConomy.format(gain));
            Messaging.send(player, template.parseRaw());
        }
    }
}
