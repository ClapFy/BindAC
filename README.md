# BindAC

BindAC is a Paper/Purpur plugin for Minecraft 1.21.11 that detects selected client mods through the sign translation behavior described in MC-265322.

During a scan, BindAC briefly places a sign near the player and fills it with translation or keybind keys associated with known mods. The client resolves keys it recognizes and sends the sign text back. BindAC compares that response with the signatures in `mods.yml`, records any matches, and applies the configured action.

A match means the mod appears to be installed. It does not prove that the player used it, and a clean result does not guarantee that no mods are installed. Clients can suppress or spoof the response, so the default action is log-only.

## Requirements

- Java 21
- Paper or Purpur 1.21.11

PacketEvents is included in the built plugin and does not need to be installed separately.

## Build

```sh
./gradlew build
```

The plugin jar will be written to `build/libs/BindAC-1.0.0.jar`.

## Usage

Copy the jar into the server's `plugins` directory and restart the server. BindAC creates `plugins/BindAC/config.yml` and `plugins/BindAC/mods.yml` on first start.

Edit `config.yml` to control scan timing, logging, alerts, and enforcement. Signatures and per-mod policy are configured in `mods.yml`. Run `/bindac reload` after changing either file.

Available commands:

| Command | Description |
| --- | --- |
| `/bindac check <player>` | Scan an online player |
| `/bindac result <player>` | Show the player's latest in-memory result |
| `/bindac list` | List enabled signatures |
| `/bindac mods` | List all signatures |
| `/bindac status` | Show scan load and current settings |
| `/bindac reload` | Reload configuration and signatures |

Permissions:

| Permission | Description |
| --- | --- |
| `bindac.check` | Run manual scans |
| `bindac.admin` | View results, list signatures, check status, and reload |
| `bindac.alerts` | Receive detection alerts |
| `bindac.bypass` | Exclude a player from scanning and enforcement |

Administrative permissions and alerts default to server operators. The bypass permission defaults to false.

Keep `action: LOG_ONLY` until the configured signatures have been tested against the exact client and mod versions used by your players. `KICK` and `COMMAND` rely on a client-controlled response and can produce false positives.

## Testing

```sh
./gradlew test
```
