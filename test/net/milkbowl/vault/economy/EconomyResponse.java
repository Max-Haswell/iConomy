package net.milkbowl.vault.economy;

/** Минимальная тестовая форма Vault API, не входит в основной артефакт. */
public final class EconomyResponse {
    public enum ResponseType { SUCCESS, FAILURE, NOT_IMPLEMENTED }
    public final double amount;
    public final double balance;
    public final ResponseType type;
    public final String errorMessage;

    public EconomyResponse(double amount, double balance, ResponseType type, String errorMessage) {
        this.amount = amount;
        this.balance = balance;
        this.type = type;
        this.errorMessage = errorMessage;
    }
}
