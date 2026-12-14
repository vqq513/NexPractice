package com.vprac.ui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Identifies a NexPractice custom-kit inventory and its navigation context. */
public final class CustomKitHolder implements InventoryHolder {
    public enum Type { HOME, CREATE, PRESETS, EDITOR, CATEGORY, ENCHANTER, SETTINGS, FLAGS, ARENAS, DELETE }

    private final Type type;
    private final UUID viewer;
    private final int customSlot;
    private String category;
    private int page;
    private int armorTarget;
    private final Map<Integer, String> choices = new HashMap<>();
    private Inventory inventory;

    public CustomKitHolder(Type type, UUID viewer, int customSlot, String category, int page, int armorTarget) {
        this.type = type;
        this.viewer = viewer;
        this.customSlot = customSlot;
        this.category = category;
        this.page = page;
        this.armorTarget = armorTarget;
    }

    public Type type() { return type; }
    public UUID viewer() { return viewer; }
    public int customSlot() { return customSlot; }
    public String category() { return category; }
    public int page() { return page; }
    public void setContext(String category, int page, int armorTarget) {
        this.category = category;
        this.page = Math.max(0, page);
        this.armorTarget = armorTarget;
        this.choices.clear();
    }
    /** -1 means put the selected item in storage; 0..3 armor; 4 offhand. */
    public int armorTarget() { return armorTarget; }
    public void mapChoice(int slot, String key) { choices.put(slot, key); }
    public void clearChoices() { choices.clear(); }
    public String choiceAt(int slot) { return choices.get(slot); }
    public void setInventory(Inventory inventory) { this.inventory = inventory; }
    @Override public Inventory getInventory() { return inventory; }
}