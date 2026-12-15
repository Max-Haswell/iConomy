package com.iCo.system;

import com.iCo.Constants;
import com.iCo.iConomy;
import com.iCo.util.Messaging;
import com.iCo.util.Template;

import org.bukkit.entity.Player;

import java.util.UUID;

public class Account {
    public String name;

    public Account(String name) {
        this.name = name;
    }

    public Account(String name, Boolean create) {
        this.name = name;

        // Флаг create раньше игнорировался: публичный конструктор обещал
        // создание счета, но всегда только запоминал имя.
        if(create != null && create.booleanValue() && !Queried.hasAccount(name))
            Queried.createAccount(name, Constants.Nodes.Balance.getDouble(), 0);
    }

    public void showHoldings(boolean console) {
        if(console)
            return;

        Player player = iConomy.Server.getPlayer(name);
        if(player == null)
            return;

        Template template = iConomy.newTemplate();
        String tag = template.tag();
        template.set(Template.Node.PERSONAL_BALANCE);
        template.add("balance", getHoldings().toString());

        Messaging.send(player, tag + template.parseRaw());
    }

    public Holdings getHoldings() {
        return new Holdings(this.name);
    }

    public Integer getStatus() {
        return Queried.getStatus(this.name);
    }

    /** UUID игрока для современных API; null, если ядро не может его вернуть. */
    public UUID getUniqueId() {
        // Vault создаёт счета по UUID, если OfflinePlayer не знает ника.
        if(name != null)
            try {
                return UUID.fromString(name.trim());
            } catch (IllegalArgumentException ignored) { }

        if(iConomy.Server == null)
            return null;

        try {
            org.bukkit.OfflinePlayer offline = iConomy.Server.getOfflinePlayer(name);
            return offline == null ? null : offline.getUniqueId();
        } catch (Throwable ex) {
            return null;
        }
    }

    public void setStatus(int status) {
        Queried.setStatus(this.name, status);
    }

    /** Возвращает факт записи, не меняя прежний API setStatus. */
    public boolean setStatusChecked(int status) {
        return Queried.setStatusChecked(this.name, status);
    }

    public boolean remove() {
        return Queried.removeAccount(this.name);
    }

    @Override
    public String toString() {
        Template template = iConomy.newTemplate();
        // Раньше возвращались сырые маркеры <green>/<white> без обработки.
        String tag = template.color(Template.Node.TAG_MONEY);
        template.set(Template.Node.PLAYER_BALANCE);
        template.add("name", name);
        template.add("balance", getHoldings().toString());

        return tag + template.parse();
    }
}
