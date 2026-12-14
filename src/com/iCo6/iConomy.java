package com.iCo6;

/** Обёртка над {@link com.iCo.iConomy} для адаптера LWC iConomy6Currency. */
public final class iConomy {
    private iConomy() { }

    public static String format(double amount) {
        return com.iCo.iConomy.format(amount);
    }
}
