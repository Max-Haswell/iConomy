package com.iCo.handlers;

import java.util.LinkedHashMap;

import com.iCo.command.Handler;
import com.iCo.command.Parser.Argument;
import com.iCo.command.exceptions.InvalidUsage;

import com.iCo.iConomy;
import com.iCo.system.Account;
import com.iCo.system.Accounts;
import com.iCo.system.Holdings;
import com.iCo.system.Queried;
import com.iCo.util.Common;

import com.iCo.util.Messaging;
import com.iCo.util.Template;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public class Payment extends Handler {

    private Accounts Accounts = new Accounts();

    public Payment(iConomy plugin) {
        super(plugin);
    }

    @Override
    public boolean perform(CommandSender sender, LinkedHashMap<String, Argument> arguments) throws InvalidUsage {
        Template template = newTemplate();
        if(!hasPermissions(sender, "pay"))
            throw new InvalidUsage("You do not have permission to do that.");

        if(isConsole(sender)) {
            Messaging.send(sender, "`rCannot remove money from a non-living organism.");
            return false;
        }

        Player from = (Player) sender;
        String name = arguments.get("name").getStringValue();
        String tag = template.raw(Template.Node.TAG_MONEY);
        Double amount;

        if(name.equals("0"))
            throw new InvalidUsage("Missing <white>name<rose>: /money pay <name> <amount>");

        if(arguments.get("amount").getStringValue().equals("empty"))
            throw new InvalidUsage("Missing <white>amount<rose>: /money pay <name> <amount>");

        amount = positiveAmount(arguments.get("amount"), false);

        if(amount < 0.1)
            throw new InvalidUsage("Invalid <white>amount<rose>, cannot be less than 0.1");

        if(Common.matches(from.getName(), name)) {
            template.set(Template.Node.PAYMENT_SELF);
            Messaging.send(sender, template.parseRaw());
            return false;
        }

        if(!Accounts.exists(name)) {
            template.set(Template.Node.ERROR_ACCOUNT);
            template.add("name", name);

            Messaging.send(sender, tag + template.parseRaw());
            return false;
        }

        Account holder = new Account(from.getName());
        Holdings holdings = holder.getHoldings();

        if(holdings.getBalance() < amount) {
            template.set(Template.Node.ERROR_FUNDS);
            Messaging.send(sender, tag + template.parseRaw());
            return false;
        }

        // Одна транзакция вместо двух независимых записей: при сбое зачисления
        // списание откатывается и деньги не пропадают.
        if(!Queried.transfer(from.getName(), name, amount)) {
            template.set(Template.Node.ERROR_FUNDS);
            Messaging.send(sender, tag + template.parseRaw());
            return false;
        }

        template.set(Template.Node.PAYMENT_TO);
        template.add("name", name);
        template.add("amount", iConomy.format(amount));
        Messaging.send(sender, tag + template.parseRaw());

        Player to = iConomy.Server.getPlayer(name);

        if(to != null) {
            template.set(Template.Node.PAYMENT_FROM);
            template.add("name", from.getName());
            template.add("amount", iConomy.format(amount));

            Messaging.send(to, tag + template.parseRaw());
        }

        return true;
    }
}
