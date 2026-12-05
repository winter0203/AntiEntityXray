# AntiEntityXray

Paper 26.2 plugin that prevents entity ESP by hiding entities whenever solid blocks obstruct the viewer's line of sight.

## Features
- Uses Paper's `PlayerTrackEntityEvent` to cancel initial entity tracking before the entity is sent to that player.
- Rechecks line of sight periodically and restores entities when the viewer can see them again.
- Visibility is evaluated independently for each viewer.
- Supports all entity types, including players by default; configurable exclusions are available.
- Uses Paper/Bukkit `hideEntity` and `showEntity`. No ProtocolLib or PacketEvents dependency.
- Bypass permission and spectator exemption.

## Compatibility
- Paper 26.2 (should also work on Purpur 26.2)
- Java 25+
- Not designed for Spigot or Folia.

## Build
```bash
gradle build
```
The JAR is generated at `build/libs/AntiEntityXray-1.0.0.jar`.

## Install
1. Build the project or download the JAR from GitHub Actions.
2. Put the JAR into the server's `plugins/` folder.
3. Start the server once to generate `plugins/AntiEntityXray/config.yml`.
4. Adjust the configuration if needed, then run `/aex reload` or restart.

## Configuration
```yaml
max-distance: 128.0
scan-interval-ticks: 1
include-players: true
ignore-spectators: true
bypass-permission: antientityxray.bypass
excluded-entity-types: []
``

- `max-distance`: periodic line-of-sight update distance; set it at least as high as the server's maximum entity tracking range.
- `scan-interval-ticks`: update interval; 1 tick is 0.05 seconds at 20 TPS (one scan per game tick).
- `include-players`: whether other players are filtered too.
- `ignore-spectators`: spectators can see through blocks and are exempt by default.
- `bypass-permission`: permission that exempts a viewer.
- `excluded-entity-types`: Bukkit `EntityType` names never hidden.

## Commands and permissions
| Command / Permission | Description | Default |
|---|---|---|
| `/aex reload` | Reload configuration | OP |
| `antientityxray.admin` | Use reload command | OP |
| `antientityxray.bypass` | Bypass filtering | OP |

## Limitations
- Visibility means block line of sight, not camera field-of-view.
- Entities already received before installation cannot be retroactively erased from modified clients.
- Periodic updates are bounded by `max-distance`.
- This is an anti-ESP measure, not a guarantee against every modified client.
