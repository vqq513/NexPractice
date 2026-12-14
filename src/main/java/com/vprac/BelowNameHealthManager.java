package com.vprac;

import com.vprac.kit.KitRulesManager;
import com.vprac.queue.Match;
import com.vprac.queue.PartyMatch;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.RenderType;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Maintains per-viewer BELOW_NAME health text for fights whose kit enables Show Hearts. */
public final class BelowNameHealthManager {
    private static final String OBJECTIVE_NAME = "nexpract_health";
    private static final Component EMPTY_DISPLAY_NAME = Component.empty();

    private final VpracPlugin plugin;
    private final Map<UUID, BoardState> boards = new HashMap<>();
    private BukkitTask updateTask;

    public BelowNameHealthManager(VpracPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (updateTask != null) updateTask.cancel();
        // Health can change frequently; refresh every two ticks without tying this to the sidebar interval.
        updateTask = Bukkit.getScheduler().runTaskTimer(plugin, this::update, 1L, 2L);
    }

    private void update() {
        Set<UUID> onlineIds = new HashSet<>();
        for (Player viewer : new ArrayList<>(Bukkit.getOnlinePlayers())) {
            UUID viewerId = viewer.getUniqueId();
            onlineIds.add(viewerId);
            Map<String, Component> visible = visibleHealthFor(viewer);
            if (visible.isEmpty()) {
                deactivate(viewer);
            } else {
                updateBoard(viewer, visible);
            }
        }
        // Clean up scoreboards retained for players who disconnected during a match.
        for (UUID staleId : new ArrayList<>(boards.keySet())) {
            if (onlineIds.contains(staleId)) continue;
            BoardState stale = boards.remove(staleId);
            if (stale != null) unregisterHealthObjective(stale);
        }
    }

    /** Only expose health for players in the viewer's own active fight. */
    private Map<String, Component> visibleHealthFor(Player viewer) {
        Map<String, Component> visible = new LinkedHashMap<>();
        UUID viewerId = viewer.getUniqueId();
        Match solo = plugin.getQueueManager() == null ? null : plugin.getQueueManager().getMatch(viewerId);
        if (solo != null) {
            if (!solo.onArena() || solo.finishing() || solo.countdown()
                    || !plugin.kitRuleEnabled(viewerId, solo.kitId(), KitRulesManager.Rule.SHOW_HEARTS)) {
                return visible;
            }
            Player first = Bukkit.getPlayer(solo.first());
            Player second = Bukkit.getPlayer(solo.second());
            if (first != null && first.isOnline()) addPlayerHealth(visible, first);
            if (second != null && second.isOnline()) addPlayerHealth(visible, second);
            return visible;
        }

        PartyMatch party = plugin.getPartyMatchManager() == null
                ? null : plugin.getPartyMatchManager().getActiveMatch(viewerId);
        if (party == null || !party.onArena() || party.finishing() || party.countdown()
                || !plugin.kitRuleEnabled(viewerId, party.kitId(), KitRulesManager.Rule.SHOW_HEARTS)) {
            return visible;
        }
        for (UUID memberId : party.members()) {
            if (!party.isAlive(memberId) || party.isReturned(memberId)) continue;
            Player member = Bukkit.getPlayer(memberId);
            if (member != null && member.isOnline()) addPlayerHealth(visible, member);
        }
        return visible;
    }

    private void addPlayerHealth(Map<String, Component> current, Player player) {
        double hearts = Math.max(0.0, player.getHealth()) / 2.0;
        String value = String.format(Locale.US, "%.1f", hearts);
        // Vanilla BELOW_NAME score background is client-rendered; Paper exposes no server-side
        // API to set its transparency. Keep the health text free of custom background styling.
        Component indicator = Component.text("❤ ", NamedTextColor.RED)
                .append(Component.text(value, NamedTextColor.RED));
        current.put(player.getName(), indicator);
    }

    private void updateBoard(Player viewer, Map<String, Component> current) {
        UUID viewerId = viewer.getUniqueId();
        BoardState state = boards.get(viewerId);
        if (state == null || viewer.getScoreboard() != state.privateScoreboard
                || state.objective == null || state.objective.getScoreboard() == null) {
            if (state != null) deactivate(viewer);
            state = createBoardState(viewer);
            if (state == null) return;
            boards.put(viewerId, state);
            viewer.setScoreboard(state.privateScoreboard);
        }

        if (state.objective.getDisplaySlot() != DisplaySlot.BELOW_NAME) {
            state.objective.setDisplaySlot(DisplaySlot.BELOW_NAME);
        }
        for (String oldEntry : new HashSet<>(state.entries)) {
            if (current.containsKey(oldEntry)) continue;
            state.objective.getScore(oldEntry).resetScore();
            state.entries.remove(oldEntry);
        }
        for (Map.Entry<String, Component> entry : current.entrySet()) {
            Score score = state.objective.getScore(entry.getKey());
            score.setScore(0);
            score.numberFormat(NumberFormat.fixed(entry.getValue()));
            state.entries.add(entry.getKey());
        }
    }

    private BoardState createBoardState(Player viewer) {
        ScoreboardManager manager = Bukkit.getScoreboardManager();
        if (manager == null) return null;
        Scoreboard original = viewer.getScoreboard();
        Scoreboard isolated = manager.getNewScoreboard();
        copyTeams(original, isolated);
        copyObjectives(original, isolated);

        try {
            Objective health = isolated.registerNewObjective(
                    OBJECTIVE_NAME, Criteria.DUMMY, EMPTY_DISPLAY_NAME, RenderType.INTEGER);
            return new BoardState(original, isolated, health);
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().warning("Could not create the Show Hearts below-name objective for "
                    + viewer.getName() + ": " + exception.getMessage());
            return null;
        }
    }

    /** Copy existing scoreboard metadata so enabling per-viewer health does not discard team tags. */
    private void copyTeams(Scoreboard source, Scoreboard target) {
        for (Team original : source.getTeams()) {
            try {
                Team copy = target.registerNewTeam(original.getName());
                copy.displayName(original.displayName());
                copy.prefix(original.prefix());
                copy.suffix(original.suffix());
                copy.setAllowFriendlyFire(original.allowFriendlyFire());
                copy.setCanSeeFriendlyInvisibles(original.canSeeFriendlyInvisibles());
                if (original.hasColor()) copy.setColor(original.getColor());
                for (Team.Option option : Team.Option.values()) {
                    copy.setOption(option, original.getOption(option));
                }
                copy.addEntries(original.getEntries());
            } catch (IllegalArgumentException | IllegalStateException exception) {
                plugin.getLogger().fine("Could not copy scoreboard team '" + original.getName() + "': "
                        + exception.getMessage());
            }
        }
    }

    /** Copy all existing objectives except BELOW_NAME, which is reserved for this kit's health display. */
    private void copyObjectives(Scoreboard source, Scoreboard target) {
        for (Objective original : source.getObjectives()) {
            if (OBJECTIVE_NAME.equals(original.getName()) || original.getDisplaySlot() == DisplaySlot.BELOW_NAME) continue;
            try {
                Objective copy = target.registerNewObjective(original.getName(), original.getTrackedCriteria(),
                        original.displayName(), original.getRenderType());
                copy.numberFormat(original.numberFormat());
                copy.setAutoUpdateDisplay(original.willAutoUpdateDisplay());
                if (original.getDisplaySlot() != null) copy.setDisplaySlot(original.getDisplaySlot());
                // Statistics and other server-tracked criteria may be read-only. Their
                // values are tracked by the new objective itself; only clone explicit scores
                // when the original objective allows plugin modification.
                if (original.isModifiable()) {
                    boolean triggerObjective = Criteria.TRIGGER.equals(original.getTrackedCriteria());
                    for (String entry : source.getEntries()) {
                        Score originalScore = original.getScore(entry);
                        if (!originalScore.isScoreSet()) continue;
                        Score copiedScore = copy.getScore(entry);
                        copiedScore.setScore(originalScore.getScore());
                        copiedScore.numberFormat(originalScore.numberFormat());
                        copiedScore.customName(originalScore.customName());
                        if (triggerObjective) copiedScore.setTriggerable(originalScore.isTriggerable());
                    }
                }
            } catch (IllegalArgumentException | IllegalStateException exception) {
                plugin.getLogger().fine("Could not copy scoreboard objective '" + original.getName() + "': "
                        + exception.getMessage());
            }
        }
    }

    private void deactivate(Player viewer) {
        BoardState state = boards.remove(viewer.getUniqueId());
        if (state == null) return;
        unregisterHealthObjective(state);
        if (viewer.isOnline() && viewer.getScoreboard() == state.privateScoreboard) {
            viewer.setScoreboard(state.originalScoreboard);
        }
    }

    private void unregisterHealthObjective(BoardState state) {
        for (String entry : state.entries) state.objective.getScore(entry).resetScore();
        state.entries.clear();
        if (state.objective.getScoreboard() != null) {
            state.objective.setDisplaySlot(null);
            state.objective.unregister();
        }
    }

    public void shutdown() {
        if (updateTask != null) {
            updateTask.cancel();
            updateTask = null;
        }
        for (UUID viewerId : new ArrayList<>(boards.keySet())) {
            Player viewer = Bukkit.getPlayer(viewerId);
            if (viewer != null && viewer.isOnline()) deactivate(viewer);
            else {
                BoardState stale = boards.remove(viewerId);
                if (stale != null) unregisterHealthObjective(stale);
            }
        }
        boards.clear();
    }

    private static final class BoardState {
        private final Scoreboard originalScoreboard;
        private final Scoreboard privateScoreboard;
        private final Objective objective;
        private final Set<String> entries = new HashSet<>();

        private BoardState(Scoreboard originalScoreboard, Scoreboard privateScoreboard, Objective objective) {
            this.originalScoreboard = originalScoreboard;
            this.privateScoreboard = privateScoreboard;
            this.objective = objective;
        }
    }
}