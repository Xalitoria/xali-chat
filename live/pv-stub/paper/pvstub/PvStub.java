package pvstub;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * A stand-in for PremiumVanish (live tests of XaliChat only; the real plugin is paid and is not in this repository). It is named PremiumVanish and provides
 * `de.myzelyam.api.vanish.VanishAPI` with the layered permissions PremiumVanish has: a vanished player has a use level (the highest `pv.use.level<n>`, 1 for `pv.use`),
 * a viewer a see level (the highest `pv.see.level<n>`, 1 for `pv.see`), and the viewer sees the vanished player when their see level is not lower than the use level.
 * Vanishing sets the `vanished` metadata, hides the player from the viewers who cannot see them, and tells the proxy's stand-in on `premiumvanish:sync`.
 * `/vanish [player]` toggles; the console must name a player.
 */
public final class PvStub extends JavaPlugin implements Listener {
    public static final String CHANNEL = "premiumvanish:sync";
    private static PvStub instance;
    private final Set<UUID> invisible = ConcurrentHashMap.newKeySet();

    public static PvStub get() { return instance; }

    @Override
    public void onEnable() {
        instance = this;
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getMessenger().registerOutgoingPluginChannel(this, CHANNEL);
        // A permission may change while someone is vanished (LuckPerms through Redis): visibility is worked out again every second.
        getServer().getGlobalRegionScheduler().runAtFixedRate(this, t -> {
            for (UUID id : invisible) { Player target = getServer().getPlayer(id); if (target != null) refresh(target); }
        }, 20, 20);
        getLogger().info("PremiumVanish stand-in enabled (layered see levels)");
    }

    public List<UUID> invisible() { return new ArrayList<>(invisible); }

    public boolean isInvisible(UUID id) { return invisible.contains(id); }

    public static int level(Player player, String base) {
        for (int i = 100; i >= 1; i--) if (player.hasPermission(base + ".level" + i)) return i;
        return player.hasPermission(base) ? 1 : 0;
    }

    public boolean canSee(Player viewer, Player target) {
        if (viewer.getUniqueId().equals(target.getUniqueId())) return true;
        if (!invisible.contains(target.getUniqueId())) return true;
        return level(viewer, "pv.see") >= Math.max(1, level(target, "pv.use"));
    }

    public void set(Player target, boolean vanished) {
        if (vanished) {
            invisible.add(target.getUniqueId());
            target.setMetadata("vanished", new FixedMetadataValue(this, true));
        } else {
            invisible.remove(target.getUniqueId());
            target.removeMetadata("vanished", this);
        }
        refresh(target);
        sync(target);
        getLogger().info(target.getName() + (vanished ? " vanished" : " is visible") + " (use level " + level(target, "pv.use") + ")");
    }

    /** Hides or shows [target] for everyone online, each viewer on their own region. */
    private void refresh(Player target) {
        for (Player viewer : getServer().getOnlinePlayers()) {
            if (viewer.equals(target)) continue;
            boolean see = canSee(viewer, target);
            viewer.getScheduler().run(this, t -> { if (see) viewer.showPlayer(this, target); else viewer.hidePlayer(this, target); }, null);
        }
    }

    private void sync(Player target) {
        byte[] data = (target.getUniqueId() + "|" + (invisible.contains(target.getUniqueId()) ? "1" : "0")).getBytes(StandardCharsets.UTF_8);
        target.sendPluginMessage(this, CHANNEL, data);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        // A vanished player stays vanished across a reconnect (the proxy forgets, so it is told again), and the newcomer hides who they may not see.
        if (invisible.contains(joined.getUniqueId())) { joined.setMetadata("vanished", new FixedMetadataValue(this, true)); sync(joined); }
        for (UUID id : invisible) {
            Player other = getServer().getPlayer(id);
            if (other != null && !canSee(joined, other)) joined.getScheduler().run(this, t -> joined.hidePlayer(this, other), null);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player target = args.length > 0 ? getServer().getPlayerExact(args[0]) : sender instanceof Player p ? p : null;
        if (target == null) { sender.sendMessage("usage: /vanish <player>"); return true; }
        if (sender instanceof Player p && !p.equals(target)) return true;
        if (sender instanceof Player p && level(p, "pv.use") < 1) { sender.sendMessage("You do not have permission."); return true; }
        set(target, !invisible.contains(target.getUniqueId()));
        return true;
    }
}
