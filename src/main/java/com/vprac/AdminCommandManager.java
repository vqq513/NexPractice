package com.vprac;

import com.vprac.arena.ArenaData;
import com.vprac.util.Texts;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Central command tree for all NexPractice administrative operations. */
public final class AdminCommandManager implements TabCompleter {
    private static final String PERMISSION = "nxprac.admin";
    private static final List<String> CATEGORIES = List.of(
            "kits", "arenas", "lobby", "coins", "items", "holograms", "scoreboard", "tournament", "reload", "help");

    private final VpracPlugin plugin;

    public AdminCommandManager(VpracPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean handleCommand(CommandSender sender, String[] args) {
        if (args.length == 0) {
            Texts.send(sender, "&bNexPractice &7- &fUse &b/nx admin help &ffor administrative commands.");
            return true;
        }
        if (!args[0].equalsIgnoreCase("admin")) {
            Texts.send(sender, "&cUnknown NexPractice command. Use /nx admin help.");
            return true;
        }
        if (!sender.hasPermission(PERMISSION)) {
            Texts.send(sender, "&cYou do not have permission. Required: &enxprac.admin");
            return true;
        }
        if (args.length == 1 || args[1].equalsIgnoreCase("help")) {
            sendHelp(sender, args.length >= 3 ? args[2] : null);
            return true;
        }

        String category = args[1].toLowerCase(Locale.ROOT);
        String[] categoryArgs = Arrays.copyOfRange(args, 2, args.length);
        return switch (category) {
            case "kits" -> handleKits(sender, categoryArgs);
            case "arenas" -> handleArenas(sender, categoryArgs);
            case "lobby" -> handleLobby(sender, categoryArgs);
            case "coins" -> handleCoins(sender, categoryArgs);
            case "items" -> handleItems(sender, categoryArgs);
            case "holograms" -> handleHolograms(sender, categoryArgs);
            case "scoreboard" -> handleScoreboard(sender, categoryArgs);
            case "tournament" -> handleTournament(sender, categoryArgs);
            case "reload" -> {
                if (categoryArgs.length != 0) yield usage(sender, "&c/nx admin reload");
                yield plugin.handleAdminReload(sender);
            }
            default -> {
                Texts.send(sender, "&cUnknown admin category. Use /nx admin help.");
                yield true;
            }
        };
    }

    private boolean handleKits(CommandSender sender, String[] args) {
        if (args.length == 0) return usage(sender, "&c/nx admin kits <create-mode|leave-create-mod|add|settings|rename|icon>");
        String action = args[0].toLowerCase(Locale.ROOT);
        String[] remaining = Arrays.copyOfRange(args, 1, args.length);
        return switch (action) {
            case "create-mode" -> {
                if (remaining.length != 0) yield usage(sender, "&c/nx admin kits create-mode");
                yield plugin.handleKitAddingMode(sender, remaining);
            }
            case "leave-create-mod", "leave-create-mode" -> {
                if (remaining.length != 0) yield usage(sender, "&c/nx admin kits leave-create-mod");
                yield plugin.handleLeaveKitCreationMode(sender);
            }
            case "add" -> plugin.handleAddKit(sender, remaining);
            case "settings" -> plugin.handleKitSettingsCommand(sender, remaining);
            case "rename" -> plugin.handleRenameKit(sender, remaining);
            case "icon", "set-icon" -> plugin.handleSetKitIcon(sender, remaining);
            default -> usage(sender, "&c/nx admin kits <create-mode|leave-create-mod|add <name> <icon>|settings [kit]|rename <kit> <new display name>|icon <kit> <material>>");
        };
    }

    private boolean handleArenas(CommandSender sender, String[] args) {
        if (args.length == 0) return usage(sender, "&c/nx admin arenas <create|list|menu|enable|disable|setspawn|partyffa|border|bedfight>");
        String action = args[0].toLowerCase(Locale.ROOT);
        String[] remaining = Arrays.copyOfRange(args, 1, args.length);
        return switch (action) {
            case "menu" -> {
                if (remaining.length != 0) yield usage(sender, "&c/nx admin arenas menu");
                yield plugin.getArenaMenuManager().handleCommand(sender, new String[0]);
            }
            case "border" -> plugin.handleSetArenaBorderCommand(sender, remaining);
            case "bedfight" -> handleBedfight(sender, remaining);
            case "create", "list", "enable", "disable", "setspawn", "partyffa" ->
                    plugin.handleArenaCommand(sender, remainingWithAction(action, remaining));
            default -> usage(sender, "&c/nx admin arenas <create|list|menu|enable|disable|setspawn|partyffa|border|bedfight>");
        };
    }

    private boolean handleBedfight(CommandSender sender, String[] args) {
        if (args.length == 0) {
            return usage(sender, "&c/nx admin arenas bedfight <enable|disable|setup|setvoid|radius> <arena|radius>");
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        String[] remaining = Arrays.copyOfRange(args, 1, args.length);
        return switch (action) {
            case "enable" -> plugin.handleArenaCommand(sender, remainingWithAction("enablebedfight", remaining));
            case "disable" -> plugin.handleArenaCommand(sender, remainingWithAction("disable", prepend("bedfight", remaining)));
            case "setup" -> plugin.handleArenaCommand(sender, remainingWithAction("bedsetup", remaining));
            case "setvoid" -> plugin.handleArenaCommand(sender, remainingWithAction("bedsetvoid", remaining));
            case "radius" -> plugin.handleArenaCommand(sender, remainingWithAction("bedbreakradius", remaining));
            default -> usage(sender, "&c/nx admin arenas bedfight <enable|disable|setup|setvoid|radius> <arena|radius>");
        };
    }

    private boolean handleLobby(CommandSender sender, String[] args) {
        if (args.length != 1 || !args[0].equalsIgnoreCase("set")) {
            return usage(sender, "&c/nx admin lobby set");
        }
        return plugin.handleSetLobbyCommand(sender);
    }

    private boolean handleCoins(CommandSender sender, String[] args) {
        if (args.length == 0 || !args[0].equalsIgnoreCase("add")) {
            return usage(sender, "&c/nx admin coins add <player> <amount>");
        }
        return plugin.handleVAddCoins(sender, Arrays.copyOfRange(args, 1, args.length));
    }

    private boolean handleItems(CommandSender sender, String[] args) {
        if (args.length == 0 || !args[0].equalsIgnoreCase("give")) {
            return usage(sender, "&c/nx admin items give <player> <fireball|goldenhead> <amount>");
        }
        return plugin.handleVGive(sender, Arrays.copyOfRange(args, 1, args.length));
    }

    private boolean handleHolograms(CommandSender sender, String[] args) {
        if (args.length == 0) {
            return usage(sender, "&c/nx admin holograms <create leaderboard|list|delete|reload>");
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        if (action.equals("create")) {
            if (args.length != 3 || !(args[1].equalsIgnoreCase("leaderboard") || args[1].equalsIgnoreCase("leaderboards"))) {
                return usage(sender, "&c/nx admin holograms create leaderboard <wins|kills|kdr|rank>");
            }
            return plugin.handleHologramCommand(sender, new String[]{"create", "leaderboards", args[2]});
        }
        if (action.equals("delete")) {
            if (args.length == 2) {
                return plugin.handleHologramCommand(sender, new String[]{"delete", "leaderboards", args[1]});
            }
            if (args.length == 3 && (args[1].equalsIgnoreCase("leaderboard") || args[1].equalsIgnoreCase("leaderboards"))) {
                return plugin.handleHologramCommand(sender, new String[]{"delete", "leaderboards", args[2]});
            }
            return usage(sender, "&c/nx admin holograms delete <id>");
        }
        if ((action.equals("list") || action.equals("reload") || action.equals("help")) && args.length == 1) {
            return plugin.handleHologramCommand(sender, args);
        }
        return usage(sender, "&c/nx admin holograms <create leaderboard <wins|kills|kdr|rank>|list|delete <id>|reload|help>");
    }

    private boolean handleScoreboard(CommandSender sender, String[] args) {
        return plugin.handleScoreboardCommand(sender, args);
    }

    private boolean handleTournament(CommandSender sender, String[] args) {
        if (args.length != 1 || !args[0].equalsIgnoreCase("cancel")) {
            return usage(sender, "&c/nx admin tournament cancel");
        }
        return plugin.getTournamentManager().handleAdminCancel(sender);
    }

    private void sendHelp(CommandSender sender, String category) {
        if (category == null || category.isBlank()) {
            Texts.send(sender, "&b&lNexPractice Admin Commands");
            Texts.send(sender, "&eKits: &f/nx admin kits <create-mode|leave-create-mod|add|settings|rename|icon>");
            Texts.send(sender, "&eArenas: &f/nx admin arenas <create|list|menu|enable|disable|setspawn|partyffa|border|bedfight>");
            Texts.send(sender, "&eLobby: &f/nx admin lobby set");
            Texts.send(sender, "&eEconomy: &f/nx admin coins add <player> <amount>");
            Texts.send(sender, "&eItems: &f/nx admin items give <player> <fireball|goldenhead> <amount>");
            Texts.send(sender, "&eHolograms: &f/nx admin holograms <create|list|delete|reload>");
            Texts.send(sender, "&eScoreboard: &f/nx admin scoreboard reload");
            Texts.send(sender, "&eReload: &f/nx admin reload");
            Texts.send(sender, "&eTournament: &f/nx admin tournament cancel");
            Texts.send(sender, "&7Use /nx admin help <category> for category details.");
            return;
        }
        switch (category.toLowerCase(Locale.ROOT)) {
            case "kits" -> {
                Texts.send(sender, "&b&lAdmin Kits");
                Texts.send(sender, "&f/nx admin kits create-mode &7- Enter kit creation mode.");
                Texts.send(sender, "&f/nx admin kits leave-create-mod &7- Exit and restore your previous inventory/state.");
                Texts.send(sender, "&f/nx admin kits add <name> <icon> &7- Save the kit being created.");
                Texts.send(sender, "&f/nx admin kits settings [kit] &7- Open kit rule settings.");
                Texts.send(sender, "&f/nx admin kits rename <kit> <new display name> &7- Rename a kit without changing its stable ID.");
                Texts.send(sender, "&f/nx admin kits icon <kit> <material> &7- Change the kit's menu/queue icon.");
            }
            case "arenas" -> {
                Texts.send(sender, "&b&lAdmin Arenas");
                Texts.send(sender, "&f/nx admin arenas create <name> &7- Create an arena template.");
                Texts.send(sender, "&f/nx admin arenas list &7- List arenas.");
                Texts.send(sender, "&f/nx admin arenas menu &7- Open the Arena Manager.");
                Texts.send(sender, "&f/nx admin arenas enable|disable <name> &7- Toggle an arena.");
                Texts.send(sender, "&f/nx admin arenas setspawn <name> <1|2> &7- Set an arena spawn.");
                Texts.send(sender, "&f/nx admin arenas partyffa <name> &7- Enable Party FFA eligibility.");
                Texts.send(sender, "&f/nx admin arenas border start [arena] | done &7- Select and snapshot the arena region.");
                Texts.send(sender, "&f/nx admin arenas bedfight enable|disable|setup|setvoid <arena>");
                Texts.send(sender, "&f/nx admin arenas bedfight radius <0-32> &7- Set the global bed break radius.");
            }
            case "lobby" -> Texts.send(sender, "&f/nx admin lobby set &7- Set the lobby spawn at your location.");
            case "coins" -> Texts.send(sender, "&f/nx admin coins add <player> <amount> &7- Add coins to a player.");
            case "items" -> Texts.send(sender, "&f/nx admin items give <player> <fireball|goldenhead> <amount> &7- Give special items.");
            case "holograms" -> {
                Texts.send(sender, "&b&lAdmin Holograms");
                Texts.send(sender, "&f/nx admin holograms create leaderboard <wins|kills|kdr|rank>");
                Texts.send(sender, "&f/nx admin holograms list");
                Texts.send(sender, "&f/nx admin holograms delete <id>");
                Texts.send(sender, "&f/nx admin holograms reload");
            }
            case "scoreboard" -> Texts.send(sender, "&f/nx admin scoreboard reload &7- Reload scoreboard and related menu configuration.");
            case "reload" -> Texts.send(sender, "&f/nx admin reload &7- Reload NexPractice config, kits, kit rules, scoreboards and cosmetics.");
            case "tournament" -> Texts.send(sender, "&f/nx admin tournament cancel &7- Cancel a tournament during registration.");
            default -> Texts.send(sender, "&cUnknown help category. Use /nx admin help.");
        }
    }

    private boolean usage(CommandSender sender, String message) {
        Texts.send(sender, message);
        return true;
    }

    private static String[] prepend(String first, String[] rest) {
        String[] result = new String[rest.length + 1];
        result[0] = first;
        System.arraycopy(rest, 0, result, 1, rest.length);
        return result;
    }

    private static String[] remainingWithAction(String action, String[] remaining) {
        return prepend(action, remaining);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 0) return Collections.emptyList();
        if (args.length == 1) return filter(List.of("admin"), args[0]);
        if (!args[0].equalsIgnoreCase("admin") || !sender.hasPermission(PERMISSION)) return Collections.emptyList();
        if (args.length == 2) return filter(new ArrayList<>(CATEGORIES), args[1]);
        String category = args[1].toLowerCase(Locale.ROOT);
        if (category.equals("help")) return args.length == 3 ? filter(CATEGORIES, args[2]) : Collections.emptyList();

        if (category.equals("kits")) {
            if (args.length == 3) return filter(List.of("create-mode", "leave-create-mod", "add", "settings", "rename", "icon"), args[2]);
            String action = args[2].toLowerCase(Locale.ROOT);
            if (List.of("settings", "rename", "icon", "set-icon").contains(action) && args.length == 4) return filter(plugin.getKitManager().getKitIds(), args[3]);
            if ((action.equals("add") && args.length == 5) || ((action.equals("icon") || action.equals("set-icon")) && args.length == 5)) return materialSuggestions(args[4]);
            return Collections.emptyList();
        }

        if (category.equals("arenas")) {
            if (args.length == 3) return filter(List.of("create", "list", "menu", "enable", "disable", "setspawn", "partyffa", "border", "bedfight"), args[2]);
            String action = args[2].toLowerCase(Locale.ROOT);
            if (action.equals("border") && args.length == 4) return filter(List.of("start", "done"), args[3]);
            if (action.equals("border") && args.length == 5 && args[3].equalsIgnoreCase("start")) return arenaSuggestions(args[4]);
            if (action.equals("bedfight") && args.length == 4) return filter(List.of("enable", "disable", "setup", "setvoid", "radius"), args[3]);
            if (action.equals("bedfight") && args.length == 5) {
                if (args[3].equalsIgnoreCase("radius")) return filter(List.of("0", "2", "4", "6", "8", "16", "32"), args[4]);
                return arenaSuggestions(args[4]);
            }
            if (args.length == 4 && List.of("enable", "disable", "setspawn", "partyffa").contains(action)) return arenaSuggestions(args[3]);
            if (action.equals("setspawn") && args.length == 5) return filter(List.of("1", "2"), args[4]);
            return Collections.emptyList();
        }

        if (category.equals("lobby") && args.length == 3) return filter(List.of("set"), args[2]);
        if (category.equals("coins")) {
            if (args.length == 3) return filter(List.of("add"), args[2]);
            if (args.length == 4) return onlinePlayerSuggestions(args[3]);
        }
        if (category.equals("items")) {
            if (args.length == 3) return filter(List.of("give"), args[2]);
            if (args.length == 4) return onlinePlayerSuggestions(args[3]);
            if (args.length == 5) return filter(List.of("fireball", "goldenhead"), args[4]);
            if (args.length == 6) return filter(List.of("1", "2", "4", "8", "16", "32", "64"), args[5]);
        }
        if (category.equals("holograms")) {
            if (args.length == 3) return filter(List.of("create", "list", "delete", "reload", "help"), args[2]);
            if (args.length == 4 && args[2].equalsIgnoreCase("create")) return filter(List.of("leaderboard"), args[3]);
            if (args.length == 5 && args[2].equalsIgnoreCase("create")) return filter(List.of("wins", "kills", "kdr", "rank"), args[4]);
        }
        if (category.equals("scoreboard") && args.length == 3) return filter(List.of("reload"), args[2]);
        if (category.equals("tournament") && args.length == 3) return filter(List.of("cancel"), args[2]);
        return Collections.emptyList();
    }

    private List<String> arenaSuggestions(String prefix) {
        if (plugin.getArenaManager() == null) return Collections.emptyList();
        return filter(plugin.getArenaManager().all().stream().map(ArenaData::id).collect(Collectors.toList()), prefix);
    }

    private static List<String> onlinePlayerSuggestions(String prefix) {
        return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()), prefix);
    }

    private static List<String> materialSuggestions(String prefix) {
        String normalized = prefix.toLowerCase(Locale.ROOT);
        return Arrays.stream(Material.values())
                .filter(material -> !material.isAir())
                .map(material -> "minecraft:" + material.name().toLowerCase(Locale.ROOT))
                .filter(value -> value.startsWith(normalized))
                .limit(80)
                .collect(Collectors.toList());
    }

    private static List<String> filter(Collection<String> values, String prefix) {
        if (prefix == null || prefix.isEmpty()) return new ArrayList<>(values);
        String normalized = prefix.toLowerCase(Locale.ROOT);
        return values.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(normalized)).collect(Collectors.toList());
    }
}