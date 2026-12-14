package com.iCo.system.events;

import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public class HoldingsUpdate extends Event implements Cancellable {
    private final String account;
    private double balance;
    private double previous;
    private double amount;
    private final boolean debit;
    private boolean cancelled = false;

    public HoldingsUpdate(String account, double previous, double balance, double amount) {
        this.account = account;
        this.previous = previous;
        this.balance = balance;
        this.amount = amount;
        this.debit = balance < previous;
    }

    public String getAccountName() {
        return account;
    }

    public double getAmount() {
        return amount;
    }

    public void setAmount(double amount) {
        // Math.max(0.0, NaN) возвращает NaN; неконечная сумма испортила бы
        // баланс и сам debit/credit перевод.
        if(Double.isNaN(amount) || Double.isInfinite(amount))
            amount = 0.0;
        // Отрицательная сумма инвертировала бы списание в зачисление.
        this.amount = Math.max(0.0, amount);
        // Для списания новое значение — previous MINUS amount, а не plus.
        this.balance = debit ? previous - this.amount : previous + this.amount;
    }

    public double getPrevious() {
        return previous;
    }
    
    public double getBalance() {
        return balance;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    private static final HandlerList handlers = new HandlerList();

    public HandlerList getHandlers() {
        return handlers;
    }

    public static HandlerList getHandlerList() {
        return handlers;
    }
}
