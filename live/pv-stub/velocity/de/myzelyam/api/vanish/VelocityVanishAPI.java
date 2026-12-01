package de.myzelyam.api.vanish;

import com.velocitypowered.api.proxy.Player;
import java.util.List;
import java.util.UUID;
import pvstub.PvStubVelocity;

/** The part of PremiumVanish's Velocity API that XaliChat, XaliFriends and XaliStaff use, backed by the stand-in. */
public class VelocityVanishAPI {
    public static List<UUID> getInvisiblePlayers() { return PvStubVelocity.get().invisible(); }
    public static List<UUID> getAllInvisiblePlayers() { return PvStubVelocity.get().invisible(); }
    public static boolean isInvisible(Player player) { return PvStubVelocity.get().isInvisible(player.getUniqueId()); }
    public static int getLayeredUsePermissionLevel(Player player) { return PvStubVelocity.level(player, "pv.use"); }
    public static int getLayeredSeePermissionLevel(Player player) { return PvStubVelocity.level(player, "pv.see"); }
    public static boolean canSee(Player viewer, Player target) { return PvStubVelocity.get().canSee(viewer, target); }
}
