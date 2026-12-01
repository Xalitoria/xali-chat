package de.myzelyam.api.vanish;

import com.velocitypowered.api.proxy.Player;

public class VelocityPlayerHideEvent {
    private final Player player;
    public VelocityPlayerHideEvent(Player player) { this.player = player; }
    public Player getPlayer() { return player; }
}
