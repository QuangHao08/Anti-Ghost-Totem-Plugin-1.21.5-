package hao.oml.antiTotemGhost;

import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

public class AntiTotemGhostListener implements Listener {

    // Ngưỡng bù trễ mạng (Ping Compensation Window): 150ms
    private static final long PING_COMPENSATION_THRESHOLD_MS = 150L;

    // Ngưỡng chống Spam Packet từ Hack-Client: 10ms
    private static final long ANTI_SPAM_THRESHOLD_MS = 10L;

    // Fastutil Map: EntityID (int) -> Timestamp (long)
    // Tránh hoàn toàn việc tạo rác Object trên Heap RAM
    private final Int2LongOpenHashMap totemSwapTimestamps;

    public AntiTotemGhostListener() {
        this.totemSwapTimestamps = new Int2LongOpenHashMap();
        // Giá trị mặc định trả về khi không tìm thấy entityID trong map
        this.totemSwapTimestamps.defaultReturnValue(-1L);
    }

    /**
     * Lắng nghe sự kiện phím F (Đổi tay vật phẩm)
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        ItemStack offHandItem = event.getOffHandItem();
        if (offHandItem != null && offHandItem.getType() == Material.TOTEM_OF_UNDYING) {
            recordTotemIntent(event.getPlayer());
        }
    }

    /**
     * Lắng nghe sự kiện bấm click kho đồ (Chuyển Totem vào tay trái/phải qua Inventory)
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        ItemStack currentItem = event.getCurrentItem();
        ItemStack cursorItem = event.getCursor();

        if ((currentItem != null && currentItem.getType() == Material.TOTEM_OF_UNDYING) ||
                (cursorItem != null && cursorItem.getType() == Material.TOTEM_OF_UNDYING)) {
            recordTotemIntent(player);
        }
    }

    /**
     * Ghi nhận thời điểm thao tác Totem hợp lệ (kèm phòng thủ Anti-Spam)
     */
    private void recordTotemIntent(Player player) {
        int entityId = player.getEntityId();
        long now = System.currentTimeMillis();
        long lastTimestamp = totemSwapTimestamps.get(entityId);

        // Chặn Hack-Client spam packet đổi tay liên tục gây ngập bộ nhớ
        if (lastTimestamp != -1L && (now - lastTimestamp) < ANTI_SPAM_THRESHOLD_MS) {
            return;
        }

        totemSwapTimestamps.put(entityId, now);
    }

    /**
     * XỬ LÝ LÕI: Phán định chết & Kích hoạt cứu sống bù trễ mạng
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFatalDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        // 1. Kiểm tra sát thương có đủ gây chết người hay không
        if (event.getFinalDamage() < player.getHealth()) return;

        int entityId = player.getEntityId();
        long lastSwap = totemSwapTimestamps.get(entityId);

        // 2. Nếu người chơi chưa từng thao tác Totem -> Bỏ qua
        if (lastSwap == -1L) return;

        long deltaTime = System.currentTimeMillis() - lastSwap;

        // 3. Kiểm tra cửa sổ thời gian 150ms (Ping Compensation)
        if (deltaTime <= PING_COMPENSATION_THRESHOLD_MS) {

            // 4. CHỐNG DUPE ĐÒ: Buộc phải tìm và trừ đúng 1 Totem trong kho đồ
            if (consumeTotem(player)) {
                // Hủy sự kiện chết
                event.setCancelled(true);

                // Kích hoạt hiệu ứng hồi sinh chuẩn Vanilla
                applyVanillaTotemResurrection(player);

                // DỌN RÁC BỘ NHỚ: Xóa ngay lập tức để tránh cứu sống 2 lần
                totemSwapTimestamps.remove(entityId);
            }
        }
    }

    /**
     * Kiểm tra và trừ vật phẩm Totem theo thứ tự ưu tiên: OffHand -> MainHand -> Inventory
     * @return true nếu đã trừ thành công 1 Totem, false nếu kho đồ không có Totem
     */
    private boolean consumeTotem(Player player) {
        PlayerInventory inventory = player.getInventory();

        // Ưu tiên 1: Tay trái (Off-Hand)
        ItemStack offHand = inventory.getItemInOffHand();
        if (offHand.getType() == Material.TOTEM_OF_UNDYING) {
            decrementItem(offHand);
            inventory.setItemInOffHand(offHand);
            return true;
        }

        // Ưu tiên 2: Tay phải (Main-Hand)
        ItemStack mainHand = inventory.getItemInMainHand();
        if (mainHand.getType() == Material.TOTEM_OF_UNDYING) {
            decrementItem(mainHand);
            inventory.setItemInMainHand(mainHand);
            return true;
        }

        // Ưu tiên 3: Quét toàn bộ kho đồ chính (Trường hợp lag đổi ô Hotbar)
        int slot = inventory.first(Material.TOTEM_OF_UNDYING);
        if (slot >= 0) {
            ItemStack item = inventory.getItem(slot);
            if (item != null) {
                decrementItem(item);
                inventory.setItem(slot, item);
                return true;
            }
        }

        return false;
    }

    private void decrementItem(ItemStack item) {
        int amount = item.getAmount();
        if (amount <= 1) {
            item.setAmount(0);
            item.setType(Material.AIR);
        } else {
            item.setAmount(amount - 1);
        }
    }

    /**
     * Tái tạo trạng thái sống, buff hiệu ứng và gửi Packet hoạt ảnh Totem
     */
    private void applyVanillaTotemResurrection(Player player) {
        // 1. Phục hồi 1.0 HP (Nửa trái tim) và xóa hiệu ứng xấu
        player.setHealth(1.0);
        player.setFireTicks(0);
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));

        // 2. Cấp Buff chuẩn Vanilla (Regen II - 45s, Absorption II - 5s, Fire Resistance - 40s)
        player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 900, 1));
        player.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 100, 1));
        player.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 800, 0));

        // 3. Hiệu ứng âm thanh & Particle từ World
        World world = player.getWorld();
        world.playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 1.0f, 1.0f);
        world.spawnParticle(Particle.TOTEM_OF_UNDYING, player.getLocation().add(0, 1, 0), 70, 0.5, 0.7, 0.5, 0.3);

        // 4. Gửi NMS Entity Status Packet (Status 35 - Totem Resurrect Animation)
        sendTotemStatusPacket(player);
    }

    /**
     * Gửi PacketPlayOutEntityStatus (Mojang mapped: ClientboundEntityEventPacket)
     * Kích hoạt hoạt ảnh Totem bay lên giữa màn hình Client
     */
    private void sendTotemStatusPacket(Player player) {
        try {
            // Sử dụng Bukkit API native cho Minecraft 1.21+ (EntityEffect.TOTEM_RESURRECT = status 35)
            // Phương thức này bên dưới CraftBukkit sẽ tự động build và broadcast ClientboundEntityEventPacket(entity, (byte) 35)
            player.playEffect(org.bukkit.EntityEffect.TOTEM_RESURRECT);
        } catch (Exception e) {
            // Fallback: Reflection NMS trực tiếp cho 1.21.5 nếu chạy custom fork
            try {
                Object craftPlayer = player.getClass().getMethod("getHandle").invoke(player);
                Class<?> packetClass = Class.forName("net.minecraft.network.protocol.game.ClientboundEntityEventPacket");
                Class<?> entityClass = Class.forName("net.minecraft.world.entity.Entity");

                // Status 35 là entity status code cho hoạt ảnh Totem Pop
                Constructor<?> constructor = packetClass.getConstructor(entityClass, byte.class);
                Object packet = constructor.newInstance(craftPlayer, (byte) 35);

                Object connection = craftPlayer.getClass().getField("connection").get(craftPlayer);
                Method sendMethod = connection.getClass().getMethod("send", Class.forName("net.minecraft.network.protocol.Packet"));
                sendMethod.invoke(connection, packet);
            } catch (Exception ex) {
                Bukkit.getLogger().warning("[AntiTotemGhost] Không thể gửi gói tin NMS Totem Animation: " + ex.getMessage());
            }
        }
    }

    /**
     * DỌN RÁC BỘ NHỚ: Ngăn rò rỉ RAM khi người chơi thoát server
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        totemSwapTimestamps.remove(event.getPlayer().getEntityId());
    }
}