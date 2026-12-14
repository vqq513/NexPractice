package com.vprac.duel;

import com.vprac.VpracPlugin;
import com.vprac.arena.ArenaData;
import com.vprac.kit.KitData;
import com.vprac.kit.CustomKitManager;
import com.vprac.kit.KitRulesManager;
import com.vprac.util.Texts;
import com.vprac.util.ItemTooltips;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Direct duel requests using native Paper Dialogs and the shared solo match lifecycle. */
public final class DuelManager {
    private static final long REQUEST_LIFETIME_MILLIS = 60_000L;
    private static final long REQUEST_LIFETIME_TICKS = 20L * 60L;
    private static final long DENY_COOLDOWN_MILLIS = 30_000L;
    private static final BinaryTagHolder EMPTY_TAG = BinaryTagHolder.binaryTagHolder("{}");
    private static final int MIN_ROUNDS_TO_WIN = 1;
    private static final int MAX_ROUNDS_TO_WIN = 25;

    private final VpracPlugin plugin;
    /** At most one pending duel request per target, to keep the accept/decline UI unambiguous. */
    private final Map<UUID, DuelRequest> requestsByTarget = new HashMap<>();
    /** A target's denial starts a global, temporary cooldown for the player who sent the request. */
    private final Map<UUID, Long> denyCooldownUntil = new HashMap<>();
    /** Each requester can have only one active duel-setup dialog flow at a time. */
    private final Map<UUID, DuelSetup> setupsByRequester = new HashMap<>();

    public DuelManager(VpracPlugin plugin) { this.plugin = plugin; }

    public void openKitSelectionMenu(Player requester, Player target) {
        openKitSelectionMenu(requester, target, 1);
    }

    public void openKitSelectionMenu(Player requester, Player target, int requestedPage) {
        if (requester == null || target == null || !requester.isOnline() || !target.isOnline()) return;
        if (!checkDenyCooldown(requester, true)) return;
        if (!validateCanChallenge(requester, target, true)) return;

        List<String> kits = plugin.getKitManager().getKitIds();
        int pageCount = kitPageCount(kits.size());
        int page = Math.max(1, Math.min(pageCount, requestedPage));
        int start = (page - 1) * VpracPlugin.QUEUE_DIALOG_KITS_PER_PAGE;
        int end = Math.min(kits.size(), start + VpracPlugin.QUEUE_DIALOG_KITS_PER_PAGE);
        List<DialogBody> body = new ArrayList<>();
        if (pageCount > 1) {
            Component links = Component.empty();
            for (int number = 1; number <= pageCount; number++) {
                if (number > 1) links = links.append(Component.text("  -  ", NamedTextColor.GRAY));
                String label = plugin.queueDialogPageName(number);
                Component pageLink = net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                        .legacyAmpersand().deserialize(label)
                        .clickEvent(custom("duel/page/" + target.getUniqueId() + "/" + number))
                        .hoverEvent(HoverEvent.showText(Component.text("Open " + stripColorCodes(label), NamedTextColor.GRAY)));
                links = links.append(pageLink);
            }
            body.add(DialogBody.plainMessage(links, 360));
        }
        body.add(DialogBody.plainMessage(Component.text(
                "Choose a kit for your duel with " + target.getName() + ".", NamedTextColor.GRAY), 360));
        for (int index = start; index < end; index++) {
            String kitId = kits.get(index);
            Component clickableName = Component.text(plugin.getKitManager().getDisplayName(kitId), NamedTextColor.AQUA)
                    .clickEvent(custom("duel/kit/" + target.getUniqueId() + "/" + page + "/" + kitId))
                    .hoverEvent(HoverEvent.showText(Component.text(
                            "Configure a " + plugin.getKitManager().getDisplayName(kitId) + " duel against " + target.getName() + ".", NamedTextColor.GRAY)));
            Material icon = plugin.getKitManager().getIconMaterial(kitId);
            body.add(DialogBody.item(ItemTooltips.hideWeaponAttributes(new ItemStack(icon)),
                    DialogBody.plainMessage(clickableName.append(Component.text("  ·  click to configure", NamedTextColor.GRAY)), 340),
                    true, true, 24, 24));
        }
        if (kits.isEmpty()) body.add(DialogBody.plainMessage(Component.text("No kits are configured yet.", NamedTextColor.RED), 360));

        Component customLabel = Component.object(ObjectContents.sprite(Key.key("minecraft", "items"), Key.key("minecraft", "item/compass_16")))
                .append(Component.text(" Custom Kits", NamedTextColor.AQUA, TextDecoration.BOLD));
        ActionButton customKits = ActionButton.builder(customLabel)
                .action(DialogAction.customClick(Key.key("vprac", "duel/custom/open/" + target.getUniqueId() + "/" + page), EMPTY_TAG)).build();
        ActionButton close = ActionButton.builder(Component.text("Close", NamedTextColor.GRAY)).build();
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("Duel " + target.getName(), NamedTextColor.AQUA))
                        .body(body).canCloseWithEscape(true).pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                .type(DialogType.multiAction(List.of(customKits), close, 1)));
        requester.showDialog(dialog);
    }

    private int kitPageCount(int kitCount) {
        return plugin.queueDialogPageCount(kitCount);
    }

    private String stripColorCodes(String value) {
        return org.bukkit.ChatColor.stripColor(org.bukkit.ChatColor.translateAlternateColorCodes('&', value));
    }

    private void openCustomKitSelectionMenu(Player requester, Player target, int returnPage) {
        if (requester == null || target == null || !requester.isOnline() || !target.isOnline()) return;
        if (!checkDenyCooldown(requester, true) || !validateCanChallenge(requester, target, true)) return;
        List<CustomKitManager.SavedCustomKit> customKits = plugin.getCustomKitManager().getAvailableSavedKits(requester);
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(Component.text("Choose one of your saved custom kits to duel " + target.getName() + ".", NamedTextColor.GRAY), 360));
        for (CustomKitManager.SavedCustomKit customKit : customKits) {
            Component name = Component.text(customKit.name(), NamedTextColor.AQUA)
                    .clickEvent(custom("duel/custom/select/" + target.getUniqueId() + "/" + customKit.slot()))
                    .hoverEvent(HoverEvent.showText(Component.text("Use this custom kit for the duel.", NamedTextColor.GRAY)));
            body.add(DialogBody.item(ItemTooltips.hideWeaponAttributes(customKit.icon()),
                    DialogBody.plainMessage(name.append(Component.text("  ·  select", NamedTextColor.GRAY)), 340), true, true, 24, 24));
        }
        if (customKits.isEmpty()) body.add(DialogBody.plainMessage(
                Component.text("You haven't saved any custom kits yet. Create one in Kit Editor first.", NamedTextColor.YELLOW), 360));
        ActionButton back = ActionButton.builder(Component.text("Back", NamedTextColor.AQUA, TextDecoration.BOLD))
                .action(DialogAction.customClick(Key.key("vprac", "duel/custom/back/" + target.getUniqueId() + "/" + returnPage), EMPTY_TAG)).build();
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("Custom Kits", NamedTextColor.AQUA, TextDecoration.BOLD))
                        .body(body).canCloseWithEscape(true).pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                .type(DialogType.notice(back)));
        requester.showDialog(dialog);
    }

    /** Handles duel setup, map selection, request confirmation, acceptance, and denial clicks. */
    public boolean handleCustomClick(PlayerCustomClickEvent event, Player clicker) {
        Key key = event.getIdentifier();
        if (!key.namespace().equals("vprac") || !key.value().startsWith("duel/")) return false;

        String[] parts = key.value().split("/", -1);
        if (parts.length < 2) return true;
        String action = parts[1];

        if (action.equals("page")) {
            if (parts.length != 4) return true;
            UUID targetId = parseUuid(parts[2]);
            int page;
            try { page = Integer.parseInt(parts[3]); } catch (NumberFormatException exception) { return true; }
            Player target = targetId == null ? null : Bukkit.getPlayer(targetId);
            if (target == null || !target.isOnline() || page < 1 || page > kitPageCount(plugin.getKitManager().getKitIds().size())) return true;
            openKitSelectionMenu(clicker, target, page);
            return true;
        }

        if (action.equals("custom")) {
            if (parts.length < 4) return true;
            String customAction = parts[2];
            UUID targetId = parseUuid(parts[3]);
            Player target = targetId == null ? null : Bukkit.getPlayer(targetId);
            if (target == null || !target.isOnline()) {
                Texts.send(clicker, "That player is no longer online.");
                return true;
            }
            if (customAction.equals("open") && parts.length == 5) {
                int returnPage;
                try { returnPage = Integer.parseInt(parts[4]); } catch (NumberFormatException exception) { return true; }
                if (returnPage < 1 || returnPage > kitPageCount(plugin.getKitManager().getKitIds().size())) return true;
                openCustomKitSelectionMenu(clicker, target, returnPage);
                return true;
            }
            if (customAction.equals("back") && parts.length == 5) {
                int returnPage;
                try { returnPage = Integer.parseInt(parts[4]); } catch (NumberFormatException exception) { return true; }
                openKitSelectionMenu(clicker, target, returnPage);
                return true;
            }
            if (customAction.equals("select") && parts.length == 5) {
                int slot;
                try { slot = Integer.parseInt(parts[4]); } catch (NumberFormatException exception) { return true; }
                CustomKitManager.SavedCustomKit selected = plugin.getCustomKitManager().getAvailableSavedKits(clicker).stream()
                        .filter(candidate -> candidate.slot() == slot).findFirst().orElse(null);
                if (selected == null || selected.kitData() == null) {
                    Texts.send(clicker, "That custom kit no longer exists.");
                    openCustomKitSelectionMenu(clicker, target, 1);
                    return true;
                }
                openCustomDuelInformation(clicker, targetId, selected);
                return true;
            }
            return true;
        }

        if (action.equals("kit") || action.equals("send")) {
            // "send" is retained as a compatibility route for stale kit-selection dialogs.
            UUID targetId;
            String kitId;
            if (parts.length == 5) {
                targetId = parseUuid(parts[2]);
                int page;
                try { page = Integer.parseInt(parts[3]); } catch (NumberFormatException exception) { return true; }
                if (page < 1 || page > kitPageCount(plugin.getKitManager().getKitIds().size())) return true;
                kitId = parts[4];
            } else if (parts.length == 4) {
                targetId = parseUuid(parts[2]);
                kitId = parts[3];
            } else return true;
            if (targetId == null) {
                Texts.send(clicker, "That duel action is invalid.");
                return true;
            }
            openDuelInformation(clicker, targetId, kitId.toLowerCase(Locale.ROOT));
            return true;
        }

        if (action.equals("map")) {
            if (parts.length < 4) return true;
            DuelSetup setup = setupFor(clicker, parts[3]);
            if (setup == null) {
                Texts.send(clicker, "That duel setup is no longer available. Start again.");
                return true;
            }
            captureRoundsFromDialog(event, setup);
            String mapAction = parts[2];
            if (mapAction.equals("open") && parts.length == 4) {
                openMapSelectionDialog(clicker, setup);
            } else if (mapAction.equals("back") && parts.length == 4) {
                openDuelInformationDialog(clicker, setup);
            } else if (mapAction.equals("select") && parts.length == 5) {
                String selected = parts[4];
                if (selected.equalsIgnoreCase("random")) {
                    setup.arenaId = null;
                    openDuelInformationDialog(clicker, setup);
                } else {
                    ArenaData selectedMap = findDuelMap(setup, selected);
                    if (selectedMap == null) {
                        Texts.send(clicker, "That map is no longer available for this kit.");
                        openMapSelectionDialog(clicker, setup);
                    } else {
                        setup.arenaId = selectedMap.id();
                        openDuelInformationDialog(clicker, setup);
                    }
                }
            }
            return true;
        }

        if (action.equals("start")) {
            if (parts.length != 3) return true;
            DuelSetup setup = setupFor(clicker, parts[2]);
            if (setup == null) {
                Texts.send(clicker, "That duel setup is no longer available. Start again.");
                return true;
            }
            captureRoundsFromDialog(event, setup);
            Player target = Bukkit.getPlayer(setup.targetId);
            if (target == null || !target.isOnline()) {
                setupsByRequester.remove(clicker.getUniqueId());
                Texts.send(clicker, "That player is no longer online.");
                return true;
            }
            boolean sent = setup.customKit == null
                    ? sendRequest(clicker, target.getUniqueId(), setup.kitId, setup.roundsToWin, setup.arenaId)
                    : sendRequest(clicker, target.getUniqueId(), setup.customKit.id(), setup.roundsToWin, setup.arenaId,
                            setup.customKit, setup.customKitName, setup.customSourceKitId, setup.customKitRules);
            if (sent) {
                setupsByRequester.remove(clicker.getUniqueId());
                clicker.closeDialog();
            } else {
                openDuelInformationDialog(clicker, setup);
            }
            return true;
        }

        if (action.equals("cancel")) {
            if (parts.length == 3) {
                DuelSetup setup = setupFor(clicker, parts[2]);
                if (setup != null) setupsByRequester.remove(clicker.getUniqueId());
            }
            clicker.closeDialog();
            return true;
        }

        if (action.equals("accept") || action.equals("deny")) {
            if (parts.length != 5) return true;
            UUID requestToken = parseUuid(parts[2]);
            UUID requesterId = parseUuid(parts[3]);
            if (requestToken == null || requesterId == null) {
                Texts.send(clicker, "That duel action is invalid.");
                return true;
            }
            String kitId = parts[4].toLowerCase(Locale.ROOT);
            if (action.equals("accept")) acceptRequest(clicker, requestToken, requesterId, kitId);
            else denyRequest(clicker, requestToken, requesterId, kitId);
        }
        return true;
    }

    private void openDuelInformation(Player requester, UUID targetId, String kitId) {
        Player target = Bukkit.getPlayer(targetId);
        if (target == null || !target.isOnline()) {
            Texts.send(requester, "That player is no longer online.");
            return;
        }
        if (!plugin.getKitManager().exists(kitId)) {
            Texts.send(requester, "That kit no longer exists.");
            return;
        }
        if (!checkDenyCooldown(requester, true) || !validateCanChallenge(requester, target, true)) return;

        DuelSetup setup = new DuelSetup(UUID.randomUUID(), targetId, kitId.toLowerCase(Locale.ROOT));
        setupsByRequester.put(requester.getUniqueId(), setup);
        openDuelInformationDialog(requester, setup);
    }

    private void openCustomDuelInformation(Player requester, UUID targetId, CustomKitManager.SavedCustomKit selected) {
        Player target = Bukkit.getPlayer(targetId);
        if (target == null || !target.isOnline()) {
            Texts.send(requester, "That player is no longer online.");
            return;
        }
        if (!checkDenyCooldown(requester, true) || !validateCanChallenge(requester, target, true)) return;
        KitData kitData = selected.kitData();
        if (kitData == null) return;
        DuelSetup setup = new DuelSetup(UUID.randomUUID(), targetId, selected.sourceKitId(), kitData,
                selected.name(), selected.sourceKitId(), selected.rules());
        setup.roundsToWin = selected.rules().roundsToWin();
        String preferredArena = selected.selectedArenaId();
        boolean bedfight = selected.rules().isEnabled(KitRulesManager.Rule.BEDFIGHT);
        if (preferredArena != null && plugin.getArenaManager().getDuelMapsForCustomKit(selected.sourceKitId(), bedfight).stream()
                .anyMatch(arena -> arena.id().equalsIgnoreCase(preferredArena))) {
            setup.arenaId = preferredArena;
        }
        setupsByRequester.put(requester.getUniqueId(), setup);
        openDuelInformationDialog(requester, setup);
    }

    private void openDuelInformationDialog(Player requester, DuelSetup setup) {
        Player target = Bukkit.getPlayer(setup.targetId);
        if (target == null || !target.isOnline()) {
            setupsByRequester.remove(requester.getUniqueId());
            Texts.send(requester, "That player is no longer online.");
            return;
        }
        if (setup.customKit == null && (setup.kitId == null || !plugin.getKitManager().exists(setup.kitId))) {
            setupsByRequester.remove(requester.getUniqueId());
            Texts.send(requester, "That kit no longer exists.");
            return;
        }

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(setup.customKit == null
                ? duelSummary(target, setup.kitId) : duelSummary(target, setup.customKit, setup.customKitName), 360));
        body.add(DialogBody.plainMessage(Component.text(" "), 360));
        Component mapLine = Component.text("Map: " + (setup.arenaId == null ? "Random" : formatMapName(setup.arenaId)),
                        NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(" (Click to select)", NamedTextColor.GRAY))
                .clickEvent(custom("duel/map/open/" + setup.token))
                .hoverEvent(HoverEvent.showText(Component.text("Choose which arena map this duel uses.", NamedTextColor.GRAY)));
        body.add(DialogBody.plainMessage(mapLine, 360));

        DialogInput roundsInput = DialogInput.numberRange("duel_rounds",
                        Component.text("First to", NamedTextColor.WHITE, TextDecoration.BOLD),
                        MIN_ROUNDS_TO_WIN, MAX_ROUNDS_TO_WIN)
                .width(300)
                .labelFormat("%s %s")
                .initial((float) clampRounds(setup.roundsToWin))
                .step(1.0f)
                .build();

        Component duelButtonLabel = Component.text("Duel ", NamedTextColor.AQUA, TextDecoration.BOLD)
                .append(playerHead(target))
                .append(Component.text(target.getName(), NamedTextColor.AQUA, TextDecoration.BOLD));
        ActionButton duelButton = ActionButton.builder(duelButtonLabel)
                .action(DialogAction.customClick(Key.key("vprac", "duel/start/" + setup.token), EMPTY_TAG))
                .build();
        ActionButton cancelButton = ActionButton.builder(Component.text("Cancel", NamedTextColor.GRAY))
                .action(DialogAction.customClick(Key.key("vprac", "duel/cancel/" + setup.token), EMPTY_TAG))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("DUEL Information", NamedTextColor.AQUA, TextDecoration.BOLD))
                        .body(body)
                        .inputs(List.of(roundsInput))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .build())
                .type(DialogType.multiAction(List.of(duelButton), cancelButton, 1)));
        requester.showDialog(dialog);
    }

    private Component duelSummary(Player target, String kitId) {
        Material iconMaterial = plugin.getKitManager().getIconMaterial(kitId);
        Key itemAtlas = Key.key("minecraft", "items");
        Key itemSprite = Key.key("minecraft", "item/" + iconMaterial.getKey().getKey());
        return Component.text("Dueling ", NamedTextColor.AQUA)
                .append(playerHead(target))
                .append(Component.text(" " + target.getName(), NamedTextColor.RED))
                .append(Component.text(" with ", NamedTextColor.AQUA))
                .append(Component.object(ObjectContents.sprite(itemAtlas, itemSprite)))
                .append(Component.text(plugin.getKitManager().getDisplayName(kitId), NamedTextColor.AQUA));
    }

    private Component duelSummary(Player target, KitData customKit, String customKitName) {
        Material iconMaterial = customKit.icon() == null ? Material.DIAMOND_SWORD : customKit.icon();
        Key itemAtlas = Key.key("minecraft", "items");
        Key itemSprite = Key.key("minecraft", "item/" + iconMaterial.getKey().getKey());
        return Component.text("Dueling ", NamedTextColor.AQUA)
                .append(playerHead(target))
                .append(Component.text(" " + target.getName(), NamedTextColor.RED))
                .append(Component.text(" with ", NamedTextColor.AQUA))
                .append(Component.object(ObjectContents.sprite(itemAtlas, itemSprite)))
                .append(Component.text(customKitName, NamedTextColor.AQUA));
    }

    private Component playerHead(Player player) {
        return Component.object(ObjectContents.playerHead(player.getUniqueId()));
    }

    private void openMapSelectionDialog(Player requester, DuelSetup setup) {
        List<DialogBody> body = new ArrayList<>();
        String duelKitLabel = setup.customKit == null
                ? plugin.getKitManager().getDisplayName(setup.kitId) : setup.customKitName;
        body.add(DialogBody.plainMessage(Component.text(
                "Choose a map for " + duelKitLabel + ".", NamedTextColor.GRAY), 360));
        List<ActionButton> actions = new ArrayList<>();
        actions.add(mapButton("Random", "duel/map/select/" + setup.token + "/random"));

        List<ArenaData> maps = setup.customKit == null
                ? plugin.getArenaManager().getDuelMapsForKit(setup.kitId)
                : plugin.getArenaManager().getDuelMapsForCustomKit(setup.customSourceKitId,
                        setup.customKitRules != null && setup.customKitRules.isEnabled(KitRulesManager.Rule.BEDFIGHT));
        for (ArenaData map : maps) {
            actions.add(mapButton(formatMapName(map.id()), "duel/map/select/" + setup.token + "/" + map.id()));
        }
        if (maps.isEmpty()) {
            body.add(DialogBody.plainMessage(Component.text(
                    "No enabled maps are currently configured for this kit. Random will be used if one becomes available before the duel is accepted.",
                    NamedTextColor.YELLOW), 360));
        }

        ActionButton back = ActionButton.builder(Component.text("Back", NamedTextColor.GRAY))
                .action(DialogAction.customClick(Key.key("vprac", "duel/map/back/" + setup.token), EMPTY_TAG))
                .build();
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("Select Duel Map", NamedTextColor.AQUA, TextDecoration.BOLD))
                        .body(body).canCloseWithEscape(true).pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                .type(DialogType.multiAction(actions, back, 2)));
        requester.showDialog(dialog);
    }

    private ActionButton mapButton(String label, String action) {
        return ActionButton.builder(Component.text(label, NamedTextColor.AQUA))
                .action(DialogAction.customClick(Key.key("vprac", action), EMPTY_TAG))
                .build();
    }

    private ArenaData findDuelMap(DuelSetup setup, String arenaId) {
        if (arenaId == null) return null;
        List<ArenaData> maps = setup.customKit == null
                ? plugin.getArenaManager().getDuelMapsForKit(setup.kitId)
                : plugin.getArenaManager().getDuelMapsForCustomKit(setup.customSourceKitId,
                        setup.customKitRules != null && setup.customKitRules.isEnabled(KitRulesManager.Rule.BEDFIGHT));
        for (ArenaData map : maps) if (map.id().equalsIgnoreCase(arenaId)) return map;
        return null;
    }

    private String formatMapName(String id) {
        String readable = id == null ? "Random" : id.replace('_', ' ').replace('-', ' ');
        StringBuilder result = new StringBuilder();
        for (String part : readable.split("\\s+")) {
            if (part.isBlank()) continue;
            if (result.length() > 0) result.append(' ');
            result.append(part.substring(0, 1).toUpperCase(Locale.ROOT));
            if (part.length() > 1) result.append(part.substring(1));
        }
        return result.toString();
    }

    private void captureRoundsFromDialog(PlayerCustomClickEvent event, DuelSetup setup) {
        if (event.getDialogResponseView() == null) return;
        Float selected = event.getDialogResponseView().getFloat("duel_rounds");
        if (selected != null) setup.roundsToWin = clampRounds(Math.round(selected));
    }

    private DuelSetup setupFor(Player requester, String tokenText) {
        UUID token = parseUuid(tokenText);
        if (token == null) return null;
        DuelSetup setup = setupsByRequester.get(requester.getUniqueId());
        return setup != null && setup.token.equals(token) ? setup : null;
    }

    private int clampRounds(int rounds) {
        return Math.max(MIN_ROUNDS_TO_WIN, Math.min(MAX_ROUNDS_TO_WIN, rounds));
    }

    private UUID parseUuid(String value) {
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException | NullPointerException exception) { return null; }
    }

    private boolean sendRequest(Player requester, UUID targetId, String kitId, int roundsToWin, String arenaId) {
        return sendRequest(requester, targetId, kitId, roundsToWin, arenaId, null, null, null);
    }

    private boolean sendRequest(Player requester, UUID targetId, String kitId, int roundsToWin, String arenaId,
                                KitData customKit, String customKitName, String customSourceKitId) {
        return sendRequest(requester, targetId, kitId, roundsToWin, arenaId,
                customKit, customKitName, customSourceKitId, null);
    }

    private boolean sendRequest(Player requester, UUID targetId, String kitId, int roundsToWin, String arenaId,
                                KitData customKit, String customKitName, String customSourceKitId,
                                CustomKitManager.CustomKitRules customKitRules) {
        Player target = Bukkit.getPlayer(targetId);
        if (target == null || !target.isOnline()) {
            Texts.send(requester, "That player is no longer online.");
            return false;
        }
        if (customKit == null && !plugin.getKitManager().exists(kitId)) {
            Texts.send(requester, "That kit no longer exists.");
            return false;
        }
        if (!checkDenyCooldown(requester, true) || !validateCanChallenge(requester, target, true)) return false;
        DuelRequest reciprocal = requestsByTarget.get(requester.getUniqueId());
        if (reciprocal != null && reciprocal.expiresAt() > System.currentTimeMillis()
                && reciprocal.requesterId().equals(targetId)) {
            Texts.send(requester, target.getName() + " has already challenged you. Accept or decline their existing request.");
            return false;
        }
        DuelRequest existing = requestsByTarget.get(targetId);
        if (existing != null) {
            if (existing.expiresAt() > System.currentTimeMillis()) {
                Texts.send(requester, target.getName() + " already has a pending duel request.");
                return false;
            }
            requestsByTarget.remove(targetId);
        }
        if (plugin.getPlayerPreferencesManager() != null
                && !plugin.getPlayerPreferencesManager().areDuelRequestsAllowed(targetId)) {
            Texts.send(requester, target.getName() + " has disabled duel requests.");
            return false;
        }
        String normalizedMap = arenaId == null || arenaId.isBlank() ? null : arenaId.toLowerCase(Locale.ROOT);
        if (normalizedMap != null) {
            List<ArenaData> eligibleMaps = customKit == null
                    ? plugin.getArenaManager().getDuelMapsForKit(kitId)
                    : plugin.getArenaManager().getDuelMapsForCustomKit(customSourceKitId,
                            customKitRules != null && customKitRules.isEnabled(KitRulesManager.Rule.BEDFIGHT));
            if (eligibleMaps.stream().noneMatch(map -> map.id().equalsIgnoreCase(normalizedMap))) {
                Texts.send(requester, "That map is no longer available for this kit. Choose another map.");
                return false;
            }
        }
        String requestKitId = customKit == null ? kitId.toLowerCase(Locale.ROOT) : customKit.id();
        String requestKitName = customKit == null ? plugin.getKitManager().getDisplayName(kitId) : customKitName;
        DuelRequest request = new DuelRequest(UUID.randomUUID(), requester.getUniqueId(), targetId,
                requestKitId, clampRounds(roundsToWin), normalizedMap,
                System.currentTimeMillis() + REQUEST_LIFETIME_MILLIS, customKit, requestKitName, customSourceKitId, customKitRules);
        requestsByTarget.put(targetId, request);
        Texts.send(requester, "Duel request sent to &b" + target.getName() + "&r for &b"
                + request.displayKitName() + "&r (First to &b" + request.roundsToWin()
                + "&r, Map: &b" + (normalizedMap == null ? "Random" : formatMapName(normalizedMap)) + "&r).");
        showIncomingRequestChat(target, requester, request);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (requestsByTarget.get(targetId) != request) return;
            requestsByTarget.remove(targetId);
            Player onlineRequester = Bukkit.getPlayer(request.requesterId());
            Player onlineTarget = Bukkit.getPlayer(request.targetId());
            if (onlineRequester != null) Texts.send(onlineRequester, "Your duel request to &b" + target.getName() + "&r expired.");
            if (onlineTarget != null) Texts.send(onlineTarget, "The duel request expired.");
        }, REQUEST_LIFETIME_TICKS);
        return true;
    }

    /** Handles the clickable chat commands /duel accept <token> and /duel deny <token>. */
    public boolean handleChatResponse(Player target, String action, String tokenText) {
        if (target == null || action == null || tokenText == null) return false;
        UUID token = parseUuid(tokenText);
        if (token == null) {
            Texts.send(target, "That duel request is invalid or expired.");
            return true;
        }
        DuelRequest request = requestsByTarget.get(target.getUniqueId());
        if (request == null || !request.token().equals(token)) {
            Texts.send(target, "That duel request is no longer available.");
            return true;
        }
        if (action.equalsIgnoreCase("accept")) {
            acceptRequest(target, request.token(), request.requesterId(), request.kitId());
        } else if (action.equalsIgnoreCase("deny")) {
            denyRequest(target, request.token(), request.requesterId(), request.kitId());
        } else {
            Texts.send(target, "Usage: /duel <accept|deny> <request-id>");
        }
        return true;
    }

    /** Cancels pending requests addressed to a player who disabled duel requests. */
    public void cancelRequestsTargeting(UUID targetId) {
        DuelRequest request = requestsByTarget.remove(targetId);
        if (request == null) return;
        Player requester = Bukkit.getPlayer(request.requesterId());
        Player target = Bukkit.getPlayer(targetId);
        if (requester != null && requester.isOnline()) {
            Texts.send(requester, "Your duel request was cancelled because the target disabled duel requests.");
        }
        if (target != null && target.isOnline()) Texts.send(target, "Pending duel request cancelled.");
    }

    private void showIncomingRequestChat(Player target, Player requester, DuelRequest request) {
        Component header = Component.text(requester.getName() + " challenged you to a duel", NamedTextColor.GOLD)
                .append(Component.text(" (" + request.displayKitName() + ")", NamedTextColor.AQUA));
        Component details = Component.text("First to " + request.roundsToWin() + "  ·  Map: "
                + (request.arenaId() == null ? "Random" : formatMapName(request.arenaId())), NamedTextColor.GRAY);
        Component accept = Component.text("  [ACCEPT]", NamedTextColor.GREEN)
                .clickEvent(ClickEvent.runCommand("/duel accept " + request.token()))
                .hoverEvent(HoverEvent.showText(Component.text("Accept this duel request", NamedTextColor.GREEN)));
        Component deny = Component.text("  [DENY]", NamedTextColor.RED)
                .clickEvent(ClickEvent.runCommand("/duel deny " + request.token()))
                .hoverEvent(HoverEvent.showText(Component.text("Decline this duel request", NamedTextColor.RED)));
        target.sendMessage(header.append(accept).append(deny));
        target.sendMessage(details);
        target.sendMessage(Component.text("Click ACCEPT or DENY. This request expires in 60 seconds.", NamedTextColor.GRAY));
    }

    private void acceptRequest(Player target, UUID expectedToken, UUID expectedRequester, String expectedKit) {
        DuelRequest request = requestsByTarget.get(target.getUniqueId());
        if (!matches(request, expectedToken, expectedRequester, target.getUniqueId(), expectedKit)) {
            Texts.send(target, "That duel request has expired or is no longer available.");
            return;
        }
        requestsByTarget.remove(target.getUniqueId());
        if (request.expiresAt() <= System.currentTimeMillis()) {
            notifyExpired(request);
            return;
        }
        Player requester = Bukkit.getPlayer(request.requesterId());
        if (requester == null || !requester.isOnline()) {
            Texts.send(target, "The challenger is no longer online.");
            return;
        }
        if (plugin.getPlayerPreferencesManager() != null
                && !plugin.getPlayerPreferencesManager().areDuelRequestsAllowed(target.getUniqueId())) {
            Texts.send(target, "You have disabled duel requests. Enable them in Settings first.");
            Texts.send(requester, target.getName() + " has disabled duel requests.");
            return;
        }
        if (!validateCanChallenge(requester, target, false)) {
            Texts.send(target, "This duel can no longer start because one of the players is busy.");
            Texts.send(requester, "This duel could not start because one of the players is busy.");
            return;
        }
        boolean started = request.customKit() == null
                ? plugin.getQueueManager().startDuel(requester, target, request.kitId(), request.roundsToWin(), request.arenaId())
                : plugin.getQueueManager().startCustomKitDuel(requester, target, request.customKit(), request.displayKitName(),
                        request.customSourceKitId(), request.roundsToWin(), request.arenaId(), request.customKitRules());
        if (started) {
            Texts.send(target, "You accepted " + requester.getName() + "'s duel request.");
            Texts.send(requester, "&b" + target.getName() + "&r accepted your duel request.");
        }
    }

    private void denyRequest(Player target, UUID expectedToken, UUID expectedRequester, String expectedKit) {
        DuelRequest request = requestsByTarget.get(target.getUniqueId());
        if (!matches(request, expectedToken, expectedRequester, target.getUniqueId(), expectedKit)) {
            Texts.send(target, "That duel request has expired or is no longer available.");
            return;
        }
        requestsByTarget.remove(target.getUniqueId());
        if (request.expiresAt() <= System.currentTimeMillis()) {
            notifyExpired(request);
            return;
        }
        long cooldownUntil = System.currentTimeMillis() + DENY_COOLDOWN_MILLIS;
        denyCooldownUntil.put(request.requesterId(), cooldownUntil);
        setupsByRequester.remove(request.requesterId());
        Player requester = Bukkit.getPlayer(request.requesterId());
        Texts.send(target, "You declined the duel request.");
        if (requester != null && requester.isOnline()) {
            Texts.send(requester, "&b" + target.getName() + "&r declined your duel request. You can send another duel request in &c30 seconds&r.");
        }
    }

    private boolean checkDenyCooldown(Player requester, boolean report) {
        Long until = denyCooldownUntil.get(requester.getUniqueId());
        if (until == null) return true;
        long remainingMillis = until - System.currentTimeMillis();
        if (remainingMillis <= 0L) {
            denyCooldownUntil.remove(requester.getUniqueId());
            return true;
        }
        if (report) {
            long remainingSeconds = Math.max(1L, (remainingMillis + 999L) / 1000L);
            Texts.send(requester, "You must wait &c" + remainingSeconds + " seconds&r before sending another duel request.");
        }
        return false;
    }

    private boolean matches(DuelRequest request, UUID token, UUID requester, UUID target, String kitId) {
        return request != null && request.token().equals(token) && request.requesterId().equals(requester)
                && request.targetId().equals(target) && request.kitId().equalsIgnoreCase(kitId);
    }

    private void notifyExpired(DuelRequest request) {
        Player requester = Bukkit.getPlayer(request.requesterId());
        Player target = Bukkit.getPlayer(request.targetId());
        if (requester != null) Texts.send(requester, "Your duel request expired.");
        if (target != null) Texts.send(target, "The duel request expired.");
    }

    private boolean validateCanChallenge(Player requester, Player target, boolean report) {
        if (requester.getUniqueId().equals(target.getUniqueId())) {
            if (report) Texts.send(requester, "You cannot duel yourself.");
            return false;
        }
        if (report && plugin.getPlayerPreferencesManager() != null
                && !plugin.getPlayerPreferencesManager().areDuelRequestsAllowed(target.getUniqueId())) {
            Texts.send(requester, target.getName() + " has disabled duel requests.");
            return false;
        }
        if (plugin.getQueueManager().isInMatch(requester.getUniqueId())
                || plugin.getQueueManager().isInMatch(target.getUniqueId())) {
            if (report) Texts.send(requester, "Both players must be out of a match to duel.");
            return false;
        }
        if (plugin.getPartyManager().getParty(requester.getUniqueId()) != null
                || plugin.getPartyManager().getParty(target.getUniqueId()) != null) {
            if (report) Texts.send(requester, "Both players must leave their parties before dueling.");
            return false;
        }
        return true;
    }

    public void handleQuit(UUID uuid) {
        setupsByRequester.remove(uuid);
        DuelRequest targeted = requestsByTarget.remove(uuid);
        if (targeted != null) {
            Player requester = Bukkit.getPlayer(targeted.requesterId());
            if (requester != null && requester.isOnline()) Texts.send(requester, "Your duel request was cancelled because the target disconnected.");
        }
        for (Map.Entry<UUID, DuelRequest> entry : new ArrayList<>(requestsByTarget.entrySet())) {
            DuelRequest request = entry.getValue();
            if (!request.requesterId().equals(uuid)) continue;
            requestsByTarget.remove(entry.getKey());
            Player target = Bukkit.getPlayer(request.targetId());
            if (target != null && target.isOnline()) Texts.send(target, "The duel request was cancelled because the challenger disconnected.");
        }
        // Denial cooldowns intentionally survive disconnects for their remaining 30-second lifetime.
    }

    private void showNoticeDialog(Player player, Component title, List<DialogBody> body, String closeLabel) {
        ActionButton close = ActionButton.builder(Component.text(closeLabel, NamedTextColor.GRAY)).build();
        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(title).body(body).canCloseWithEscape(true).pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE).build())
                .type(DialogType.notice(close)));
        player.showDialog(dialog);
    }

    private ClickEvent custom(String action) {
        return ClickEvent.custom(Key.key("vprac", action), EMPTY_TAG);
    }

    private static final class DuelSetup {
        private final UUID token;
        private final UUID targetId;
        private final String kitId;
        private final KitData customKit;
        private final String customKitName;
        private final String customSourceKitId;
        private final CustomKitManager.CustomKitRules customKitRules;
        private int roundsToWin = 1;
        /** Null means Random. */
        private String arenaId;

        private DuelSetup(UUID token, UUID targetId, String kitId) {
            this(token, targetId, kitId, null, null, null, null);
        }

        private DuelSetup(UUID token, UUID targetId, String kitId, KitData customKit,
                          String customKitName, String customSourceKitId,
                          CustomKitManager.CustomKitRules customKitRules) {
            this.token = token;
            this.targetId = targetId;
            this.kitId = kitId;
            this.customKit = customKit == null ? null : new KitData(customKit.id(), customKit.contents(), customKit.armor(), customKit.offhand(), customKit.icon());
            this.customKitName = customKitName;
            this.customSourceKitId = customSourceKitId;
            this.customKitRules = customKitRules;
        }
    }

    private static final class DuelRequest {
        private final UUID token;
        private final UUID requesterId;
        private final UUID targetId;
        private final String kitId;
        private final int roundsToWin;
        private final String arenaId;
        private final long expiresAt;
        private final KitData customKit;
        private final String displayKitName;
        private final String customSourceKitId;
        private final CustomKitManager.CustomKitRules customKitRules;

        private DuelRequest(UUID token, UUID requesterId, UUID targetId, String kitId,
                            int roundsToWin, String arenaId, long expiresAt, KitData customKit,
                            String displayKitName, String customSourceKitId,
                            CustomKitManager.CustomKitRules customKitRules) {
            this.token = token;
            this.requesterId = requesterId;
            this.targetId = targetId;
            this.kitId = kitId;
            this.roundsToWin = roundsToWin;
            this.arenaId = arenaId;
            this.expiresAt = expiresAt;
            this.customKit = customKit == null ? null : new KitData(customKit.id(), customKit.contents(), customKit.armor(), customKit.offhand(), customKit.icon());
            this.displayKitName = displayKitName;
            this.customSourceKitId = customSourceKitId;
            this.customKitRules = customKitRules;
        }
        private UUID token() { return token; }
        private UUID requesterId() { return requesterId; }
        private UUID targetId() { return targetId; }
        private String kitId() { return kitId; }
        private int roundsToWin() { return roundsToWin; }
        private String arenaId() { return arenaId; }
        private long expiresAt() { return expiresAt; }
        private KitData customKit() { return customKit == null ? null : new KitData(customKit.id(), customKit.contents(), customKit.armor(), customKit.offhand(), customKit.icon()); }
        private String displayKitName() { return displayKitName; }
        private String customSourceKitId() { return customSourceKitId; }
        private CustomKitManager.CustomKitRules customKitRules() { return customKitRules; }
    }

}