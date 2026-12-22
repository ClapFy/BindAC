# Changelog

## 1.1.0

### Detection

- A mod is reported only if its keybind is registered on the client, and only after a second check gives the same answer. Translation packs that contain text for mods the player does not have no longer trigger a detection; they are logged as `suspected`.
- Every check carries random markers and invented keys. Replies that were cut, reordered, repeated, or rewritten by another mod are discarded instead of being read as a hit.
- Checks wait longer for players with a high ping and are sent up to three times. Late replies are still matched to the right check.
- A scan waits while a player is dead, still loading, or using a container.

### Visibility

- The sign now exists only in packets sent to the scanned player. BindAC no longer places blocks in the world, and other players see nothing.
- The sign editor opens and closes within a single packet bundle, so the client answers before it draws the editor.
- All shipped signatures fit on one sign, so a normal scan takes one check.

### Configuration

- Removed `keys-per-sign`, `batch-delay-ticks`, `fake-sign-y`, `sign-side`, and `scan-all-mods`. Leftover entries are ignored.
- `scan-delay-ticks` now defaults to 40 and `sign-hold-ticks` to 4.
- Keys in `mods.yml` can be up to 64 characters long.

### Upgrading

- Stop the server normally before replacing the 1.0.0 jar, so that 1.0.0 removes its probe signs. `plugins/BindAC/outstanding-probes.yml` can then be deleted.
