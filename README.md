# NexPractice

**NexPractice** is a PvP practice plugin for Paper and Purpur servers. Build your own competitive practice server with kit-based matchmaking, duels, parties, tournaments, custom kits, BedFight, individual kit ranks, cosmetics and much more.

Designed to give server owners control over their practice experience, with extensive configuration options and a fully integrated player interface.

## ⚔️ PvP & Matchmaking

- Kit-based queues with multiple simultaneous matchmaking queues
- 1v1 duels with configurable rounds, map selection and custom kits
- Party FFA and Party Split
- Custom kits available in duels and party matches
- Configurable match countdowns and a maximum 10-minute match timer
- Automatic draws when the match timer expires
- Automatic re-queue when an opponent disconnects before a queue match starts
- Spectator mode and detailed match reports
- Multiple physical arena instances for running fights simultaneously
- Matchmaking continues for available kits even when another kit has no free arena

## 🗺️ Kits & Arenas

- Create kits with custom names and icons
- Configure individual gameplay rules for every kit
- Customizable building, block breaking, hunger, regeneration, TNT and creeper mechanics
- Destroy Map setting for controlling map block destruction
- Multiple copies of the same arena with independent restoration
- Automatic arena restoration after matches
- Arena selection for custom kits
- Support for Sword, Mace, Crystal, BedFight and other PvP playstyles

## 🎒 Player Custom Kit Editor

Players can create and manage their own custom kits without modifying the server's original kits.

- 8 personal custom-kit slots
- Copy an existing server kit or start from scratch
- Complete inventory, armor and offhand editing
- Dedicated Tools & Weapons, Armor, Utility, Food, Blocks, Arrows, Potions and Miscellaneous catalogs
- Built-in enchantment editor supporting enchantments up to level 60
- Custom kit names and icons
- Custom gameplay flags and arena selection
- Permission-based premium slots with configurable rank labels
- Persistent custom kits saved separately for every player

Custom kits can be used in direct duels, Party FFA and Party Split. BedFight custom kits are supported in Party Split.

## 🛏️ BedFight

- Bed-based respawning
- Bed destruction and elimination mechanics
- Void elimination
- Custom fireball mechanics
- Configurable bed-defense block-breaking radius
- Dedicated BedFight arenas and team indicators
- Party Split BedFight support

## 👥 Parties & Tournaments

- Create parties and invite players
- Manage party members, leadership and invitations
- Toggle party chat
- Configurable party capacity
- Party FFA and Party Split
- Host 1v1 and 2v2 tournaments
- Single-elimination tournament brackets
- Teammate invitations and tournament rewards

## 🏆 Ranks, Statistics & Win Streaks

- Independent rank progression for every kit
- Unlock higher ranks by winning matches
- Iron, Bronze, Silver, Gold, Platinum, Diamond, Master and Grandmaster divisions
- Individual wins, losses, kills, deaths and KDR
- Current Win Streak and Best Win Streak for every kit
- Persistent statistics and streak records
- Top Win Streaks displayed in queue kit information
- Player leaderboards

Queue Win Streaks are tracked separately from duels and party matches.

## ✨ Cosmetics & Economy

- Coins and cosmetic unlocks
- Custom kill messages
- Kill effects
- Projectile trails
- Armor trims
- Configurable cosmetic prices and descriptions
- Special Golden Heads and Fireballs

## ⚙️ Other Features

- Native Minecraft Dialog interfaces (no client-side mods required)
- Customizable lobby, queue, match, party and BedFight scoreboards
- Player preferences and visibility settings
- Player health indicators during matches
- PlaceholderAPI support
- Configurable match timer and gameplay rules
- YAML, MySQL and MongoDB options for match statistics
- Optional FancyHolograms integration for leaderboard holograms
- Extensive configuration and administrative controls

## 🛠️ Admin Commands

All administrative commands are unified under `/nx admin` and use one permission: `nxprac.admin`.

The permission is granted to operators by default.

### Kits

- `/nx admin kits create-mode` — Enter kit creation mode.
- `/nx admin kits leave-create-mod` — Exit creation mode without saving and restore your previous inventory.
- `/nx admin kits add <name> <icon>` — Save a kit with a chosen icon.
- `/nx admin kits settings [kit]` — Configure kit gameplay rules.
- `/nx admin kits rename <kit> <new display name>` — Change a kit's display name.
- `/nx admin kits icon <kit> <material>` — Change a kit's icon.

### Arenas

- `/nx admin arenas create <name>` — Create an arena.
- `/nx admin arenas border start [arena]` — Start selecting an arena region.
- `/nx admin arenas border done` — Save the selected region and its snapshot.
- `/nx admin arenas menu` — Manage arena instances, names, restrictions and settings.
- `/nx admin arenas setspawn <name> <1|2>` — Set an arena spawn.
- `/nx admin arenas enable <name>` — Enable an arena.
- `/nx admin arenas disable <name>` — Disable an arena.
- `/nx admin arenas list` — List configured arenas.
- `/nx admin arenas partyffa <name>` — Enable Party FFA for an arena.

### BedFight

- `/nx admin arenas bedfight setup <arena>` — Configure the two beds.
- `/nx admin arenas bedfight setvoid <arena>` — Select the BedFight void region.
- `/nx admin arenas bedfight enable <arena>` — Enable BedFight for an arena.
- `/nx admin arenas bedfight disable <arena>` — Disable BedFight without disabling the arena.
- `/nx admin arenas bedfight radius <0-32>` — Configure the bed-defense block-breaking radius.

### Other Admin Tools

- `/nx admin lobby set` — Set the practice lobby spawn.
- `/nx admin coins add <player> <amount>` — Add coins to a player.
- `/nx admin items give <player> <fireball|goldenhead> <amount>` — Give special items.
- `/nx admin scoreboard reload` — Reload scoreboard and related configuration.
- `/nx admin reload` — Reload supported NexPractice configuration and settings.
- `/nx admin tournament cancel` — Cancel tournament registration.

### Holographic Leaderboards

Requires FancyHolograms.

- `/nx admin holograms create leaderboard <wins|kills|kdr|rank>` — Create a leaderboard hologram.
- `/nx admin holograms list` — List NexPractice holograms.
- `/nx admin holograms delete <id>` — Delete a leaderboard hologram.
- `/nx admin holograms reload` — Refresh leaderboard displays.

Use `/nx admin help` for the in-game command reference.

## 🎮 Player Commands

| Command | Description |
| --- | --- |
| `/duel <player>` | Challenge another player. |
| `/duel accept <request-id>` | Accept a duel request. |
| `/duel deny <request-id>` | Decline a duel request. |
| `/party` | View party commands. |
| `/party invite <player>` | Invite a player to your party. |
| `/party kick <player>` | Remove a party member. |
| `/party transfer <player>` | Transfer party leadership. |
| `/party chat` | Toggle party chat. |
| `/party chat <message>` | Send a party message. |
| `/party leave` | Leave your party. |
| `/party disband` | Disband your party. |
| `/ranks` | View kit rank progression. |
| `/spec <player>` | Spectate an eligible match. |
| `/leave` | Leave a queue, match or tournament. |
| `/vmatchview <token> <player-uuid>` | View a saved match inventory snapshot. |
| `/msg <player> <message>` | Send a private message. |
| `/r <message>` | Reply to a private message. |
| `/vtournament <join|leave|accept|deny>` | Manage tournament registration and teammate invitations. |

## 📦 Requirements

**Supported server software:**

- Paper 1.21.11–26.3
- Purpur 1.21.11–26.3

**Java:**

- Java 21 for 1.21.11 servers
- Java 25 or newer for 26.1+ servers

**Required plugins:**

- PacketEvents 2.14.0 or newer, compatible with your server version
- PlaceholderAPI 2.12.3 or compatible newer version
- FastAsyncWorldEdit (FAWE)

**Optional:**

- FancyHolograms — required only for holographic leaderboards.

## 🔧 Installation

1. Download `NexPractice-1.1.0.jar`.
2. Install the required dependencies.
3. Place NexPractice and its dependencies in your server's `plugins` folder.
4. Start your server.
5. Configure `plugins/NexPractice/config.yml` to customize the plugin.

Back up your existing NexPractice data before updating.

## 📢 Support & Bug Reports

NexPractice is actively developed and is still in beta, so bugs may occur.

When reporting a bug, please include:

- Your server software and exact version (Paper or Purpur).
- Your Java version.
- The relevant console errors.
- Steps to reproduce the issue.

Bug reports and suggestions are always appreciated!

**Current Version: 1.1.0**