package hao.oml.antiTotemGhost;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

public final class AntiTotemGhost extends JavaPlugin {

    @Override
    public void onEnable() {
        // Đăng ký Listener vào Bukkit Event Bus
        Bukkit.getPluginManager().registerEvents(new AntiTotemGhostListener(), this);
        getLogger().info("[AntiTotemGhost] Da kich hoat he thong Anti-Totem Ghosting (150ms Ping Comp).");
    }

    @Override
    public void onDisable() {
        getLogger().info("[AntiTotemGhost] Da tat plugin.");
    }
}