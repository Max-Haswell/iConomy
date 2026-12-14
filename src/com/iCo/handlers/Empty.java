package com.iCo.handlers;

import java.util.LinkedHashMap;

import com.iCo.command.Handler;
import com.iCo.command.Parser.Argument;
import com.iCo.command.exceptions.InvalidUsage;

import com.iCo.iConomy;
import com.iCo.system.Accounts;

import com.iCo.util.Messaging;
import com.iCo.util.Template;

import org.bukkit.command.CommandSender;

public class Empty extends Handler {

    private Accounts Accounts = new Accounts();

    public Empty(iConomy plugin) {
        super(plugin);
    }

    @Override
    public boolean perform(CommandSender sender, LinkedHashMap<String, Argument> arguments) throws InvalidUsage {
        Template template = newTemplate();
        if(!hasPermissions(sender, "empty"))
            throw new InvalidUsage("You do not have permission to do that.");

        Accounts.empty();

        String tag = template.raw(Template.Node.TAG_MONEY);
        template.set(Template.Node.ACCOUNTS_EMPTY);
        Messaging.send(sender, tag + template.parseRaw());

        return true;
    }
}
