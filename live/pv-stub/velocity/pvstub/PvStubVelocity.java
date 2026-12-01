package pvstub;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import de.myzelyam.api.vanish.VelocityPlayerHideEvent;
import de.myzelyam.api.vanish.VelocityPlayerShowEvent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;

/**
 * The proxy half of the PremiumVanish stand-in (live tests of XaliChat only): it learns who is vanished from the servers' stand-in on `premiumvanish:sync`
 * (believed only from the server the player is on), and judges `canSee` with the same layered levels, from the permissions the proxy's permission plugin gives.
 */
public final class PvStubVelocity {
    private static PvStubVelocity instance;
    private final ProxyServer proxy;
    private final Logger logger;
    private final MinecraftChannelIdentifier channel = MinecraftChannelIdentifier.from("premiumvanish:sync");
    private final Set<UUID> invisible = ConcurrentHashMap.newKeySet();

    @Inject
    public PvStubVelocity(ProxyServer proxy, Logger logger) { this.proxy = proxy; this.logger = logger; instance = this; }

    public static PvStubVelocity get() { return instance; }

    @Subscribe
    public void init(ProxyInitializeEvent event) {
        proxy.getChannelRegistrar().register(channel);
        logger.info("PremiumVanish stand-in (proxy) ready");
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

    @Subscribe
    public void onMessage(PluginMessageEvent event) {
        if (!event.getIdentifier().equals(channel)) return;
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (!(event.getSource() instanceof ServerConnection from)) return;
        String[] parts = new String(event.getData(), StandardCharsets.UTF_8).split("\\|");
        if (parts.length != 2) return;
        UUID id = UUID.fromString(parts[0]);
        // Only the server the player is on may say.
        if (!from.getPlayer().getUniqueId().equals(id)) return;
        boolean now = parts[1].equals("1");
        boolean changed = now ? invisible.add(id) : invisible.remove(id);
        if (!changed) return;
        logger.info("{} {}", from.getPlayer().getUsername(), now ? "vanished" : "shown");
        proxy.getEventManager().fireAndForget(now ? new VelocityPlayerHideEvent(from.getPlayer()) : new VelocityPlayerShowEvent(from.getPlayer()));
    }
}
