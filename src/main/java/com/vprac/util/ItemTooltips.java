package com.vprac.util;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** Small helpers for changing tooltip presentation without changing combat attributes. */
public final class ItemTooltips {
    private ItemTooltips() {}

    /** Hides weapon/tool attribute tooltips only when an item is displayed as a menu/dialog icon. */
    public static ItemStack hideWeaponAttributes(ItemStack item) {
        if (item == null || item.getType().isAir()) return item;
        String type = item.getType().name();
        boolean weaponOrTool = type.endsWith("_SWORD") || type.endsWith("_AXE")
                || type.endsWith("_PICKAXE") || type.endsWith("_SHOVEL") || type.endsWith("_HOE")
                || type.endsWith("_SPEAR") || type.equals("BOW") || type.equals("CROSSBOW")
                || type.equals("TRIDENT") || type.equals("MACE");
        return weaponOrTool ? hideAttributes(item) : item;
    }

    /** Hides implicit weapon/armor attribute lines on this item stack while preserving its stats. */
    public static ItemStack hideAttributes(ItemStack item) {
        if (item == null || item.getType().isAir()) return item;

        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            // Legacy-compatible flag. On 1.21.11 the component below is also needed for
            // implicit default modifiers such as a sword's attack damage/speed or armor value.
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            item.setItemMeta(meta);
        }

        TooltipDisplay current = item.getData(DataComponentTypes.TOOLTIP_DISPLAY);
        TooltipDisplay.Builder builder = TooltipDisplay.tooltipDisplay()
                .addHiddenComponents(DataComponentTypes.ATTRIBUTE_MODIFIERS);
        if (current != null) {
            builder.hideTooltip(current.hideTooltip());
            for (var component : current.hiddenComponents()) {
                builder.addHiddenComponents(component);
            }
        }
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, builder.build());
        return item;
    }
    /** Hides the complete client tooltip for decorative menu filler/control items. */
    public static ItemStack hideTooltip(ItemStack item) {
        if (item == null || item.getType().isAir()) return item;
        TooltipDisplay current = item.getData(DataComponentTypes.TOOLTIP_DISPLAY);
        TooltipDisplay.Builder builder = TooltipDisplay.tooltipDisplay().hideTooltip(true);
        if (current != null) {
            for (var component : current.hiddenComponents()) builder.addHiddenComponents(component);
        }
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, builder.build());
        return item;
    }

}