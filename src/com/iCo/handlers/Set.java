package com.iCo.handlers;

import java.util.LinkedHashMap;

import com.iCo.command.Handler;
import com.iCo.command.Parser.Argument;
import com.iCo.command.exceptions.InvalidUsage;

import com.iCo.iConomy;
import com.iCo.system.Account;
import com.iCo.system.Accounts;

import com.iCo.util.Messaging;
import com.iCo.util.Template;

import org.bukkit.command.CommandSender;

public class Set extends Handler {
    private Accounts Accounts = new Accounts();

    public Set(iConomy plugin) {
        super(plugin);
    }

    @Override
    public boolean perform(CommandSender sender, LinkedHashMap<String, Argument> arguments) throws InvalidUsage {
        Template template = newTemplate();
        if(!hasPermissions(sender, "set"))
            throw new InvalidUsage("You do not have permission to do that.");

        String name = arguments.get("name").getStringValue();
        String tag = template.tag();
        Double amount;

        if(name.equals("0"))
            throw new InvalidUsage("Missing <white>name<rose>: /money set <name> <amount>");

        if(arguments.get("amount").getStringValue().equals("empty"))
            throw new InvalidUsage("Missing <white>amount<rose>: /money set <name> <amount>");

        amount = positiveAmount(arguments.get("amount"), true);

        if(!Accounts.exists(name)) {
            template.set(Template.Node.ERROR_ACCOUNT);
            template.add("name", name);

            Messaging.send(sender, tag + template.parseRaw());
            return false;
        }

        Account account = new Account(name);
        if(!account.getHoldings().setBalanceChecked(amount))
            throw new InvalidUsage("<rose>Balance update failed or was cancelled.");

        template.set(Template.Node.PLAYER_SET);
        template.add("name", name);
        template.add("amount", account.getHoldings().toString());

        Messaging.send(sender, tag + template.parseRaw());
        return true;
    }
}
