package azzam.core.npc;


import azzam.core.util.MiniMessageText;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Cross-client NPC dialogue rendered as a normal inventory, including Connect-managed Bedrock clients using standard inventory translation. */
public final class NpcDialogueMenuService implements Listener {
    private static final int MENU_SIZE = 27;
    private static final int TEXT_SLOT = 13;
    private static final int CONTINUE_SLOT = 22;
    private static final int CLOSE_SLOT = 26;

    public NpcDialogueMenuService() {}

    public record Page(String heading, List<String> lines) {
        public Page {
            lines = List.copyOf(lines);
        }
    }

    /** use a plain chest inventory and item-based Continue control instead of client-specific dialog APIs. */
    public void open(Player player, String title, List<Page> pages, String finalButtonLabel,
                     Consumer<Player> onFinish) {
        if (pages == null || pages.isEmpty()) {
            if (onFinish != null) onFinish.accept(player);
            return;
        }
        openPage(player, title, pages, 0, finalButtonLabel, onFinish);
    }

    private void openPage(Player player, String title, List<Page> pages, int pageIndex,
                          String finalButtonLabel, Consumer<Player> onFinish) {
        if (!player.isOnline()) return;
        Holder holder = new Holder(player.getUniqueId(), pages, pageIndex, finalButtonLabel, onFinish);
        Inventory inventory = Bukkit.createInventory(holder, MENU_SIZE, MiniMessageText.parse(title));
        holder.inventory = inventory;

        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int slot = 0; slot < MENU_SIZE; slot++) inventory.setItem(slot, filler);

        Page page = pages.get(pageIndex);
        inventory.setItem(TEXT_SLOT, item(Material.WRITABLE_BOOK, "<gold><bold>" + page.heading(), page.lines()));
        // the Continue item is an actual inventory control, so Java and Connect-translated Bedrock players use the same flow.
        String buttonLabel = pageIndex + 1 < pages.size() ? "<green><bold>Continue"
                : (finalButtonLabel == null || finalButtonLabel.isBlank() ? "<green><bold>Continue" : finalButtonLabel);
        inventory.setItem(CONTINUE_SLOT, item(Material.LIME_DYE, buttonLabel, List.of(
                pageIndex + 1 < pages.size() ? "<gray>Go to the next page." : "<gray>Continue with this NPC.")));
        inventory.setItem(CLOSE_SLOT, item(Material.BARRIER, "<red>Close", List.of("<gray>Close this conversation.")));
        player.openInventory(inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Holder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || !holder.player.equals(player.getUniqueId())
                || event.getClickedInventory() != event.getView().getTopInventory()) return;

        if (event.getRawSlot() == CLOSE_SLOT) {
            player.closeInventory();
            return;
        }
        if (event.getRawSlot() != CONTINUE_SLOT) return;

        if (holder.pageIndex + 1 < holder.pages.size()) {
            openPage(player, event.getView().getTitle(), holder.pages, holder.pageIndex + 1,
                    holder.finalButtonLabel, holder.onFinish);
            return;
        }

        player.closeInventory();
        // run the selected NPC action only after the player presses the final Continue button.
        if (holder.onFinish != null) holder.onFinish.accept(player);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        // nPC dialogue titles, buttons, and lore are parsed as MiniMessage components for consistent Java/Bedrock labels. i keep viewer state local because broadcasting cosmetic head turns is needless server-side theatre.
        meta.displayName(MiniMessageText.parse(name));
        meta.lore(lore.stream().map(MiniMessageText::parse).toList());
        stack.setItemMeta(meta);
        return stack;
    }


    private static final class Holder implements InventoryHolder {
        private final UUID player;
        private final List<Page> pages;
        private final int pageIndex;
        private final String finalButtonLabel;
        private final Consumer<Player> onFinish;
        private Inventory inventory;

        private Holder(UUID player, List<Page> pages, int pageIndex, String finalButtonLabel,
                       Consumer<Player> onFinish) {
            this.player = player;
            this.pages = pages;
            this.pageIndex = pageIndex;
            this.finalButtonLabel = finalButtonLabel;
            this.onFinish = onFinish;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
