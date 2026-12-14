package com.vprac.kit;

import com.vprac.VpracPlugin;
import com.vprac.arena.ArenaData;
import com.vprac.ui.CustomKitHolder;
import com.vprac.util.ItemTooltips;
import com.vprac.util.Texts;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.potion.PotionType;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Persistent, per-player custom-kit editor and its inventory-based workflow. */
public final class CustomKitManager implements Listener {
    private static final int[] CUSTOM_SLOTS = {10, 12, 14, 16, 28, 30, 32, 34};
    private static final int[] GEAR_SLOTS = {45, 46, 47, 48};
    private static final int[] CATALOG_SLOTS = buildCatalogSlots();
    private static final int[] FIRST_PAGE_CATALOG_SLOTS = buildFirstPageCatalogSlots();
    private static final BinaryTagHolder EMPTY_TAG = BinaryTagHolder.binaryTagHolder("{}");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private final VpracPlugin plugin;
    private final File file;
    private YamlConfiguration data;
    private final Map<UUID, Draft> drafts = new ConcurrentHashMap<>();

    public CustomKitManager(VpracPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "custom-kits.yml");
        load();
    }

    private static int[] buildCatalogSlots() {
        int[] slots = new int[32];
        int n = 0;
        for (int slot = 10; slot <= 43; slot++) if (slot != 18 && slot != 26) slots[n++] = slot;
        return slots;
    }

    /** Later pages reserve slot 18 for Previous Page and slot 26 for Next Page. */
    private static int[] buildFirstPageCatalogSlots() {
        int[] slots = new int[33];
        int n = 0;
        for (int slot = 10; slot <= 43; slot++) if (slot != 26) slots[n++] = slot;
        return slots;
    }

    private void load() {
        if (!plugin.getDataFolder().exists()) plugin.getDataFolder().mkdirs();
        if (!file.exists()) {
            try { file.createNewFile(); }
            catch (IOException exception) { plugin.getLogger().severe("Could not create custom-kits.yml: " + exception.getMessage()); }
        }
        data = YamlConfiguration.loadConfiguration(file);
    }

    public List<SavedCustomKit> getSavedKits(UUID owner) {
        if (owner == null) return List.of();
        List<SavedCustomKit> result = new ArrayList<>();
        for (int slot = 1; slot <= CUSTOM_SLOTS.length; slot++) {
            String base = path(owner, slot);
            if (!data.contains(base + ".contents")) continue;
            ItemStack[] contents = readItems(data.getList(base + ".contents"), 36);
            ItemStack[] armor = readItems(data.getList(base + ".armor"), 4);
            Object offhandObject = data.get(base + ".offhand");
            ItemStack offhand = offhandObject instanceof ItemStack stack ? stack.clone() : null;
            Object iconObject = data.get(base + ".icon-item");
            ItemStack icon = iconObject instanceof ItemStack stack ? stack.clone() : null;
            if (icon == null || icon.getType().isAir()) {
                Material material = parseMaterial(data.getString(base + ".icon", "DIAMOND_SWORD"));
                icon = new ItemStack(material == null ? Material.DIAMOND_SWORD : material);
            }
            icon.setAmount(1);
            String name = data.getString(base + ".name", "Custom Kit " + slot);
            String sourceKit = data.getString(base + ".source-kit");
            String internalId = "custom-" + owner.toString().replace("-", "") + "-" + slot;
            result.add(new SavedCustomKit(slot, name, icon,
                    new KitData(internalId, contents, armor, offhand, icon.getType()), sourceKit,
                    data.getString(base + ".arena-id"), readCustomKitRules(base)));
        }
        return List.copyOf(result);
    }

    /** Saved kits that this currently-online player is authorized to select in a duel. */
    public CustomKitRules rulesForDraft(UUID owner) {
        Draft draft = owner == null ? null : drafts.get(owner);
        return draft == null ? null : new CustomKitRules(draft.flags, draft.roundsToWin,
                draft.tntIgnitionSeconds, draft.creeperIgnitionSeconds);
    }

    public List<SavedCustomKit> getAvailableSavedKits(Player owner) {
        if (owner == null || !owner.isOnline()) return List.of();
        return getSavedKits(owner.getUniqueId()).stream()
                .filter(saved -> hasSlotAccess(owner, saved.slot()))
                .toList();
    }

    public record CustomKitRules(Map<KitRulesManager.Rule, Boolean> enabled, int roundsToWin,
                                 int tntIgnitionSeconds, int creeperIgnitionSeconds) {
        public CustomKitRules {
            enabled = enabled == null ? Map.of() : Map.copyOf(enabled);
            roundsToWin = Math.max(1, Math.min(25, roundsToWin));
            tntIgnitionSeconds = Math.max(0, Math.min(5, tntIgnitionSeconds));
            creeperIgnitionSeconds = Math.max(0, Math.min(5, creeperIgnitionSeconds));
        }
        public boolean isEnabled(KitRulesManager.Rule rule) {
            return enabled.getOrDefault(rule, rule.defaultValue());
        }
    }

    public record SavedCustomKit(int slot, String name, ItemStack icon, KitData kitData, String sourceKitId,
                                 String selectedArenaId, CustomKitRules rules) {
        public SavedCustomKit {
            icon = icon == null ? new ItemStack(Material.DIAMOND_SWORD) : icon.clone();
            kitData = kitData == null ? null : new KitData(kitData.id(), kitData.contents(), kitData.armor(), kitData.offhand(), kitData.icon());
            rules = rules == null ? new CustomKitRules(Map.of(), 1, 2, 2) : rules;
        }
        @Override public ItemStack icon() { return icon.clone(); }
        @Override public KitData kitData() { return kitData == null ? null : new KitData(kitData.id(), kitData.contents(), kitData.armor(), kitData.offhand(), kitData.icon()); }
    }

    private CustomKitRules defaultCustomKitRules(String sourceKitId) {
        EnumMap<KitRulesManager.Rule, Boolean> enabled = new EnumMap<>(KitRulesManager.Rule.class);
        for (KitRulesManager.Rule rule : KitRulesManager.Rule.values()) {
            enabled.put(rule, sourceKitId == null || sourceKitId.isBlank()
                    ? rule.defaultValue() : plugin.getKitRulesManager().enabled(sourceKitId, rule));
        }
        int rounds = sourceKitId == null || sourceKitId.isBlank() ? 1 : plugin.getKitRulesManager().roundsToWin(sourceKitId);
        int tnt = sourceKitId == null || sourceKitId.isBlank() ? 2 : plugin.getKitRulesManager().tntIgnitionSeconds(sourceKitId);
        int creeper = sourceKitId == null || sourceKitId.isBlank() ? 2 : plugin.getKitRulesManager().creeperIgnitionSeconds(sourceKitId);
        return new CustomKitRules(enabled, rounds, tnt, creeper);
    }

    private CustomKitRules readCustomKitRules(String base) {
        String sourceKitId = data.getString(base + ".source-kit");
        CustomKitRules defaults = defaultCustomKitRules(sourceKitId);
        EnumMap<KitRulesManager.Rule, Boolean> enabled = new EnumMap<>(KitRulesManager.Rule.class);
        for (KitRulesManager.Rule rule : KitRulesManager.Rule.values()) {
            enabled.put(rule, data.getBoolean(base + ".rules.enabled." + rule.path(), defaults.isEnabled(rule)));
        }
        return new CustomKitRules(enabled,
                data.getInt(base + ".rules.rounds-to-win", defaults.roundsToWin()),
                data.getInt(base + ".rules.tnt-ignition-seconds", defaults.tntIgnitionSeconds()),
                data.getInt(base + ".rules.creeper-ignition-seconds", defaults.creeperIgnitionSeconds()));
    }

    public void openHome(Player player) {
        if (player == null || !player.isOnline()) return;
        CustomKitHolder holder = holder(CustomKitHolder.Type.HOME, player, 0, null, 0, -1);
        Inventory inventory = create(holder, 54, "&6&lCustom Kits");
        fill(inventory, Material.GRAY_STAINED_GLASS_PANE);
        for (int index = 0; index < CUSTOM_SLOTS.length; index++) {
            int slotNumber = index + 1;
            int guiSlot = CUSTOM_SLOTS[index];
            String path = path(player.getUniqueId(), slotNumber);
            boolean exists = data.contains(path + ".contents");
            boolean premium = slotNumber >= 5;
            Material icon = premium ? Material.NETHERITE_SWORD : Material.DIAMOND_SWORD;
            if (exists) {
                Object storedIcon = data.get(path + ".icon-item");
                if (storedIcon instanceof ItemStack stack && !stack.getType().isAir()) icon = stack.getType();
                else { Material configured = parseMaterial(data.getString(path + ".icon")); if (configured != null) icon = configured; }
            }
            String name = exists ? data.getString(path + ".name", "Custom Kit " + slotNumber) : "Custom kit " + slotNumber;
            List<String> lore = new ArrayList<>(List.of("", exists
                    ? "&7Click to edit this custom kit"
                    : "&7Click this to make a custom kit"));
            if (premium) {
                lore.add("");
                lore.add("&b&lRequire: &f" + requiredRank(slotNumber));
            }
            ItemStack item = menuItem(icon, "&b" + name, lore);
            Object storedIcon = data.get(path + ".icon-item");
            if (exists && storedIcon instanceof ItemStack stack) { item = stack.clone(); item.setAmount(1); ItemMeta im = item.getItemMeta(); im.displayName(menuText("&b" + name)); im.lore(lore.stream().map(this::menuLore).toList()); item.setItemMeta(im); }
            inventory.setItem(guiSlot, ItemTooltips.hideWeaponAttributes(item));
        }
        player.openInventory(inventory);
    }

    private void openCreate(Player player, int slotNumber) {
        CustomKitHolder holder = holder(CustomKitHolder.Type.CREATE, player, slotNumber, null, 0, -1);
        Inventory inventory = create(holder, 27, "&7Create a Custom Kit");
        fill(inventory, Material.GRAY_STAINED_GLASS_PANE);
        inventory.setItem(11, menuItem(Material.BOOKSHELF, "&b&lSelect Preset", List.of("", "&fSelect an existing kit to copy.")));
        inventory.setItem(15, menuItem(Material.PAPER, "&b&lFrom Scratch", List.of("", "&7Start with an empty inventory.")));
        player.openInventory(inventory);
    }

    private void openPresets(Player player, int slotNumber, int requestedPage) {
        List<String> kits = plugin.getKitManager().getKitIds();
        int pageCount = Math.max(1, (kits.size() + 44) / 45);
        int page = Math.max(0, Math.min(requestedPage, pageCount - 1));
        CustomKitHolder holder = holder(CustomKitHolder.Type.PRESETS, player, slotNumber, null, page, -1);
        Inventory inventory = create(holder, 54, "&7Select a Preset");
        fill(inventory, Material.GRAY_STAINED_GLASS_PANE);
        int start = page * 45;
        for (int i = start; i < Math.min(kits.size(), start + 45); i++) {
            String id = kits.get(i);
            int slot = i - start;
            inventory.setItem(slot, menuItem(plugin.getKitManager().getIconMaterial(id), "&b" + plugin.getKitManager().getDisplayName(id), List.of("&7Click to copy this kit.")));
            holder.mapChoice(slot, id);
        }
        if (page > 0) inventory.setItem(45, menuItem(Material.ARROW, "&ePrevious Page", List.of()));
        if (page + 1 < pageCount) inventory.setItem(51, menuItem(Material.ARROW, "&eNext Page", List.of()));
        inventory.setItem(53, menuItem(Material.BARRIER, "&cBack", List.of()));
        player.openInventory(inventory);
    }

    private void beginDraft(Player player, int slotNumber, KitData preset) {
        if (drafts.containsKey(player.getUniqueId())) closeDraft(player, false, false);
        PlayerInventory inv = player.getInventory();
        Draft draft = new Draft(slotNumber);
        draft.originalContents = cloneItems(inv.getStorageContents());
        draft.originalArmor = cloneItems(inv.getArmorContents());
        draft.originalCursor = clone(player.getItemOnCursor());
        draft.originalOffhand = clone(inv.getItemInOffHand());
        draft.originalHeldSlot = inv.getHeldItemSlot();
        draft.originalGameMode = player.getGameMode();
        draft.originalFood = player.getFoodLevel();
        draft.originalSaturation = player.getSaturation();
        draft.sourceKitId = preset == null ? null : preset.id();
        CustomKitRules initialRules = defaultCustomKitRules(draft.sourceKitId);
        draft.flags.putAll(initialRules.enabled());
        draft.roundsToWin = initialRules.roundsToWin();
        draft.tntIgnitionSeconds = initialRules.tntIgnitionSeconds();
        draft.creeperIgnitionSeconds = initialRules.creeperIgnitionSeconds();
        draft.contents = preset == null ? new ItemStack[36] : resize(preset.contents(), 36);
        draft.armor = preset == null ? new ItemStack[4] : resize(preset.armor(), 4);
        draft.offhand = preset == null ? null : preset.offhand();
        draft.icon = preset == null ? new ItemStack(slotNumber >= 5 ? Material.NETHERITE_SWORD : Material.DIAMOND_SWORD) : new ItemStack(plugin.getKitManager().getIconMaterial(preset.id()));
        draft.name = preset == null ? "Custom Kit " + slotNumber : "Custom " + plugin.getKitManager().getDisplayName(preset.id());
        String stored = path(player.getUniqueId(), slotNumber);
        if (data.contains(stored + ".contents")) {
            draft.name = data.getString(stored + ".name", draft.name);
            draft.sourceKitId = data.getString(stored + ".source-kit", draft.sourceKitId);
            draft.selectedArenaId = data.getString(stored + ".arena-id");
            ItemStack[] existing = readItems(data.getList(stored + ".contents"), 36);
            draft.contents = existing;
            draft.armor = readItems(data.getList(stored + ".armor"), 4);
            Object off = data.get(stored + ".offhand");
            draft.offhand = off instanceof ItemStack stack ? stack.clone() : null;
            Object icon = data.get(stored + ".icon-item");
            if (icon instanceof ItemStack stack) { draft.icon = stack.clone(); draft.icon.setAmount(1); }
            else {
                Material material = parseMaterial(data.getString(stored + ".icon"));
                if (material != null) draft.icon = new ItemStack(material);
            }
            CustomKitRules savedRules = readCustomKitRules(stored);
            draft.flags.putAll(savedRules.enabled());
            draft.roundsToWin = savedRules.roundsToWin();
            draft.tntIgnitionSeconds = savedRules.tntIgnitionSeconds();
            draft.creeperIgnitionSeconds = savedRules.creeperIgnitionSeconds();
        }
        drafts.put(player.getUniqueId(), draft);
        inv.clear();
        inv.setStorageContents(cloneItems(draft.contents));
        inv.setArmorContents(new ItemStack[4]);
        inv.setItemInOffHand(new ItemStack(Material.AIR));
        player.setItemOnCursor(new ItemStack(Material.AIR));
        player.setFoodLevel(20);
        player.setSaturation(20.0f);
        openEditor(player);
    }

    private void openEditor(Player player) {
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null) return;
        syncContents(player, draft);
        CustomKitHolder holder = holder(CustomKitHolder.Type.EDITOR, player, draft.slot,
                draft.activeCategory, draft.activePage, draft.activeArmorTarget);
        Inventory inventory = create(holder, 54, "&b&l" + draft.name);
        fill(inventory, Material.GRAY_STAINED_GLASS_PANE);
        renderEditor(player, draft, holder, inventory);
        switchTo(player, inventory);
    }

    /** Renders tabs, the active submenu (slots 9-44), and permanent gear/action controls (45-53). */
    private void renderEditor(Player player, Draft draft, CustomKitHolder holder, Inventory inventory) {
        Material[] categoryIcons = {Material.DIAMOND_SWORD, Material.NETHERITE_HELMET, Material.WATER_BUCKET,
                Material.GOLDEN_CARROT, Material.GRASS_BLOCK, Material.TIPPED_ARROW,
                Material.POTION, Material.SADDLE, Material.ENCHANTING_TABLE};
        String[] categoryNames = {"Tools & Weapons", "Armor", "Utility", "Food", "Blocks", "Arrows", "Potions", "Miscellaneous", "Enchanter"};
        for (int i = 0; i < 9; i++) {
            ItemStack icon = menuItem(categoryIcons[i], "&b&l" + categoryNames[i], List.of("&7Click to browse items."));
            ItemMeta iconMeta = icon.getItemMeta();
            String[] categories = {"tools", "armor", "utility", "food", "blocks", "arrows", "potions", "misc", "enchanter"};
            iconMeta.setEnchantmentGlintOverride(Objects.equals(draft.activeCategory, categories[i]));
            icon.setItemMeta(iconMeta);
            inventory.setItem(i, icon);
        }
        for (int slot = 9; slot <= 44; slot++) inventory.setItem(slot, ItemTooltips.hideTooltip(new ItemStack(Material.GRAY_STAINED_GLASS_PANE)));

        for (int i = 0; i < 4; i++) {
            ItemStack armor = draft.armor[i];
            String label = switch (i) { case 0 -> "Helmet Slot"; case 1 -> "Chestplate Slot"; case 2 -> "Leggings Slot"; default -> "Boots Slot"; };
            inventory.setItem(45 + i, armor == null || armor.getType().isAir()
                    ? menuItem(Material.ARMOR_STAND, "&b&l" + label, List.of("&7Click to select equipment."))
                    : displayIcon(armor));
        }
        inventory.setItem(49, draft.offhand == null || draft.offhand.getType().isAir()
                ? menuItem(Material.GRAY_DYE, "&b&lOffhand Slot", List.of("&7Click to select an offhand item."))
                : displayIcon(draft.offhand));
        inventory.setItem(51, menuItem(Material.ENCHANTED_BOOK, "&b&lSettings", List.of("&7Rename, change the icon or delete this kit.")));
        inventory.setItem(52, menuItem(Material.LIME_WOOL, "&b&lSave", List.of("&7Save your custom kit.")));
        inventory.setItem(53, menuItem(Material.RED_WOOL, "&b&lCancel", List.of("&7Discard your changes.")));

        if (draft.activeCategory != null) renderCategoryBody(player, draft, holder, inventory);
    }

    /** Changes the submenu in-place: the tabs and slots 45-53 never disappear. */
    private void openCategory(Player player, String category, int page, int armorTarget) {
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null) return;
        syncContents(player, draft);
        draft.activeCategory = category;
        draft.activePage = Math.max(0, page);
        draft.activeArmorTarget = armorTarget;
        Inventory inventory = player.getOpenInventory().getTopInventory();
        if (!(inventory.getHolder() instanceof CustomKitHolder holder)
                || holder.type() != CustomKitHolder.Type.EDITOR || holder.customSlot() != draft.slot) {
            openEditor(player);
            return;
        }
        holder.setContext(category, draft.activePage, armorTarget);
        renderEditor(player, draft, holder, inventory);
    }

    private int[] standardCatalogSlots(boolean firstPage) {
        return firstPage ? FIRST_PAGE_CATALOG_SLOTS : CATALOG_SLOTS;
    }

    private void renderCategoryBody(Player player, Draft draft, CustomKitHolder holder, Inventory inventory) {
        String category = holder.category();
        int page = holder.page();
        holder.clearChoices();
        if ("enchanter".equals(category)) {
            inventory.setItem(12, ItemTooltips.hideTooltip(new ItemStack(Material.ENCHANTING_TABLE)));
            inventory.setItem(14, ItemTooltips.hideTooltip(new ItemStack(Material.ENCHANTING_TABLE)));
            inventory.setItem(13, draft.enchantTarget == null || draft.enchantTarget.getType().isAir()
                    ? menuItem(Material.BARRIER, "&b&lPlace item", List.of("&7Put an item on your cursor and click here."))
                    : displayIcon(draft.enchantTarget));
            if (draft.enchantTarget != null && !draft.enchantTarget.getType().isAir()) {
                List<Enchantment> enchants = Registry.ENCHANTMENT.stream()
                        .filter(e -> e.canEnchantItem(draft.enchantTarget) || draft.enchantTarget.containsEnchantment(e))
                        .sorted(Comparator.comparing(e -> e.getKey().getKey())).toList();
                // Enchantments always occupy exactly slots 19-43. The upper row remains
                // available for the target item and page navigation controls.
                int[] enchantSlots = java.util.stream.IntStream.rangeClosed(19, 43).toArray();
                int pageCount = Math.max(1, (enchants.size() + enchantSlots.length - 1) / enchantSlots.length);
                int safePage = Math.max(0, Math.min(page, pageCount - 1));
                int start = safePage * enchantSlots.length;
                for (int i = start; i < Math.min(enchants.size(), start + enchantSlots.length); i++) {
                    Enchantment enchantment = enchants.get(i);
                    int slot = enchantSlots[i - start];
                    int level = Math.min(60, draft.enchantTarget.getEnchantmentLevel(enchantment));
                    ItemStack book = new ItemStack(level > 0 ? Material.ENCHANTED_BOOK : Material.BOOK);
                    ItemMeta meta = book.getItemMeta();
                    String name = titleCase(enchantment.getKey().getKey());
                    meta.displayName(menuText("&b&l" + name + (level > 0 ? " &7(" + roman(level) + ")" : "")));
                    List<Component> lore = new ArrayList<>();
                    lore.add(Component.empty());
                    if (level == 0) lore.add(Texts.lore("&eClick to Apply!"));
                    else {
                        lore.add(Texts.lore("&7Left Click:"));
                        lore.add(Texts.lore("&7↔ Rise level"));
                        lore.add(Texts.lore("&7Right Click:"));
                        lore.add(Texts.lore("&7↔ Lower level"));
                    }
                    meta.lore(lore);
                    book.setItemMeta(meta);
                    inventory.setItem(slot, book);
                    holder.mapChoice(slot, enchantment.getKey().toString());
                }
                if (safePage > 0) inventory.setItem(17, menuItem(Material.PAPER,
                        "&b&lLast page &7(" + (safePage + 1) + "/" + pageCount + ")", List.of()));
                if (safePage + 1 < pageCount) inventory.setItem(18, menuItem(Material.PAPER,
                        "&b&lNext page &7(" + (safePage + 2) + "/" + pageCount + ")", List.of()));
            }
            return;
        }

        List<ItemStack> items = catalog(category, page);
        if ("tools".equals(category)) {
            int[] toolSlots = page == 0
                    ? new int[]{10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,36,37,38,39,40,42,43}
                    : new int[]{10,11,12,13,14,15,16,17,19,20,21,22,23,24,25,27,28,29,30,31,32,33};
            for (int i = 0; i < items.size() && i < toolSlots.length; i++) {
                int slot = toolSlots[i];
                inventory.setItem(slot, displayIcon(items.get(i)));
                holder.mapChoice(slot, Integer.toString(i));
            }
        } else if ("armor".equals(category)) {
            int[] armorGrid = {10,19,28,37, 11,20,29,38, 12,21,30,39, 13,22,31, 14,23,32,41, 15,24,33,42, 16,25,34,43};
            for (int i = 0; i < items.size() && i < armorGrid.length; i++) {
                ItemStack item = items.get(i);
                int slot = armorGrid[i];
                if (holder.armorTarget() >= 0 && !matchesArmorTarget(item.getType(), holder.armorTarget())) continue;
                inventory.setItem(slot, displayIcon(item));
                holder.mapChoice(slot, Integer.toString(i));
            }
        } else {
            int[] targetSlots;
            switch (category) {
                case "utility" -> targetSlots = new int[]{10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29,30,31,32,33,34,37,38,39,40};
                case "food" -> targetSlots = new int[]{10,11,12,13,14,15,16,19,20,21,22,23,24,25,26,27,28,29,30,31,32,33,34,35,36,37,38,39,40};
                case "misc" -> targetSlots = new int[]{10,11,12,13,14,15,16,19,20,21,22,23};
                default -> targetSlots = standardCatalogSlots(page == 0);
            }
            for (int i = 0; i < items.size() && i < targetSlots.length; i++) {
                int slot = targetSlots[i];
                inventory.setItem(slot, displayIcon(items.get(i)));
                holder.mapChoice(slot, Integer.toString(i));
            }
        }

        if (page > 0) inventory.setItem(18, menuItem(Material.PAPER,
                "&b&lLast page &7(" + (page + 1) + "/" + pageCount(category) + ")", List.of()));
        if (page + 1 < pageCount(category)) inventory.setItem(26, menuItem(Material.PAPER,
                "&b&lNext page &7(" + (page + 2) + "/" + pageCount(category) + ")", List.of()));
    }

    private void openSettings(Player player) {
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null) return;
        syncContents(player, draft);
        CustomKitHolder holder = holder(CustomKitHolder.Type.SETTINGS, player, draft.slot, null, 0, -1);
        Inventory inventory = create(holder, 27, "&b&lCustom Kit Settings");
        fill(inventory, Material.GRAY_STAINED_GLASS_PANE);
        ItemStack iconDisplay = menuItem(Material.ITEM_FRAME, "&b&lKit Icon", List.of("&7Place an item on your cursor, then click here."));
        if (draft.icon != null && !draft.icon.getType().isAir()) {
            ItemMeta iconMeta = iconDisplay.getItemMeta();
            iconMeta.lore(List.of(menuLore("&7Current: &f" + titleCase(draft.icon.getType().name().toLowerCase(Locale.ROOT)))));
            iconDisplay.setItemMeta(iconMeta);
        }
        inventory.setItem(4, menuItem(Material.PINK_BANNER, "&b&lFlags", List.of("&7Configure gameplay rules for this custom kit.")));
        inventory.setItem(10, iconDisplay);
        inventory.setItem(13, menuItem(Material.NAME_TAG, "&b&lRename", List.of("&7Change the name of this custom kit.")));
        inventory.setItem(16, menuItem(Material.BARRIER, "&b&lDelete", List.of("&cPermanently delete this custom kit.")));
        String arenaLabel = draft.selectedArenaId == null ? "&eRandom"
                : "&a" + formatArenaName(draft.selectedArenaId);
        inventory.setItem(22, menuItem(Material.GRASS_BLOCK, "&b&lSelect arena", List.of("", "&7Selected: " + arenaLabel,
                "&7Click to choose an arena.")));
        inventory.setItem(26, menuItem(Material.ARROW, "&eBack", List.of()));
        switchTo(player, inventory);
    }

    private void openFlags(Player player) {
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null) return;
        syncContents(player, draft);
        CustomKitHolder holder = holder(CustomKitHolder.Type.FLAGS, player, draft.slot, null, 0, -1);
        Inventory inventory = create(holder, 54, "&b&lCustom Kit Flags");
        fill(inventory, Material.GRAY_STAINED_GLASS_PANE);
        // Grouped in a predictable reading order: block rules, survival rules, then special rules.
        inventory.setItem(10, customRuleItem(Material.BRICKS, "Build", KitRulesManager.Rule.BUILD, draft));
        inventory.setItem(12, customRuleItem(Material.DIAMOND_PICKAXE, "Destroy", KitRulesManager.Rule.DESTROY, draft));
        inventory.setItem(14, customRuleItem(Material.NETHERITE_PICKAXE, "Destroy Map", KitRulesManager.Rule.DESTROY_MAP, draft));
        inventory.setItem(16, customRuleItem(Material.RED_BED, "BedFight", KitRulesManager.Rule.BEDFIGHT, draft));
        inventory.setItem(19, customRuleItem(Material.CRAFTING_TABLE, "Crafting", KitRulesManager.Rule.CRAFTING, draft));
        inventory.setItem(21, customRuleItem(Material.PLAYER_HEAD, "Show Hearts", KitRulesManager.Rule.SHOW_HEARTS, draft));
        inventory.setItem(23, customRuleItem(Material.GOLDEN_APPLE, "Health Regeneration", KitRulesManager.Rule.HEALTH_REGEN, draft));
        inventory.setItem(25, customRuleItem(Material.COOKED_BEEF, "Unlimited Hunger", KitRulesManager.Rule.UNLIMITED_HUNGER, draft));
        inventory.setItem(28, customRuleItem(Material.FEATHER, "Fall Damage", KitRulesManager.Rule.FALL_DAMAGE, draft));
        inventory.setItem(30, customRuleItem(Material.TNT, "TNT Auto-Ignition", KitRulesManager.Rule.AUTO_TNT_IGNITION, draft));
        inventory.setItem(31, menuItem(Material.CLOCK, "&e&lTNT Delay: &b" + draft.tntIgnitionSeconds + "s", List.of("&7Left-click to increase.", "&7Right-click to decrease.")));
        inventory.setItem(33, customRuleItem(Material.CREEPER_SPAWN_EGG, "Creeper Auto-Ignition", KitRulesManager.Rule.AUTO_CREEPER_IGNITION, draft));
        inventory.setItem(34, menuItem(Material.CLOCK, "&e&lCreeper Delay: &b" + draft.creeperIgnitionSeconds + "s", List.of("&7Left-click to increase.", "&7Right-click to decrease.")));
        inventory.setItem(40, menuItem(Material.PAPER, "&e&lFirst to: &b" + draft.roundsToWin, List.of("&7Left-click to increase.", "&7Right-click to decrease.")));
        inventory.setItem(49, menuItem(Material.ARROW, "&eBack", List.of("&7Return to custom kit settings.")));
        inventory.setItem(53, menuItem(Material.BARRIER, "&cClose", List.of()));
        switchTo(player, inventory);
    }

    private ItemStack customRuleItem(Material material, String label, KitRulesManager.Rule rule, Draft draft) {
        boolean enabled = draft.flags.getOrDefault(rule, rule.defaultValue());
        return menuItem(material, "&e&l" + label + ": " + (enabled ? "&aEnabled" : "&cDisabled"),
                List.of("&7Click to toggle this rule."));
    }

    private void openDelete(Player player) {
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null) return;
        CustomKitHolder holder = holder(CustomKitHolder.Type.DELETE, player, draft.slot, null, 0, -1);
        Inventory inventory = create(holder, 45, "&c&lDelete Custom Kit?");
        fill(inventory, Material.GRAY_STAINED_GLASS_PANE);
        int[] yes = {10, 11, 12, 19, 20, 21, 28, 29, 30};
        int[] no = {14, 15, 16, 23, 24, 25, 32, 33, 34};
        for (int slot : yes) inventory.setItem(slot, menuItem(Material.LIME_TERRACOTTA, "&a&l✔ Yes", List.of("&7Delete this custom kit.")));
        for (int slot : no) inventory.setItem(slot, menuItem(Material.RED_TERRACOTTA, "&c&l✖ &b&lNo", List.of("&7Keep this custom kit.")));
        switchTo(player, inventory);
    }

    private void handleClick(Player player, CustomKitHolder holder, int slot, ClickType clickType, ItemStack cursor) {
        Draft draft = drafts.get(player.getUniqueId());
        switch (holder.type()) {
            case HOME -> {
                int index = indexOfSlot(slot);
                if (index < 0) return;
                int customSlot = index + 1;
                if (!hasSlotAccess(player, customSlot)) {
                    Texts.send(player, "&cYou need &f" + requiredRank(customSlot) + " &cto use this custom kit.");
                    return;
                }
                if (data.contains(path(player.getUniqueId(), customSlot) + ".contents")) beginDraft(player, customSlot, null);
                else openCreate(player, customSlot);
            }
            case CREATE -> {
                if (slot == 11) openPresets(player, holder.customSlot(), 0);
                else if (slot == 15) beginDraft(player, holder.customSlot(), null);
            }
            case PRESETS -> {
                if (slot == 53) { openCreate(player, holder.customSlot()); return; }
                if (slot == 45 && holder.page() > 0) { openPresets(player, holder.customSlot(), holder.page() - 1); return; }
                if (slot == 51) { openPresets(player, holder.customSlot(), holder.page() + 1); return; }
                String kitId = holder.choiceAt(slot);
                if (kitId != null) beginDraft(player, holder.customSlot(), plugin.getKitManager().get(kitId));
            }
            case EDITOR -> {
                if (draft == null) return;
                syncContents(player, draft);
                if (slot >= 0 && slot <= 8) {
                    String[] categories = {"tools", "armor", "utility", "food", "blocks", "arrows", "potions", "misc", "enchanter"};
                    openCategory(player, categories[slot], 0, -1);
                    return;
                }
                if ("enchanter".equals(holder.category())) {
                    int enchantPages = enchantPageCount(draft);
                    if (slot == 17 && holder.page() > 0) {
                        openCategory(player, "enchanter", holder.page() - 1, -1);
                        return;
                    }
                    if (slot == 18 && holder.page() + 1 < enchantPages) {
                        openCategory(player, "enchanter", holder.page() + 1, -1);
                        return;
                    }
                } else {
                    if (slot == 18 && holder.category() != null && holder.page() > 0) {
                        openCategory(player, holder.category(), holder.page() - 1, holder.armorTarget());
                        return;
                    }
                    if (slot == 26 && holder.category() != null && holder.page() + 1 < pageCount(holder.category())) {
                        openCategory(player, holder.category(), holder.page() + 1, holder.armorTarget());
                        return;
                    }
                }
                if (slot >= 45 && slot <= 48) {
                    int target = slot - 45;
                    if (cursor != null && !cursor.getType().isAir() && matchesArmorTarget(cursor.getType(), target)) {
                        ItemStack equipped = cursor.clone(); equipped.setAmount(1);
                        if (!replaceArmor(player, draft, target, equipped)) return;
                        ItemStack remainder = cursor.clone();
                        if (remainder.getAmount() > 1) remainder.setAmount(remainder.getAmount() - 1);
                        else remainder = new ItemStack(Material.AIR);
                        player.setItemOnCursor(remainder);
                        openEditor(player);
                    } else if (clickType.isRightClick() && draft.armor[target] != null) {
                        if (addToStorageSafely(player, draft.armor[target], "&cYour inventory is full.")) {
                            draft.armor[target] = null;
                            openEditor(player);
                        }
                    } else openCategory(player, "armor", 0, target);
                    return;
                }
                if (slot == 49) {
                    if (cursor != null && !cursor.getType().isAir()) {
                        if (!replaceOffhand(player, draft, cursor)) return;
                        player.setItemOnCursor(new ItemStack(Material.AIR));
                        openEditor(player);
                    } else if (clickType.isRightClick() && draft.offhand != null) {
                        if (addToStorageSafely(player, draft.offhand, "&cYour inventory is full.")) {
                            draft.offhand = null;
                            openEditor(player);
                        }
                    } else openCategory(player, "utility", 0, 4);
                    return;
                }
                if (slot == 51) { openSettings(player); return; }
                if (slot == 52) { saveDraft(player); return; }
                if (slot == 53) { closeDraft(player, false, true); return; }
                if ("enchanter".equals(holder.category()) && slot == 13) {
                    if (cursor != null && !cursor.getType().isAir()) {
                        if (draft.enchantTarget != null && !addToStorageSafely(player, draft.enchantTarget,
                                "&cYour inventory is full. Make room before replacing the item.")) return;
                        draft.enchantTarget = cursor.clone();
                        player.setItemOnCursor(new ItemStack(Material.AIR));
                    } else if (draft.enchantTarget != null) {
                        if (!addToStorageSafely(player, draft.enchantTarget, "&cYour inventory is full.")) return;
                        draft.enchantTarget = null;
                    }
                    openCategory(player, "enchanter", 0, -1);
                    return;
                }
                if ("enchanter".equals(holder.category())) {
                    String key = holder.choiceAt(slot);
                    if (key == null || draft.enchantTarget == null) return;
                    Enchantment enchantment = Registry.ENCHANTMENT.get(NamespacedKey.fromString(key));
                    if (enchantment == null) return;
                    int current = Math.min(60, draft.enchantTarget.getEnchantmentLevel(enchantment));
                    int updated = clickType.isRightClick() ? Math.max(0, current - 1) : Math.min(60, current + 1);
                    if (updated == 0) draft.enchantTarget.removeEnchantment(enchantment);
                    else if (updated > 0) draft.enchantTarget.addUnsafeEnchantment(enchantment, updated);
                    if (updated > current) {
                        player.playSound(player.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1.0f, 1.0f);
                    } else if (updated < current) {
                        Sound woodBreak = Registry.SOUND_EVENT.get(NamespacedKey.minecraft("block.wood.break"));
                        if (woodBreak != null) player.playSound(player.getLocation(), woodBreak, 1.0f, 2.0f);
                    }
                    openCategory(player, "enchanter", holder.page(), -1);
                }
            }
            case SETTINGS -> {
                if (draft == null) return;
                if (slot == 4) { openFlags(player); return; }
                if (slot == 10) {
                    syncContents(player, draft);
                    if (cursor == null || cursor.getType().isAir()) {
                        Texts.send(player, "&cHold an item on your cursor and click Kit Icon.");
                        return;
                    }
                    draft.icon = cursor.clone();
                    draft.icon.setAmount(1);
                    ItemStack iconRemainder = cursor.clone();
                    if (iconRemainder.getAmount() > 1) iconRemainder.setAmount(iconRemainder.getAmount() - 1);
                    else iconRemainder = new ItemStack(Material.AIR);
                    player.setItemOnCursor(iconRemainder);
                    openSettings(player);
                } else if (slot == 13) openRenameDialog(player);
                else if (slot == 16) openDelete(player);
                else if (slot == 22) openArenaSelection(player, 0);
                else if (slot == 26) openEditor(player);
            }
            case FLAGS -> {
                if (draft == null) return;
                KitRulesManager.Rule rule = switch (slot) {
                    case 10 -> KitRulesManager.Rule.BUILD;
                    case 12 -> KitRulesManager.Rule.DESTROY;
                    case 14 -> KitRulesManager.Rule.DESTROY_MAP;
                    case 16 -> KitRulesManager.Rule.BEDFIGHT;
                    case 19 -> KitRulesManager.Rule.CRAFTING;
                    case 21 -> KitRulesManager.Rule.SHOW_HEARTS;
                    case 23 -> KitRulesManager.Rule.HEALTH_REGEN;
                    case 25 -> KitRulesManager.Rule.UNLIMITED_HUNGER;
                    case 28 -> KitRulesManager.Rule.FALL_DAMAGE;
                    case 30 -> KitRulesManager.Rule.AUTO_TNT_IGNITION;
                    case 33 -> KitRulesManager.Rule.AUTO_CREEPER_IGNITION;
                    default -> null;
                };
                if (rule != null) {
                    draft.flags.put(rule, !draft.flags.getOrDefault(rule, rule.defaultValue()));
                    if (rule == KitRulesManager.Rule.BEDFIGHT) {
                        List<ArenaData> compatible = availableCustomKitArenas(draft);
                        if (draft.selectedArenaId != null && compatible.stream().noneMatch(a -> a.id().equalsIgnoreCase(draft.selectedArenaId))) {
                            draft.selectedArenaId = null;
                        }
                    }
                    openFlags(player);
                } else if (slot == 40) {
                    draft.roundsToWin = Math.max(1, Math.min(25, draft.roundsToWin + (clickType.isRightClick() ? -1 : 1)));
                    openFlags(player);
                } else if (slot == 31) {
                    draft.tntIgnitionSeconds = Math.max(0, Math.min(5, draft.tntIgnitionSeconds + (clickType.isRightClick() ? -1 : 1)));
                    openFlags(player);
                } else if (slot == 34) {
                    draft.creeperIgnitionSeconds = Math.max(0, Math.min(5, draft.creeperIgnitionSeconds + (clickType.isRightClick() ? -1 : 1)));
                    openFlags(player);
                } else if (slot == 49) openSettings(player);
                else if (slot == 53) openEditor(player);
            }
            case ARENAS -> {
                if (draft == null) return;
                List<ArenaData> available = availableCustomKitArenas(draft);
                int pageCount = Math.max(1, (available.size() + arenaMenuCapacity() - 1) / arenaMenuCapacity());
                if (slot == 31) {
                    openSettings(player);
                    return;
                }
                if (slot == 27 && holder.page() > 0) {
                    openArenaSelection(player, holder.page() - 1);
                    return;
                }
                if (slot == 35 && holder.page() + 1 < pageCount) {
                    openArenaSelection(player, holder.page() + 1);
                    return;
                }
                String arenaId = holder.choiceAt(slot);
                if (arenaId != null) {
                    if (clickType.isRightClick()) {
                        draft.selectedArenaId = null;
                        Texts.send(player, "&eArena selection cleared. A random arena will be used.");
                    } else if (clickType.isLeftClick()) {
                        draft.selectedArenaId = arenaId;
                        Texts.send(player, "&aSelected arena: &b" + formatArenaName(arenaId));
                    }
                    openSettings(player);
                }
            }
            case DELETE -> {
                if (draft == null) return;
                if (isYesSlot(slot)) {
                    data.set(path(player.getUniqueId(), draft.slot), null);
                    if (saveData()) closeDraft(player, false, true);
                } else if (isNoSlot(slot)) openSettings(player);
            }
            case CATEGORY, ENCHANTER -> {
                // Kept for compatibility with any menu instance opened by an earlier in-session build.
                if (draft != null && slot == 49) openEditor(player);
            }
        }
    }

    private void giveCatalogStack(Player player, CustomKitHolder holder, int slot) {
        String choice = holder.choiceAt(slot);
        if (choice == null) return;
        int index;
        try { index = Integer.parseInt(choice); } catch (NumberFormatException ignored) { return; }
        List<ItemStack> items = catalog(holder.category(), holder.page());
        if (index < 0 || index >= items.size()) return;
        ItemStack stack = items.get(index).clone();
        stack.setAmount(stack.getMaxStackSize() > 1 ? Math.min(64, stack.getMaxStackSize()) : 1);
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack);
        if (!leftover.isEmpty()) Texts.send(player, "&cYour inventory is full. Some items could not fit.");
        Draft draft = drafts.get(player.getUniqueId());
        if (draft != null) syncContents(player, draft);
    }

    private boolean handleInventoryClick(Player player, CustomKitHolder holder, InventoryClickEvent event) {
        if (!holder.viewer().equals(player.getUniqueId())) { event.setCancelled(true); return true; }
        int topSize = event.getView().getTopInventory().getSize();
        if (event.getClickedInventory() == null && holder.type() == CustomKitHolder.Type.EDITOR) {
            // Explicitly allow the normal outside-click action so a cursor item can be dropped.
            event.setCancelled(false);
            Bukkit.getScheduler().runTask(plugin, () -> {
                Draft draft = drafts.get(player.getUniqueId());
                if (draft != null && player.isOnline()) syncContents(player, draft);
            });
            return true;
        }
        if (event.getClickedInventory() == event.getView().getTopInventory()) {
            int slot = event.getRawSlot();
            if (holder.type() == CustomKitHolder.Type.EDITOR) {
                if (slot >= 9 && slot <= 44 && holder.category() != null) {
                    if ("enchanter".equals(holder.category())
                            && (slot == 13 || holder.choiceAt(slot) != null || slot == 17 || slot == 18)) {
                        event.setCancelled(true);
                        ClickType clickType = event.getClick();
                        ItemStack cursor = event.getCursor() == null ? null : event.getCursor().clone();
                        Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) handleClick(player, holder, slot, clickType, cursor); });
                        return true;
                    }
                    if (holder.choiceAt(slot) != null) {
                        if (event.isShiftClick()) {
                            event.setCancelled(true);
                            Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) giveCatalogStack(player, holder, slot); });
                            return true;
                        }
                        // Catalog entries are copy-only: the player receives the item on the
                        // cursor, but the original entry remains visible in the menu.
                        event.setCancelled(true);
                        ClickType click = event.getClick();
                        if (click != ClickType.LEFT && click != ClickType.RIGHT) return true;
                        if (event.getCursor() != null && !event.getCursor().getType().isAir()) {
                            Texts.send(player, "&cClear your cursor before taking another catalog item.");
                            return true;
                        }
                        String choice = holder.choiceAt(slot);
                        int index;
                        try { index = Integer.parseInt(choice); } catch (NumberFormatException ignored) { return true; }
                        List<ItemStack> catalogItems = catalog(holder.category(), holder.page());
                        if (index < 0 || index >= catalogItems.size()) return true;
                        ItemStack copied = catalogItems.get(index).clone();
                        copied.setAmount(1);
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            if (player.isOnline() && drafts.containsKey(player.getUniqueId())
                                    && (player.getItemOnCursor() == null || player.getItemOnCursor().getType().isAir())) {
                                player.setItemOnCursor(copied);
                                syncContents(player, drafts.get(player.getUniqueId()));
                            }
                        });
                        return true;
                    }
                    if ((slot == 18 && holder.page() > 0) || (slot == 26 && holder.page() + 1 < pageCount(holder.category()))) {
                        event.setCancelled(true);
                        ClickType clickType = event.getClick();
                        Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) handleClick(player, holder, slot, clickType, null); });
                        return true;
                    }
                    event.setCancelled(true);
                    return true;
                }
                event.setCancelled(true);
                ClickType clickType = event.getClick();
                ItemStack cursor = event.getCursor() == null ? null : event.getCursor().clone();
                Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) handleClick(player, holder, slot, clickType, cursor); });
                return true;
            }
            event.setCancelled(true);
            if (event.getRawSlot() >= topSize) return true;
            // Reuse the raw slot captured at the start of the top-inventory branch.
            ClickType clickType = event.getClick();
            ItemStack cursor = event.getCursor() == null ? null : event.getCursor().clone();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) handleClick(player, holder, slot, clickType, cursor);
            });
            return true;
        }
        if (event.getClickedInventory() == player.getInventory()) {
            if (holder.type() == CustomKitHolder.Type.EDITOR || holder.type() == CustomKitHolder.Type.SETTINGS
                    || holder.type() == CustomKitHolder.Type.ENCHANTER || holder.type() == CustomKitHolder.Type.FLAGS) {
                if (event.isShiftClick() || event.getClick() == ClickType.NUMBER_KEY || event.getClick() == ClickType.DOUBLE_CLICK
                        || event.getClick() == ClickType.SWAP_OFFHAND) event.setCancelled(true);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Draft draft = drafts.get(player.getUniqueId());
                    if (draft != null && player.isOnline()) syncContents(player, draft);
                });
                return true;
            }
        }
        event.setCancelled(true);
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof CustomKitHolder holder)) return;
        handleInventoryClick(player, holder, event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof CustomKitHolder holder)) return;
        if (holder.type() != CustomKitHolder.Type.EDITOR && holder.type() != CustomKitHolder.Type.SETTINGS
                && holder.type() != CustomKitHolder.Type.ENCHANTER && holder.type() != CustomKitHolder.Type.FLAGS) { event.setCancelled(true); return; }
        for (int rawSlot : event.getRawSlots()) if (rawSlot < event.getView().getTopInventory().getSize()) { event.setCancelled(true); return; }
    }

    /**
     * Items deliberately dropped while editing a custom kit are discarded, not spawned in the
     * world. A cancelled PlayerDropItemEvent is restored by the server; compare inventory counts
     * before/after the cancellation and consume only the restored amount so identical pre-existing
     * stacks are never deleted accidentally.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null) return;
        Inventory top = player.getOpenInventory().getTopInventory();
        if (!(top.getHolder() instanceof CustomKitHolder holder)
                || !holder.viewer().equals(player.getUniqueId())
                || holder.customSlot() != draft.slot) return;

        ItemStack dropped = event.getItemDrop().getItemStack().clone();
        if (dropped.getType().isAir()) return;
        int countBeforeCancellation = countSimilarInPlayerInventory(player, dropped);
        event.setCancelled(true);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || drafts.get(player.getUniqueId()) != draft) return;
            int restored = Math.max(0, countSimilarInPlayerInventory(player, dropped) - countBeforeCancellation);
            restored = Math.min(restored, dropped.getAmount());
            if (restored > 0) {
                consumeSimilarFromPlayer(player, dropped, restored);
                player.updateInventory();
                syncContents(player, draft);
            }
        });
    }

    private int countSimilarInPlayerInventory(Player player, ItemStack target) {
        int total = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && !item.getType().isAir() && item.isSimilar(target)) total += item.getAmount();
        }
        ItemStack cursor = player.getItemOnCursor();
        if (cursor != null && !cursor.getType().isAir() && cursor.isSimilar(target)) total += cursor.getAmount();
        return total;
    }

    private void consumeSimilarFromPlayer(Player player, ItemStack target, int amount) {
        int remaining = amount;
        ItemStack cursor = player.getItemOnCursor();
        if (cursor != null && !cursor.getType().isAir() && cursor.isSimilar(target)) {
            int take = Math.min(remaining, cursor.getAmount());
            remaining -= take;
            if (cursor.getAmount() == take) player.setItemOnCursor(new ItemStack(Material.AIR));
            else {
                ItemStack updated = cursor.clone();
                updated.setAmount(cursor.getAmount() - take);
                player.setItemOnCursor(updated);
            }
        }
        PlayerInventory inventory = player.getInventory();
        // The server restores hand drops into the original hand when possible. Search the full
        // player inventory afterward so cursor drops and inventory drops are handled uniformly.
        for (int slot = 0; slot < inventory.getContents().length && remaining > 0; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.getType().isAir() || !item.isSimilar(target)) continue;
            int take = Math.min(remaining, item.getAmount());
            remaining -= take;
            if (item.getAmount() == take) inventory.setItem(slot, null);
            else {
                ItemStack updated = item.clone();
                updated.setAmount(item.getAmount() - take);
                inventory.setItem(slot, updated);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (!(event.getInventory().getHolder() instanceof CustomKitHolder holder)) return;
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null || draft.closing || draft.switching || draft.dialogOpen) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            Draft current = drafts.get(player.getUniqueId());
            if (current != draft || draft.closing) return;
            Inventory nowOpen = player.getOpenInventory().getTopInventory();
            if (nowOpen.getHolder() instanceof CustomKitHolder next && next.viewer().equals(player.getUniqueId())
                    && next.customSlot() == draft.slot) return;
            closeDraft(player, false, true);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Draft draft = drafts.remove(event.getPlayer().getUniqueId());
        if (draft != null) restoreOriginal(event.getPlayer(), draft);
    }

    public boolean handleCustomClick(PlayerCustomClickEvent event, Player player) {
        if (!event.getIdentifier().namespace().equals("vprac") || !List.of("customkit/rename", "customkit/rename-close").contains(event.getIdentifier().value())) return false;
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null) return true;
        draft.dialogOpen = false;
        if (event.getIdentifier().value().equals("customkit/rename-close")) {
            openSettings(player);
            return true;
        }
        String name = event.getDialogResponseView() == null ? null : event.getDialogResponseView().getText("custom_kit_name");
        if (name == null || name.isBlank()) {
            Texts.send(player, "&cEnter a name for your custom kit.");
        } else if (name.length() > 32) {
            Texts.send(player, "&cCustom kit names can contain at most 32 characters.");
        } else {
            draft.name = name.trim();
            Texts.send(player, "&aCustom kit renamed.");
        }
        openSettings(player);
        return true;
    }

    private void openRenameDialog(Player player) {
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null) return;
        draft.dialogOpen = true;
        DialogInput input = DialogInput.text("custom_kit_name", Component.text("Kit name", NamedTextColor.AQUA))
                .width(260).maxLength(32).labelVisible(true).build();
        var button = ActionButton.builder(Component.text("Done", NamedTextColor.YELLOW)
                .decorate(net.kyori.adventure.text.format.TextDecoration.BOLD))
                .action(DialogAction.customClick(Key.key("vprac", "customkit/rename"), EMPTY_TAG)).build();        ActionButton close = ActionButton.builder(Component.text("Close", NamedTextColor.GRAY))
                .action(DialogAction.customClick(Key.key("vprac", "customkit/rename-close"), EMPTY_TAG)).build();
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("Rename Your custom kit", NamedTextColor.AQUA).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD))
                        .body(List.of(DialogBody.plainMessage(Component.text("Enter a new name for this custom kit.", NamedTextColor.GRAY), 340)))
                        .inputs(List.of(input)).canCloseWithEscape(false).pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                .type(DialogType.multiAction(List.of(button), close, 1)));
        player.showDialog(dialog);
    }

    private boolean returnEnchantTarget(Player player, Draft draft) {
        if (draft.enchantTarget == null || draft.enchantTarget.getType().isAir()) return true;
        if (!addToStorageSafely(player, draft.enchantTarget, "&cYour inventory is full. Take the enchanted item from the Enchanter slot first.")) return false;
        draft.enchantTarget = null;
        return true;
    }

    private void saveDraft(Player player) {
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null) return;
        if (!returnEnchantTarget(player, draft)) return;
        ItemStack carried = player.getItemOnCursor();
        if (carried != null && !carried.getType().isAir()) {
            Map<Integer, ItemStack> leftovers = player.getInventory().addItem(carried.clone());
            if (!leftovers.isEmpty()) {
                player.setItemOnCursor(leftovers.values().iterator().next().clone());
                Texts.send(player, "&cYour inventory is full. Place the cursor item in your inventory before saving.");
                return;
            }
            player.setItemOnCursor(new ItemStack(Material.AIR));
        }
        syncContents(player, draft);
        String base = path(player.getUniqueId(), draft.slot);
        data.set(base + ".name", draft.name);
        data.set(base + ".source-kit", draft.sourceKitId);
        data.set(base + ".arena-id", draft.selectedArenaId);
        data.set(base + ".contents", Arrays.asList(cloneItems(draft.contents)));
        data.set(base + ".armor", Arrays.asList(cloneItems(draft.armor)));
        data.set(base + ".offhand", clone(draft.offhand));
        data.set(base + ".icon", draft.icon == null ? "minecraft:diamond_sword" : draft.icon.getType().getKey().toString());
        data.set(base + ".icon-item", clone(draft.icon));
        for (KitRulesManager.Rule rule : KitRulesManager.Rule.values()) {
            data.set(base + ".rules.enabled." + rule.path(), draft.flags.getOrDefault(rule, rule.defaultValue()));
        }
        data.set(base + ".rules.rounds-to-win", draft.roundsToWin);
        data.set(base + ".rules.tnt-ignition-seconds", draft.tntIgnitionSeconds);
        data.set(base + ".rules.creeper-ignition-seconds", draft.creeperIgnitionSeconds);
        if (!saveData()) return;
        Texts.send(player, "&aSaved " + draft.name + "!");
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
        closeDraft(player, true, true);
    }

    private void closeDraft(Player player, boolean saved, boolean returnHome) {
        Draft draft = drafts.remove(player.getUniqueId());
        if (draft == null) return;
        draft.closing = true;
        restoreOriginal(player, draft);
        if (player.isOnline()) {
            player.closeInventory();
            if (returnHome) Bukkit.getScheduler().runTask(plugin, () -> { if (player.isOnline()) openHome(player); });
        }
    }

    private void restoreOriginal(Player player, Draft draft) {
        PlayerInventory inv = player.getInventory();
        inv.clear();
        inv.setStorageContents(cloneItems(draft.originalContents));
        inv.setArmorContents(cloneItems(draft.originalArmor));
        inv.setItemInOffHand(clone(draft.originalOffhand) == null ? new ItemStack(Material.AIR) : draft.originalOffhand.clone());
        inv.setHeldItemSlot(Math.max(0, Math.min(8, draft.originalHeldSlot)));
        player.setItemOnCursor(draft.originalCursor == null ? new ItemStack(Material.AIR) : draft.originalCursor.clone());
        player.setGameMode(draft.originalGameMode);
        player.setFoodLevel(draft.originalFood);
        player.setSaturation(draft.originalSaturation);
    }

    private void syncContents(Player player, Draft draft) {
        draft.contents = cloneItems(player.getInventory().getStorageContents());
    }

    private void switchTo(Player player, Inventory inventory) {
        Draft draft = drafts.get(player.getUniqueId());
        if (draft != null) {
            draft.switching = true;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (drafts.get(player.getUniqueId()) == draft) draft.switching = false;
            });
        }
        player.openInventory(inventory);
    }

    private List<ItemStack> catalog(String category, int page) {
        return switch (category) {
            case "tools" -> tools(page);
            case "armor" -> armorItems();
            case "utility" -> utility();
            case "food" -> foods(page);
            case "blocks" -> blocks(page);
            case "arrows" -> arrows(page);
            case "potions" -> potions(page);
            case "misc" -> miscellaneous();
            default -> List.of();
        };
    }

    private List<ItemStack> tools(int page) {
        List<String> names = page == 0 ? List.of(
                "NETHERITE_SWORD", "DIAMOND_SWORD", "DIAMOND_AXE", "NETHERITE_AXE", "MACE", "BOW", "CROSSBOW",
                "TRIDENT", "SHIELD", "DIAMOND_SWORD", "STONE_SWORD", "GOLDEN_SWORD", "COPPER_SWORD", "WOODEN_SWORD",
                "DIAMOND_AXE", "STONE_SWORD", "GOLDEN_AXE", "STONE_AXE", "WOODEN_AXE",
                "NETHERITE_SPEAR", "DIAMOND_SPEAR", "IRON_SPEAR", "GOLDEN_SPEAR", "COPPER_SPEAR", "STONE_SPEAR", "WOODEN_SPEAR",
                "NETHERITE_PICKAXE", "DIAMOND_PICKAXE"
        ) : List.of(
                "IRON_PICKAXE", "COPPER_PICKAXE", "STONE_PICKAXE", "GOLDEN_PICKAXE", "WOODEN_PICKAXE",
                "NETHERITE_SHOVEL", "DIAMOND_SHOVEL", "IRON_SHOVEL", "COPPER_SHOVEL", "STONE_SHOVEL", "GOLDEN_SHOVEL", "WOODEN_SHOVEL",
                "NETHERITE_HOE", "DIAMOND_HOE", "IRON_HOE", "COPPER_HOE", "STONE_HOE", "GOLDEN_HOE", "WOODEN_HOE"
        );
        return materialItems(names);
    }

    private List<ItemStack> armorItems() {
        List<ItemStack> items = new ArrayList<>();
        addArmorSet(items, "LEATHER"); addArmorSet(items, "GOLDEN"); addArmorSet(items, "CHAINMAIL");
        addItem(items, "TURTLE_HELMET"); addItem(items, "ELYTRA"); addItem(items, "CARVED_PUMPKIN");
        addArmorSet(items, "IRON"); addArmorSet(items, "DIAMOND"); addArmorSet(items, "NETHERITE");
        return items;
    }

    private void addArmorSet(List<ItemStack> items, String prefix) {
        for (String suffix : List.of("HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS")) addItem(items, prefix + "_" + suffix);
    }

    private List<ItemStack> utility() {
        List<ItemStack> result = new ArrayList<>();
        result.addAll(materialItems(List.of("ENDER_PEARL", "WATER_BUCKET", "LAVA_BUCKET", "COBWEB", "TOTEM_OF_UNDYING",
                "END_CRYSTAL", "OBSIDIAN", "RESPAWN_ANCHOR", "GLOWSTONE", "WIND_CHARGE")));
        for (int power = 1; power <= 3; power++) {
            ItemStack rocket = new ItemStack(Material.FIREWORK_ROCKET);
            FireworkMeta meta = (FireworkMeta) rocket.getItemMeta();
            meta.setPower(power);
            rocket.setItemMeta(meta);
            result.add(rocket);
        }
        result.addAll(materialItems(List.of("FISHING_ROD", "FLINT_AND_STEEL", "EXPERIENCE_BOTTLE", "SNOWBALL", "BOOK",
                "CRAFTING_TABLE", "SPONGE", "POINTED_DRIPSTONE", "BUCKET", "CHORUS_FRUIT", "SHEARS", "PUFFERFISH_BUCKET")));
        return result;
    }

    private List<ItemStack> foods(int page) {
        List<ItemStack> result = new ArrayList<>();
        result.add(new ItemStack(Material.GOLDEN_APPLE));
        result.add(new ItemStack(Material.ENCHANTED_GOLDEN_APPLE));
        result.add(plugin.createSpecialItemForKit("golden_head", 1));
        result.add(new ItemStack(Material.GOLDEN_CARROT));
        result.add(new ItemStack(Material.COOKED_BEEF));
        result.add(new ItemStack(Material.COOKED_PORKCHOP));
        result.add(new ItemStack(Material.APPLE));
        result.addAll(materialItems(List.of("BREAD", "BAKED_POTATO", "COOKED_CHICKEN", "COOKED_MUTTON", "COOKED_RABBIT",
                "COOKED_COD", "COOKED_SALMON", "CARROT", "POTATO", "BEETROOT", "BEETROOT_SOUP", "MUSHROOM_STEW",
                "RABBIT_STEW", "PUMPKIN_PIE", "MELON_SLICE", "SWEET_BERRIES", "GLOW_BERRIES", "HONEY_BOTTLE",
                "DRIED_KELP", "COOKIE", "CAKE", "POISONOUS_POTATO")));
        return result;
    }

    private List<ItemStack> blocks(int page) {
        List<Material> materials = normalBlockCatalog();
        List<Material> special = Arrays.stream(Material.values()).filter(Material::isItem).filter(m -> m == Material.SHULKER_BOX || m.name().endsWith("_SHULKER_BOX")
                || m.name().endsWith("_DOOR") || m.name().endsWith("_FENCE") || m.name().endsWith("_FENCE_GATE")
                || m.name().endsWith("_WALL")).sorted(Comparator.comparing(Material::name)).toList();
        if (page == 4) return special.stream().filter(m -> m == Material.SHULKER_BOX || m.name().endsWith("_SHULKER_BOX")).map(ItemStack::new).toList();
        if (page == 5) return special.stream().filter(m -> m.name().endsWith("_DOOR") || m.name().endsWith("_FENCE")
                || m.name().endsWith("_FENCE_GATE")).map(ItemStack::new).toList();
        if (page == 6) return special.stream().filter(m -> m.name().endsWith("_WALL")).map(ItemStack::new).toList();
        int pageSize = page == 0 ? 33 : 32;
        int start = page == 0 ? 0 : 33 + (page - 1) * 32;
        if (start >= materials.size()) return List.of();
        return materials.subList(start, Math.min(materials.size(), start + pageSize)).stream().map(ItemStack::new).toList();
    }

    /**
     * The requested block browser has four standard pages (129 item slots) followed by
     * dedicated shulker, door/fence, and wall pages. Prioritize useful PvP/build blocks
     * before filling any remaining slots from the rest of the block registry.
     */
    private List<Material> normalBlockCatalog() {
        LinkedHashSet<Material> selected = new LinkedHashSet<>();
        List<String> priority = new ArrayList<>(List.of(
                "STONE", "COBBLESTONE", "MOSSY_COBBLESTONE", "STONE_BRICKS", "CRACKED_STONE_BRICKS", "MOSSY_STONE_BRICKS", "CHISELED_STONE_BRICKS",
                "ANDESITE", "POLISHED_ANDESITE", "DIORITE", "POLISHED_DIORITE", "GRANITE", "POLISHED_GRANITE",
                "DEEPSLATE", "COBBLED_DEEPSLATE", "POLISHED_DEEPSLATE", "DEEPSLATE_BRICKS", "DEEPSLATE_TILES",
                "BLACKSTONE", "POLISHED_BLACKSTONE", "POLISHED_BLACKSTONE_BRICKS", "NETHERRACK", "NETHER_BRICKS", "RED_NETHER_BRICKS",
                "BASALT", "POLISHED_BASALT", "END_STONE", "END_STONE_BRICKS", "PURPUR_BLOCK", "BRICKS", "MUD_BRICKS",
                "SANDSTONE", "CUT_SANDSTONE", "RED_SANDSTONE", "CUT_RED_SANDSTONE", "QUARTZ_BLOCK", "SMOOTH_QUARTZ",
                "PRISMARINE", "PRISMARINE_BRICKS", "DARK_PRISMARINE", "OBSIDIAN", "CRYING_OBSIDIAN", "GLASS", "TINTED_GLASS", "GLASS_PANE",
                "ICE", "PACKED_ICE", "BLUE_ICE", "SNOW_BLOCK", "CLAY", "GRAVEL", "SAND", "RED_SAND", "DIRT", "COARSE_DIRT",
                "MOSS_BLOCK", "GLOWSTONE", "SEA_LANTERN", "SLIME_BLOCK", "HONEY_BLOCK", "CRAFTING_TABLE", "FURNACE", "ENDER_CHEST",
                "CHEST", "BARREL", "ANVIL", "BEACON", "BOOKSHELF"
        ));
        String[] wood = {"OAK", "SPRUCE", "BIRCH", "JUNGLE", "ACACIA", "DARK_OAK", "MANGROVE", "CHERRY", "BAMBOO", "CRIMSON", "WARPED"};
        for (String type : wood) priority.add(type + "_PLANKS");
        priority.add("OAK_LOG");
        priority.add("SPRUCE_LOG");
        String[] colors = {"WHITE", "ORANGE", "MAGENTA", "LIGHT_BLUE", "YELLOW", "LIME", "PINK", "GRAY", "LIGHT_GRAY", "CYAN", "PURPLE", "BLUE", "BROWN", "GREEN", "RED", "BLACK"};
        for (String color : colors) priority.add(color + "_CONCRETE");
        for (String color : colors) priority.add(color + "_WOOL");
        for (String color : colors) priority.add(color + "_TERRACOTTA");

        for (String name : priority) addNormalBlock(selected, name);
        Arrays.stream(Material.values()).filter(Material::isBlock).filter(Material::isItem)
                .filter(m -> !isSpecialBlockPageMaterial(m))
                .sorted(Comparator.comparing(Material::name))
                .forEach(m -> { if (selected.size() < 129) selected.add(m); });
        return selected.stream().limit(129).toList();
    }

    private void addNormalBlock(Set<Material> selected, String name) {
        Material material = Material.matchMaterial(name);
        if (material != null && material.isBlock() && material.isItem() && !isSpecialBlockPageMaterial(material)) selected.add(material);
    }

    private boolean isSpecialBlockPageMaterial(Material material) {
        String name = material.name();
        return name.endsWith("_SHULKER_BOX") || name.endsWith("_DOOR") || name.endsWith("_FENCE")
                || name.endsWith("_FENCE_GATE") || name.endsWith("_WALL");
    }

    private List<ItemStack> arrows(int page) {
        List<ItemStack> result = new ArrayList<>();
        result.add(new ItemStack(Material.ARROW));
        result.add(new ItemStack(Material.SPECTRAL_ARROW));
        for (PotionType type : PotionType.values()) {
            ItemStack arrow = new ItemStack(Material.TIPPED_ARROW);
            PotionMeta meta = (PotionMeta) arrow.getItemMeta();
            meta.setBasePotionType(type);
            arrow.setItemMeta(meta);
            result.add(arrow);
        }
        int start = page == 0 ? 0 : 33 + (page - 1) * 32;
        int pageSize = page == 0 ? 33 : 32;
        return start >= result.size() ? List.of() : result.subList(start, Math.min(result.size(), start + pageSize));
    }

    private List<ItemStack> potions(int page) {
        List<ItemStack> result = new ArrayList<>();
        for (Material material : List.of(Material.POTION, Material.SPLASH_POTION, Material.LINGERING_POTION)) {
            for (PotionType type : PotionType.values()) {
                ItemStack potion = new ItemStack(material);
                PotionMeta meta = (PotionMeta) potion.getItemMeta();
                meta.setBasePotionType(type);
                potion.setItemMeta(meta);
                result.add(potion);
            }
        }
        int start = page == 0 ? 0 : 33 + (page - 1) * 32;
        int pageSize = page == 0 ? 33 : 32;
        return start >= result.size() ? List.of() : result.subList(start, Math.min(result.size(), start + pageSize));
    }

    private List<ItemStack> miscellaneous() {
        List<ItemStack> result = new ArrayList<>();
        result.add(plugin.createSpecialItemForKit("fireball", 1));
        result.add(plugin.createSpecialItemForKit("golden_head", 1));
        result.addAll(materialItems(List.of("RAIL", "MINECART", "SCAFFOLDING", "ARMOR_STAND",
                "CREEPER_SPAWN_EGG", "BREEZE_ROD", "STICK", "POWERED_RAIL", "DETECTOR_RAIL", "ACTIVATOR_RAIL")));
        return result;
    }

    private List<ItemStack> materialItems(List<String> names) {
        List<ItemStack> result = new ArrayList<>();
        for (String name : names) addItem(result, name);
        return result;
    }

    private int armorTargetFor(Material material) {
        String name = material.name();
        if (name.endsWith("_HELMET") || material == Material.TURTLE_HELMET || material == Material.CARVED_PUMPKIN) return 0;
        if (name.endsWith("_CHESTPLATE") || material == Material.ELYTRA) return 1;
        if (name.endsWith("_LEGGINGS")) return 2;
        if (name.endsWith("_BOOTS")) return 3;
        return -1;
    }

    private boolean matchesArmorTarget(Material material, int target) {
        String name = material.name();
        return switch (target) {
            case 0 -> name.endsWith("_HELMET") || material == Material.TURTLE_HELMET || material == Material.CARVED_PUMPKIN;
            case 1 -> name.endsWith("_CHESTPLATE") || material == Material.ELYTRA;
            case 2 -> name.endsWith("_LEGGINGS");
            case 3 -> name.endsWith("_BOOTS");
            default -> false;
        };
    }

    /** Adds an item stack atomically; if it will not fit, restores the exact prior storage state. */
    private boolean addToStorageSafely(Player player, ItemStack item, String failureMessage) {
        ItemStack[] previousStorage = cloneItems(player.getInventory().getStorageContents());
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(item.clone());
        if (!leftovers.isEmpty()) {
            player.getInventory().setStorageContents(previousStorage);
            Texts.send(player, failureMessage);
            return false;
        }
        return true;
    }

    /** Replace equipped draft armor without silently deleting the previous piece. */
    private boolean replaceArmor(Player player, Draft draft, int target, ItemStack replacement) {
        ItemStack previous = draft.armor[target];
        if (previous != null && !previous.getType().isAir()
                && !addToStorageSafely(player, previous, "&cYour inventory is full. Make room before replacing this armor piece.")) return false;
        draft.armor[target] = replacement == null ? null : replacement.clone();
        return true;
    }

    /** Replace the offhand draft item while returning the previous item to storage. */
    private boolean replaceOffhand(Player player, Draft draft, ItemStack replacement) {
        ItemStack previous = draft.offhand;
        if (previous != null && !previous.getType().isAir()
                && !addToStorageSafely(player, previous, "&cYour inventory is full. Make room before replacing the offhand item.")) return false;
        draft.offhand = replacement == null ? null : replacement.clone();
        return true;
    }

    private void addItem(List<ItemStack> items, String name) {
        Material material = Material.matchMaterial(name);
        if (material != null && !material.isAir()) items.add(new ItemStack(material));
    }

    private List<ArenaData> availableCustomKitArenas(Draft draft) {
        boolean bedfight = draft != null && draft.flags.getOrDefault(KitRulesManager.Rule.BEDFIGHT, false);
        return plugin.getArenaManager().getDuelMapsForCustomKit(draft == null ? null : draft.sourceKitId, bedfight);
    }

    private static int arenaMenuCapacity() { return 33; }

    private void openArenaSelection(Player player, int requestedPage) {
        Draft draft = drafts.get(player.getUniqueId());
        if (draft == null) return;
        syncContents(player, draft);
        List<ArenaData> arenas = availableCustomKitArenas(draft);
        int pageCount = Math.max(1, (arenas.size() + arenaMenuCapacity() - 1) / arenaMenuCapacity());
        int page = Math.max(0, Math.min(requestedPage, pageCount - 1));
        CustomKitHolder holder = holder(CustomKitHolder.Type.ARENAS, player, draft.slot, null, page, -1);
        Inventory inventory = create(holder, 36, "&b&lSelect Arena");
        fill(inventory, Material.GRAY_STAINED_GLASS_PANE);
        int[] slots = new int[arenaMenuCapacity()];
        int position = 0;
        for (int candidate = 0; candidate < 36; candidate++) {
            if (candidate == 27 || candidate == 31 || candidate == 35) continue;
            slots[position++] = candidate;
        }
        int start = page * arenaMenuCapacity();
        for (int i = start; i < Math.min(arenas.size(), start + arenaMenuCapacity()); i++) {
            ArenaData arena = arenas.get(i);
            int guiSlot = slots[i - start];
            boolean selected = draft.selectedArenaId != null && draft.selectedArenaId.equalsIgnoreCase(arena.id());
            List<String> lore = new ArrayList<>(List.of("", "&7Left-click: &aSelect", "&7Right-click: &cUnselect"));
            if (selected) lore.add("&aCurrently selected");
            inventory.setItem(guiSlot, menuItem(Material.GRASS_BLOCK, "&b&l" + formatArenaName(arena.id()), lore));
            holder.mapChoice(guiSlot, arena.id());
        }
        if (arenas.isEmpty()) {
            inventory.setItem(13, menuItem(Material.BARRIER, "&cNo available arenas", List.of("&7No enabled arena is currently available.")));
        }
        inventory.setItem(31, menuItem(Material.ARROW, "&b&lBack", List.of("&7Return to custom kit settings.")));
        if (page > 0) inventory.setItem(27, menuItem(Material.ARROW, "&b&lLast page &7(" + (page + 1) + "/" + pageCount + ")", List.of()));
        if (page + 1 < pageCount) inventory.setItem(35, menuItem(Material.ARROW, "&b&lNext page &7(" + (page + 2) + "/" + pageCount + ")", List.of()));
        switchTo(player, inventory);
    }

    private String formatArenaName(String id) {
        if (id == null || id.isBlank()) return "Random";
        String readable = id.replace('_', ' ').replace('-', ' ');
        StringBuilder result = new StringBuilder();
        for (String part : readable.split("\\s+")) {
            if (part.isBlank()) continue;
            if (result.length() > 0) result.append(' ');
            result.append(part.substring(0, 1).toUpperCase(Locale.ROOT));
            if (part.length() > 1) result.append(part.substring(1));
        }
        return result.toString();
    }

    private int enchantPageCount(Draft draft) {
        if (draft == null || draft.enchantTarget == null || draft.enchantTarget.getType().isAir()) return 1;
        long count = Registry.ENCHANTMENT.stream()
                .filter(enchantment -> enchantment.canEnchantItem(draft.enchantTarget)
                        || draft.enchantTarget.containsEnchantment(enchantment)).count();
        return Math.max(1, (int) ((count + 24) / 25));
    }

    private int pageCount(String category) {
        if ("blocks".equals(category)) return 7;
        if ("tools".equals(category)) return 2;
        if ("arrows".equals(category)) return Math.max(1, 1 + (Math.max(0, arrowCount() - 33) + 31) / 32);
        if ("potions".equals(category)) return Math.max(1, Math.min(5, 1 + (Math.max(0, catalog("potions", 0).size() - 33) + 31) / 32));
        int size = catalog(category, 0).size();
        return Math.max(1, (size + 32) / 33);
    }

    private int arrowCount() { return 2 + PotionType.values().length; }

    private String categoryTitle(String category) {
        return switch (category) {
            case "tools" -> "Tools & Weapons"; case "armor" -> "Armor"; case "utility" -> "Utility";
            case "food" -> "Food"; case "blocks" -> "Blocks"; case "arrows" -> "Arrows";
            case "potions" -> "Potions"; case "misc" -> "Miscellaneous"; default -> "Custom Kit";
        };
    }

    private boolean hasSlotAccess(Player player, int slot) {
        if (slot <= 4) return true;
        String permission = plugin.getConfig().getString("custom-kits.slots." + slot + ".permission", "");
        return permission == null || permission.isBlank() || player.hasPermission(permission);
    }

    private String requiredRank(int slot) {
        return plugin.getConfig().getString("custom-kits.slots." + slot + ".required-rank", "Your Rank");
    }

    private int indexOfSlot(int guiSlot) {
        for (int i = 0; i < CUSTOM_SLOTS.length; i++) if (CUSTOM_SLOTS[i] == guiSlot) return i;
        return -1;
    }

    private boolean isYesSlot(int slot) { return slot == 10 || slot == 11 || slot == 12 || slot == 19 || slot == 20 || slot == 21 || slot == 28 || slot == 29 || slot == 30; }
    private boolean isNoSlot(int slot) { return slot == 14 || slot == 15 || slot == 16 || slot == 23 || slot == 24 || slot == 25 || slot == 32 || slot == 33 || slot == 34; }

    private CustomKitHolder holder(CustomKitHolder.Type type, Player player, int customSlot, String category, int page, int armorTarget) {
        return new CustomKitHolder(type, player.getUniqueId(), customSlot, category, page, armorTarget);
    }

    private Inventory create(CustomKitHolder holder, int size, String title) {
        Inventory inventory = Bukkit.createInventory(holder, size, menuText(title));
        holder.setInventory(inventory);
        return inventory;
    }

    private void fill(Inventory inventory, Material material) {
        ItemStack filler = ItemTooltips.hideTooltip(new ItemStack(material));
        for (int i = 0; i < inventory.getSize(); i++) inventory.setItem(i, filler.clone());
    }

    private Component menuText(String text) {
        return Texts.nonItalic(LEGACY.deserialize(text == null ? "" : text));
    }

    private Component menuLore(String text) {
        return Texts.nonItalic(LEGACY.deserialize(text == null ? "" : text));
    }

    private ItemStack menuItem(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material == null || material.isAir() ? Material.BARRIER : material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(menuText(name));
        if (lore != null) meta.lore(lore.stream().map(this::menuLore).toList());
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        return ItemTooltips.hideWeaponAttributes(item);
    }

    private ItemStack displayIcon(ItemStack source) {
        if (source == null) return new ItemStack(Material.AIR);
        ItemStack item = source.clone();
        item.setAmount(1);
        return ItemTooltips.hideWeaponAttributes(item);
    }

    private String path(UUID uuid, int slot) { return "players." + uuid + ".slots." + slot; }
    private boolean saveData() {
        try { data.save(file); return true; }
        catch (IOException exception) {
            plugin.getLogger().severe("Could not save custom-kits.yml: " + exception.getMessage());
            return false;
        }
    }

    private Material parseMaterial(String input) {
        if (input == null) return null;
        return Material.matchMaterial(input);
    }

    private ItemStack[] readItems(List<?> list, int size) {
        ItemStack[] result = new ItemStack[size];
        if (list == null) return result;
        for (int i = 0; i < Math.min(list.size(), size); i++) if (list.get(i) instanceof ItemStack item) result[i] = item.clone();
        return result;
    }

    private ItemStack[] resize(ItemStack[] source, int size) {
        ItemStack[] result = new ItemStack[size];
        if (source != null) for (int i = 0; i < Math.min(source.length, size); i++) result[i] = clone(source[i]);
        return result;
    }

    private ItemStack[] cloneItems(ItemStack[] source) {
        if (source == null) return new ItemStack[0];
        ItemStack[] result = new ItemStack[source.length];
        for (int i = 0; i < source.length; i++) result[i] = clone(source[i]);
        return result;
    }

    private ItemStack clone(ItemStack item) { return item == null ? null : item.clone(); }

    private String titleCase(String key) {
        String[] parts = key.replace('_', ' ').split(" ");
        StringJoiner joiner = new StringJoiner(" ");
        for (String part : parts) if (!part.isBlank()) joiner.add(Character.toUpperCase(part.charAt(0)) + part.substring(1));
        return joiner.toString();
    }

    private String roman(int number) {
        int[] values = {50, 40, 10, 9, 5, 4, 1};
        String[] numerals = {"L", "XL", "X", "IX", "V", "IV", "I"};
        StringBuilder result = new StringBuilder();
        int remaining = Math.max(1, number);
        for (int i = 0; i < values.length; i++) while (remaining >= values[i]) { remaining -= values[i]; result.append(numerals[i]); }
        return result.toString();
    }

    /** Restores any online player's inventory if the server shuts down while the editor is open. */
    public void shutdown() {
        for (Map.Entry<UUID, Draft> entry : new ArrayList<>(drafts.entrySet())) {
            Player player = Bukkit.getPlayer(entry.getKey());
            Draft draft = drafts.remove(entry.getKey());
            if (player != null && player.isOnline() && draft != null) restoreOriginal(player, draft);
        }
    }

    private static final class Draft {
        final int slot;
        String name;
        ItemStack icon;
        ItemStack[] contents = new ItemStack[36];
        ItemStack[] armor = new ItemStack[4];
        ItemStack offhand;
        ItemStack enchantTarget;
        String sourceKitId;
        String selectedArenaId;
        final EnumMap<KitRulesManager.Rule, Boolean> flags = new EnumMap<>(KitRulesManager.Rule.class);
        int roundsToWin = 1;
        int tntIgnitionSeconds = 2;
        int creeperIgnitionSeconds = 2;
        String activeCategory;
        int activePage;
        int activeArmorTarget = -1;
        ItemStack[] originalContents;
        ItemStack[] originalArmor;
        ItemStack originalOffhand;
        ItemStack originalCursor;
        int originalHeldSlot;
        org.bukkit.GameMode originalGameMode;
        int originalFood;
        float originalSaturation;
        boolean switching;
        boolean closing;
        boolean dialogOpen;
        Draft(int slot) { this.slot = slot; }
    }
}