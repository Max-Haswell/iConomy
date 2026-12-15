package com.iCo.system;

import com.iCo.Constants;
import com.iCo.iConomy;
import com.iCo.system.events.HoldingsUpdate;
import com.iCo.util.Common;
import com.iCo.util.Messaging;
import com.iCo.util.Template;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public class Holdings {
    private String name;

    public Holdings(String name) {
        this.name = name;
    }

    public Double getBalance() {
        return Queried.getBalance(this.name);
    }

    public void setBalance(double balance) {
        Queried.setBalance(this.name, balance);
    }

    public void showBalance(CommandSender to) {
        if(to != null) {
            Template template = iConomy.newTemplate();
            String tag = template.tag();
            template.set(Template.Node.PLAYER_BALANCE);
            template.add("name", name);
            template.add("balance", toString());

            Messaging.send(to, tag + template.parseRaw());
            return;
        }

        Player player = iConomy.Server.getPlayer(name);
        Template template = iConomy.newTemplate();
        String tag = template.tag();

        if(player == null)
            return;
        template.set(Template.Node.PERSONAL_BALANCE);
        template.add("balance", toString());
        Messaging.send(player, tag + template.parseRaw());
    }

    public void add(double amount) { addChecked(amount); }

    public boolean addChecked(double amount) {
        if(!validOperation(amount)) return false;
        Queried.SqlBalanceSnapshot snapshot = operationSnapshot();
        if(snapshot == null) return false;
        double balance = snapshot.balance;
        return math(amount, balance, balance + amount, snapshot.existed);
    }

    public void subtract(double amount) { subtractChecked(amount); }

    public boolean subtractChecked(double amount) {
        if(!validOperation(amount)) return false;
        Queried.SqlBalanceSnapshot snapshot = operationSnapshot();
        if(snapshot == null) return false;
        double balance = snapshot.balance;
        return math(amount, balance, balance - amount, snapshot.existed);
    }

    public void divide(double amount) {
        if(!validOperation(amount)) return;
        Queried.SqlBalanceSnapshot snapshot = operationSnapshot();
        if(snapshot == null) return;
        double balance = snapshot.balance;
        math(amount, balance, balance / amount, snapshot.existed);
    }

    public void multiply(double amount) {
        if(!validOperation(amount)) return;
        Queried.SqlBalanceSnapshot snapshot = operationSnapshot();
        if(snapshot == null) return;
        double balance = snapshot.balance;
        math(amount, balance, balance * amount, snapshot.existed);
    }

    public boolean setBalanceChecked(double balance) {
        return Queried.setBalanceChecked(name, balance);
    }

    /** Публичный API не должен инвертировать операцию отрицательной суммой. */
    private boolean validOperation(double amount) {
        if(!Common.isFinite(amount) || amount < 0.0) {
            Common.warn("[iCo] Операция над балансом " + name
                    + " отменена: некорректная сумма " + amount + ".");
            return false;
        }
        return true;
    }

    public boolean isNegative() {
        return this.getBalance() < 0.0;
    }

    public boolean hasEnough(double amount) {
        return Common.isFinite(amount) && amount >= 0.0
                && amount <= this.getBalance();
    }

    public boolean hasOver(double amount) {
        return Common.isFinite(amount) && amount < this.getBalance();
    }

    public boolean hasUnder(double amount) {
        return Common.isFinite(amount) && amount > this.getBalance();
    }

    private Queried.SqlBalanceSnapshot operationSnapshot() {
        if(iConomy.Database != null && iConomy.Database.isSQL())
            return Queried.readSqlBalanceSnapshot(name);
        Double balance = Queried.readFlatBalanceChecked(name);
        return balance == null ? null : new Queried.SqlBalanceSnapshot(false, balance.doubleValue());
    }

    private boolean math(double amount, double balance, double ending, boolean existed) {
        // Переполнение double, деление на ноль или NaN не должны попадать в БД:
        // иначе баланс становится бесконечным и ломает всю экономику сервера.
        if (!Common.isFinite(ending)) {
            Common.warn("[iCo] Операция над балансом " + name
                    + " отменена: результат не является конечным числом.");
            return false;
        }

        HoldingsUpdate Event = new HoldingsUpdate(this.name, balance, ending, amount);
        // Общий безопасный диспетчер: без сервера и вне главного потока событие
        // пропускается, а не роняет команду NullPointerException.
        Queried.fire(Event);

        if(!Event.isCancelled()) {
            // Плагин мог изменить сумму через HoldingsUpdate.setAmount().
            double result = Event.getBalance();
            if(!Common.isFinite(result)) {
                Common.warn("[iCo] Событие изменило баланс " + name
                        + " на неконечное число; правка отменена.");
                return false;
            }
            if(iConomy.Database != null && iConomy.Database.isSQL()) {
                boolean changed = Queried.applySqlSnapshot(name, balance, result, existed);
                if(!changed)
                    Common.warn("[iCo] Баланс " + name + " изменился или операция отклонена; повторите запрос.");
                return changed;
            }
            return setBalanceChecked(result);
        }
        return false;
    }

    @Override
    public String toString() {
        DecimalFormat formatter = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
        Double balance = this.getBalance();
        String formatted = formatter.format(balance);

        return Common.formatted(formatted, Constants.Nodes.Major.getStringList(), Constants.Nodes.Minor.getStringList());
    }
}