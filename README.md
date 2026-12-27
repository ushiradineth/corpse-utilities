# Corpse Utilities

Server-side addon for [Corpse by henkelmax](https://github.com/henkelmax/corpse) on NeoForge
1.21.1. It adds three player commands that work without operator permission:

| Command          | Effect                                                                                  |
| ---------------- | --------------------------------------------------------------------------------------- |
| `/corpse tp`     | Teleport yourself to your most recent usable corpse, including across dimensions.       |
| `/corpse summon` | Move your most recent usable corpse to a safe spot near you (same dimension only).      |
| `/corpse locate` | Show your most recent usable corpse's dimension, coordinates and age. Costs nothing.    |

Players do not install anything. Only the server needs this jar, next to Corpse.

## Compatibility

- Minecraft **1.21.1**, Java **21**
- NeoForge **21.1.268** (the mod metadata pins `[21.1.268,21.2)`)
- Corpse **neoforge-1.21.1-1.1.22** (Modrinth version `SElnDbg1`, pinned exactly in the metadata)
- Dedicated server: the server code path has no client-only classes.

Upstream Corpse is "All rights reserved". This addon depends on it and does not copy its code. It
registers no `/corpse` command, so the addon creates the `/corpse` tree. If another mod already
registers a `tp`, `summon` or `locate` child under `/corpse`, that child is left alone and logged.

## Installing on an existing server

1. Stop the server.
2. Keep Corpse 1.21.1-1.1.22 in `mods/`. Players keep their existing Corpse client install.
3. Copy `corpseutilities-1.0.0.jar` into the server's `mods/` folder.
4. Start the server. It writes `config/corpseutilities-server.toml` with the defaults below.

No client download, resource pack or permission grant is needed.

## Commands and feedback

Messages are server-side text. Each has a `message.corpseutilities.*` key with an English fallback in
`assets/corpseutilities/lang/en_us.json`. Clients without the addon see the readable English text,
not raw keys.

- `tp` and `summon` start a warmup (default 5 s). A countdown appears in the action bar.
- Moving beyond `movementTolerance`, taking damage, dying, changing dimension or disconnecting
  cancels the warmup. Cancellation costs no cooldown and no use.
- A successful `tp` or `summon` consumes the shared cooldown and one use of that corpse.
- `locate` has no warmup and ignores cooldowns and use limits. It consumes neither.
- Each player can start one request per second.

## Configuration

`config/corpseutilities-server.toml` (NeoForge SERVER config, under the `corpseutilities` section):

| Key                   | Default              | Meaning                                                                                 |
| --------------------- | -------------------- | --------------------------------------------------------------------------------------- |
| `enableTeleport`      | `true`               | Allow `/corpse tp`.                                                                     |
| `enableSummon`        | `true`               | Allow `/corpse summon`.                                                                 |
| `enableLocate`        | `true`               | Allow `/corpse locate`.                                                                 |
| `allowCrossDimension` | `true`               | Allow `tp` into another dimension. Cross-dimension `summon` is always refused (see below). |
| `cooldownSeconds`     | `60`                 | Shared cooldown after a successful `tp` or `summon`. `0` disables it.                   |
| `warmupSeconds`       | `5`                  | Delay before execution. `0` runs immediately.                                           |
| `cancelOnMovement`    | `true`               | Cancel a warmup when the player moves beyond `movementTolerance`.                       |
| `cancelOnDamage`      | `true`               | Cancel a warmup when the player takes damage.                                           |
| `movementTolerance`   | `0.5`                | Blocks of movement allowed during a warmup.                                             |
| `maxUsesPerCorpse`    | `1`                  | Successful `tp` plus `summon` uses per corpse. `-1` unlimited, `0` none.                |
| `maxCorpseAgeSeconds` | `-1`                 | Refuse corpses older than this for `tp`/`summon`. `-1` unlimited.                       |
| `safeTeleportRadius`  | `5`                  | Horizontal search radius for a safe destination.                                        |
| `persistCooldowns`    | `true`               | Persist cooldowns in the world save so reconnects and restarts cannot bypass them.      |
| `enableAuditLogging`  | `true`               | Log successful operations (player, corpse, dimension, position, uses). No item data.    |
| `disabledDimensions`  | `[]`                 | Dimension ids such as `"minecraft:the_nether"` where `tp`/`summon` are refused.         |

## Behaviour and safety

- **Ownership.** Commands take no arguments, so clients cannot name a corpse. The server resolves the
  executing player's UUID. A corpse counts only if its live entity's owner UUID and its death record's
  player UUID both match that player. Operators get no extra access.
- **Discovery index.** Upstream has no live-corpse index. Corelib's `DeathManager` keeps history files
  that outlive their corpses, so this addon never uses them as proof a corpse exists. The addon keeps
  a SavedData ledger (`data/corpseutilities_index.dat`) with corpse UUID, owner, dimension, last
  position, creation time (from the death record), use count and cooldown expiries. Each entry is a
  hint. A request loads the recorded chunk area with a temporary, non-persistent chunk ticket, waits
  for it to load, and checks the live entity. An entry is dropped only when the loaded chunk shows the
  corpse is gone. Empty corpses are skipped and leave the ledger when Corpse despawns them.
- **Damaged ledger.** If any ledger record is malformed, all three commands are refused for everyone
  and the original data is kept. This prevents use limits from silently resetting. Stop the server,
  then repair `data/corpseutilities_index.dat` or restore it from a backup.
- **Unloaded chunks.** Requests wait for the chunk over server ticks (about 10 s timeout). The
  thread is never blocked. Tickets are released on success, failure, cancellation or logout.
- **Safe destinations.** The closest safe position wins, searching `safeTeleportRadius` blocks
  horizontally and 6 blocks vertically. A
  destination must have a fully supported footprint, clear and dry feet and head space, no
  hazards (lava, fire, cactus, magma, powder snow, cobweb, berry bush, wither rose, campfire,
  cauldron with liquid, pointed dripstone, portals) and no living entity or corpse in the box. The
  world border and build limits are respected.
- **Cross-dimension summon is disabled.** Vanilla `Entity.changeDimension` removes the source
  entity before it adds the destination, and the destination add is a cancellable join event. If the
  add is refused, the corpse's inventory is lost. Corpse's own `remove()` also drops every item. A
  safe replacement would need a full transaction across an entity whose inventory is open in menus,
  so this addon refuses cross-dimension summon and says so in chat. `tp` (moving the player to the
  corpse) works across dimensions.
- **Inventory integrity.** Corpses are moved in place with `teleportTo`. No entity is copied,
  discarded or re-created. Corpse's death data, age, UUID and attachments stay the same, and tests
  check that nothing is dropped.
- **No privilege escalation.** No vanilla commands are executed and no mixins or reflection are
  used in the mod code. Player moves go through `ServerPlayer.teleportTo`.

## Limitations

- A corpse is discovered only after it has been loaded once with this addon installed. The index
  fills from entity join events, so a corpse in a chunk that never loads after installation will not
  be found. Pre-install corpses in chunks that load later are indexed then.
- Cross-dimension summon is intentionally unavailable (see above).
- Cooldowns and uses are saved with the world. After a server crash they roll back to the last save,
  as player and world data do.

## Building and testing

```sh
./gradlew build              # compile, unit tests, package build/libs/corpseutilities-1.0.0.jar
./gradlew runGameTestServer  # in-game tests (23)
./gradlew runServer          # dev server with Corpse (Modrinth dependency)
```

Corpse is a compile and dev-runtime dependency from Modrinth's maven. It is not bundled in the jar.
The GameTest source set lives in `src/gameTest`.

## Verification

Run during development, on macOS with the Nix JDK 21 and Gradle 9.5.1:

- `./gradlew build`: passed. Unit tests cover cooldown arithmetic and overflow, duration formatting,
  record ordering, use limits and expiry.
- `./gradlew runGameTestServer`: all 23 passed. A second run on the same world
  reloaded the ledger and passed `ledgerSurvivesSeparateServerRuns` (`RESTART_PERSISTENCE_VERIFIED`).
- GameTests cover: non-operator and operator execution; ownership against a stranger's corpse;
  latest-existing selection past stale and empty records; shared cooldown and per-corpse limit;
  `locate` cost; movement, damage, death, logout and dimension-event cancellation; a corpse looted
  during warmup; unsafe destinations (partial support, adjacent hazard, lava, void); inventory and
  NBT preservation through summon; refused cross-dimension summon with no mutation; cross-dimension
  player teleport; unload and reload of a corpse in an unloaded chunk with no lingering force flag;
  SavedData round trip; command-tree merging; English fallback text; disabled commands; restricted
  dimensions; max-age enforcement; simultaneous players; missing dimension without deleting the hint; damaged
  ledger handling.
- Production NeoForge 21.1.268 server with the release jar and Corpse, joined by a real client that had
  Corpse but not this addon: death, corpse unload, `locate`, `tp`, item preservation and cooldown.
  After a server restart, the cooldown, ledger and items were intact.

**Not verified:**

- Interaction with other mods that hook entity travel or chunk tickets.
- Load with many players at once.
- The GitHub Actions workflow, which has not run on GitHub.

## License

MIT for this addon's code (see `LICENSE`). Corpse by henkelmax keeps its own upstream terms.
