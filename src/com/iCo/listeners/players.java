package com.iCo.listeners;

import com.iCo.system.Accounts;
import com.iCo.system.Queried;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerJoinEvent;

public class players implements Listener {

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Accounts accounts = new Accounts();
        Player player = event.getPlayer();

        if(player != null && !Queried.isRemoved(player.getName()))
            if(!accounts.exists(player.getName()))
                accounts.create(player.getName());
    }
}
