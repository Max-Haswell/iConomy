package com.iCo.command;

import java.util.LinkedHashMap;
import java.util.List;

import com.iCo.iConomy;
import com.iCo.command.Parser.Argument;
import com.iCo.command.exceptions.InvalidUsage;
import com.iCo.util.Messaging;
import com.iCo.util.Template;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public abstract class Handler {

    protected final iConomy plugin;

    public Handler(iConomy plugin) {
        this.plugin = plugin;
    }

    /** Свежий контекст шаблона на каждое сообщение/команду. */
    protected Template newTemplate() {
        return iConomy.newTemplate();
    }

    public abstract boolean perform(CommandSender sender, LinkedHashMap<String, Argument> arguments) throws InvalidUsage;

    protected static boolean isConsole(CommandSender sender) {
        return !(sender instanceof Player);
    }


    protected boolean hasPermissions(CommandSender sender, String command) {
        return plugin.hasPermissions(sender, command);
    }

    /**
     * Сумма команды: только конечное положительное число. Раньше отрицательное
     * значение инвертировало операцию: `/money give -100` снимало деньги,
     * `/money take -100` выдавало их, а `/money set -100` создавало долг.
     *
     * @param allowZero разрешить ноль (для `/money set`)
     */
    protected static double positiveAmount(Parser.Argument argument, boolean allowZero) throws InvalidUsage {
        if(argument == null)
            throw new InvalidUsage("Invalid <white>amount<rose>, must be a positive number.");
        double amount;
        try {
            amount = argument.getDoubleValue().doubleValue();
        } catch (NumberFormatException ex) {
            throw new InvalidUsage("Invalid <white>amount<rose>, must be double.");
        }

        if (Double.isInfinite(amount) || Double.isNaN(amount)
                || (allowZero ? amount < 0.0 : amount <= 0.0))
            throw new InvalidUsage("Invalid <white>amount<rose>, must be a positive number.");

        return amount;
    }

    protected static Player getPlayer(CommandSender sender, String[] args, int index) {
        if (sender == null)
            return null;
        if (args != null && args.length > index && args[index] != null) {
            List<Player> players = sender.getServer().matchPlayer(args[index]);

            if (players.isEmpty()) {
                Messaging.send(sender, "Could not find player with the name: " + args[index]);
                return null;
            } else {
                return players.get(0);
            }
        } else {
            if (isConsole(sender))
                return null;
            else
                return (Player)sender;
        }
    }
}
