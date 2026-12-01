package de.myzelyam.api.vanish;

import java.util.List;
import java.util.UUID;
import org.bukkit.entity.Player;
import pvstub.PvStub;

/** The part of PremiumVanish's API that XaliChat, XaliStaff and util use, backed by the stand-in. */
public class VanishAPI {
    public static List<UUID> getInvisiblePlayers() { return PvStub.get().invisible(); }
    public static List<UUID> getAllInvisiblePlayers() { return PvStub.get().invisible(); }
    public static boolean isInvisible(Player player) { return PvStub.get().isInvisible(player.getUniqueId()); }
    public static boolean isInvisibleOffline(UUID id) { return PvStub.get().isInvisible(id); }
    public static void hidePlayer(Player player) { PvStub.get().set(player, true); }
    public static void showPlayer(Player player) { PvStub.get().set(player, false); }
    public static int getLayeredUsePermissionLevel(Player player) { return PvStub.level(player, "pv.use"); }
    public static int getLayeredSeePermissionLevel(Player player) { return PvStub.level(player, "pv.see"); }
    public static boolean canSee(Player viewer, Player target) { return PvStub.get().canSee(viewer, target); }
}
