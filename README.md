# BindAC

BindAC is a Paper/Purpur plugin for Minecraft 1.21.11 that detects selected client mods through the sign translation behavior described in MC-265322.

During a scan, BindAC sends the player a sign that exists only in packets, filled with translation and keybind keys of known mods. The client fills in the keys it recognizes and sends the text back. BindAC compares the reply with the signatures in `mods.yml`, records any matches, and applies the configured action.

The sign editor opens and closes within one packet bundle, so the client answers before it draws the editor. The world is never changed and other players receive nothing.

## Results

| Result | Meaning |
| --- | --- |
| `detected` | A key of the mod is a registered keybind, confirmed by a second check. The configured action applies. |
| `suspected` | The client has text for the mod but no confirmed keybind. Translation packs cause this, so it is only logged. If other keys got no trustworthy answer, `kick-on-no-response` still applies. |
| `clean` | Every key got a trustworthy answer and none matched. |
| `inconclusive` | The client stayed silent, or something rewrote its replies. |
| `protocol_error` | The server could not carry out the scan. |

A detection means the mod is installed. It does not prove that the player used it.

A clean result does not guarantee that no mods are installed. Privacy mods and some cheat clients answer exactly like an unmodified client, and no sign check can tell them apart. A client can also fake a detection of itself, so the default action is log-only.

A client that ignores the instant check is asked again with the editor held open for a few ticks, which that player can see as a short flash. A scan also closes the screen a player has open, such as the chat box.

## Requirements

- Java 21
- Paper or Purpur 1.21.11

PacketEvents is included in the built plugin and does not need to be installed separately.

## Build

```sh
./gradlew build
```

The plugin jar will be written to `build/libs/BindAC-1.1.0.jar`.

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

Keep `action: LOG_ONLY` until the log looks right for your server, then switch to `KICK` or `COMMAND`.

## Adding a mod

Add an entry to `mods.yml` with at least one key that the mod registers as a keybind. You can find these keys in the mod's source or its `en_us.json`. A signature that only has translation keys can never go beyond `suspected`.

## Testing

```sh
./gradlew test
```

The tests run the scan logic against simulated clients. `FalsePositiveTest` covers 200 players without a listed mod: 20 kinds of client, including ViaFabric setups and mods that rewrite packets, on 10 kinds of connection. `DetectionTest` checks that listed mods are still found under the same conditions. The simulation does not replace a check with real clients before you turn on enforcement.
