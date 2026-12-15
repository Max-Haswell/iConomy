package com.iCo.system;

public class Transaction {
    /** Публичные сеттеры не должны писать неконечные суммы в журнал. */
    private static Double safe(Double value) {
        return (value == null || !com.iCo.util.Common.isFinite(value.doubleValue()))
                ? Double.valueOf(0.0) : value;
    }

    public long time = 0L;
    public String where;
    public String from;
    public String to;
    public Double fromBalance = 0.0, toBalance = 0.0;
    public Double set = 0.0, gain = 0.0, loss = 0.0;

    public Transaction(String where) {
        this.where = where;
        this.time = System.currentTimeMillis();
    }

    public Transaction(String where, String from, String to) {
        this.where = where;
        this.from = from;
        this.to = to;
        this.time = System.currentTimeMillis();
    }

    public Transaction(long time, String where, String from, String to, Double fromBalance, Double toBalance, Double set, Double gain, Double loss) {
        this.time = time;
        this.where = where;
        this.from = from;
        this.to = to;
        this.fromBalance = safe(fromBalance);
        this.toBalance = safe(toBalance);
        this.set = safe(set);
        this.gain = safe(gain);
        this.loss = safe(loss);
    }

    public String getFrom() {
        return from;
    }

    public Double getGain() {
        return gain;
    }

    public Double getLoss() {
        return loss;
    }

    public Double getSet() {
        return set;
    }

    public Double getFromBalance() {
        return fromBalance;
    }

    public long getTime() {
        return time;
    }

    public String getTo() {
        return to;
    }

    public Double getToBalance() {
        return toBalance;
    }

    public Transaction setTime(long time) {
        this.time = time;
        return this;
    }

    public String getWhere() {
        return where;
    }

    public Transaction setFrom(String from) {
        this.from = from;
        return this;
    }

    public Transaction setFromBalance(Double fromBalance) {
        this.fromBalance = safe(fromBalance);
        return this;
    }

    public Transaction setGain(Double gain) {
        this.gain = safe(gain);
        return this;
    }

    public Transaction setLoss(Double loss) {
        this.loss = safe(loss);
        return this;
    }

    public Transaction setSet(Double set) {
        this.set = safe(set);
        return this;
    }

    public Transaction setTo(String to) {
        this.to = to;
        return this;
    }

    public Transaction setWhere(String where) {
        this.where = where;
        return this;
    }

    public Transaction setToBalance(Double toBalance) {
        this.toBalance = safe(toBalance);
        return this;
    }
}