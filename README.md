# NineTwoFiveBasics

Lightweight essentials for Paper 1.21.11 (Java 21), built as a leaner replacement for EssentialsX, EssentialsX Chat
and EssentialsX Spawn on ClaimMe servers. Economy is **not** included: `/balance`, `/pay`, `/baltop` and `/eco`
come from NineTwoFiveBanking.

## Build

```
./gradlew build
```

The plugin jar is `build/libs/NineTwoFiveBasics-<version>.jar`. Optional: NineTwoFivePermissions (chat prefixes and suffixes,
per-group home and claim warp limits),
PlaceholderAPI (`<papi:...>` tags in the chat format) and NineTwoFiveBanking (playtime money rewards).

The NineTwoFiveBanking, NineTwoFivePermissions and ClaimMe APIs are copied as source under `src/bankingApi`,
`src/permissionsApi` and `src/claimmeApi`, because
those plugins are not on a Maven repository. They are compile-only and never shaded.

## Why it is lighter

- **No database work on the main thread.** Player data loads on the async pre-login thread and stays in memory while the
  player is online. Every change is written through to SQLite (default) or MySQL on a dedicated storage thread.
- **Async teleports.** All teleports use Paper's `teleportAsync`, so destination chunks load without stalling the tick.
- **No per-move listeners.** Teleport warmups are checked by one task every 5 ticks that runs only while a warmup is
  pending. TPA requests expire lazily with no timer.
- **Modules you can switch off.** Each feature area is a module in `config.yml`. A disabled module registers no
  commands, listeners or tasks.
- **Brigadier commands.** Commands are registered through Paper's lifecycle API, with no command-map reflection, and
  players only see the commands they have permission for.
- **Vanilla bans.** Bans go into the server's own ban list, so they work with `/pardon` and survive removing the plugin.

## Modules and commands

| Module | Commands |
| --- | --- |
| spawn | `/spawn [player]`, `/setspawn` (also first join, every join and respawn, configurable) |
| homes | `/home [name]`, `/home <player>:<name>`, `/sethome [name]`, `/delhome [name]`, `/homes` |
| warps | `/warp <name> [player]`, `/warps`, `/setwarp <name>`, `/delwarp <name>` |
| tpa | `/tpa`, `/tpahere`, `/tpaccept`, `/tpdeny`, `/tpacancel` |
| back | `/back` (last teleport, or death point with `basics.back.ondeath`) |
| messaging | `/msg`, `/r`, `/ignore [player]`, `/socialspy` |
| chat | Chat format with NineTwoFivePermissions prefix/suffix and PlaceholderAPI; enforces mutes and ignores |
| admin | `/fly`, `/gamemode` (`/gmc` `/gms` `/gma` `/gmsp`), `/heal`, `/feed`, `/god`, `/speed`, `/tp`, `/tphere`, `/invsee`, `/enderchest`, `/hat`, `/workbench`, `/seen`, `/list`, `/broadcast`, `/motd`, `/rules` |
| moderation | `/kick`, `/ban`, `/tempban`, `/unban`, `/mute [duration]`, `/tempmute`, `/unmute`, `/vanish` |
| kits | `/kit [name] [player]`, `/createkit <name> [cooldown]`, `/delkit <name>` |
| afk | `/afk`; automatic AFK that ignores AFK pools and water streams, AFK tag in the tab list, optional kick |
| playtime | `/playtime [player]`, `/playtimetop`; total and active time, rewards paid through NineTwoFiveBanking |
| claims | Only with ClaimMe: `/home`, `/sethome` and `/tpa` respect claim trust; claim warps with `/claimwarp`, `/setclaimwarp <name> [public\|private]`, `/delclaimwarp` |
| staff | `/warn`, `/note`, `/notes`, `/delnote`, `/history`, `/punish <player>` (menu with preset reasons from config) |
| discord | Posts warns, kicks, bans and mutes to a Discord webhook (`discord.webhook-url`) |
| core | `/basics reload`, `/basics version`, `/basics perf [reset]`, `/basics import essentials` |

Menus: `/homes`, `/warps`, `/kit` and `/tparequests` open a chest menu for players (`gui.enabled`). Names in chat show a
hover card (playtime, first join, world) and click to `/msg`.

Durations look like `30m`, `12h`, `7d` or `1d12h`.

## Permissions

- `basics.player` (default: everyone): spawn, homes, warps, tpa, back, msg, ignore, kit, list, seen, motd, rules, hat,
  and `basics.kits.starter`.
- `basics.staff` (default: op): everything else.
- Home limits: `basics.homes.limit.<key>` using the keys under `homes.limits` in `config.yml`, or `basics.homes.unlimited`.
- Kits: `basics.kits.<name>` or `basics.kits.*`. Warps (if `warps.per-warp-permissions` is on): `basics.warps.<name>`.
- Each command's own node is `basics.<command>`, and `basics.<command>.others` for acting on another player. Full list in
  `src/main/resources/paper-plugin.yml`.

## Performance panel

`/basics perf` opens a live menu (refreshing every second) with time spent per module: calls, total, average, slowest
call and milliseconds per tick, next to the server's TPS and MSPT. Listeners, commands and repeating tasks are timed
per module; database time is shown separately because it runs off the main thread. From the console it prints a
table. `/basics perf reset` starts measuring from zero.

## Coming from EssentialsX

Run `/basics import essentials` (best with nobody online). It reads `plugins/Essentials` and imports homes, ignores,
social spy, mutes, kit cooldowns, first/last seen, warps, spawn and kits. Kit items written in Essentials' text format
keep their material and amount; enchantments and names on those lines need re-creating with `/createkit`. Bans
already live in the vanilla ban list, so they carry over.
