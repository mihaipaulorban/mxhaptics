# MX Haptics

Client-side Fabric mod for **Minecraft Java Edition 26.4** that sends haptic
feedback to the **Logitech MX Master 4** mouse while you play. On Windows and
macOS it goes through a local **Logi Options+** plugin, on Linux it talks to the
mouse directly.

Free, open source (MIT), no accounts, no in-app purchases, no native code. One
jar for Windows, macOS and Linux. Works on any server, including vanilla,
everything happens client-side.

## Supported events

| Event | Default | Pattern | Intensity | Cooldown |
|---|---|---|---|---|
| Damage taken | **enabled** | 0 | 100 | 80 ms |
| Block broken | disabled | 1 | 75 | 80 ms |
| Air bubble popped | **enabled** | 1 | 75 | 200 ms |
| Block placed | disabled | 1 | 75 | 80 ms |
| Shield block | **enabled** | 3 | 50 | 80 ms |
| Hotbar slot change | disabled | 6 | 5 | 20 ms |

Each event is independently configurable: on/off, pattern (0–15), intensity
(0–100), and minimum cooldown between two triggers. HapticWeb and the Linux
connection ignore the intensity: to get a stronger or lighter vibration, change
the pattern.

## Requirements

**For haptic feedback** (without these the mod still runs, it just won't vibrate):

1. A **Logitech MX Master 4** mouse
2. On Windows and macOS: **Logi Options+** installed and running, with the
   **HapticWeb** plugin (available on the Logi Marketplace, default endpoint:
   `wss://local.jmw.nz:41443/ws`)
3. On Linux: the udev rule in [Linux](#linux)

**To play:**

- Minecraft Java Edition **26.4** or **26.4.1**
- **Fabric Loader ≥ 0.20.1** and **Fabric API 0.170.1+26.4.1** (or a version
  compatible with 26.4)
- **Java 25**

**Optional** (for the in-game config screen):

- [Cloth Config API](https://modrinth.com/mod/cloth-config)
- [Mod Menu](https://modrinth.com/mod/modmenu)

Without these two mods you configure by editing `config/mxhaptics.json` (created
automatically on first launch with all fields ready to edit).

## Installation

1. Install Fabric Loader for Minecraft 26.4 (see fabricmc.net).
2. Drop these into `mods/`: **Fabric API**, `mxhaptics-1.4.0+mc26.4.1.jar`, and — if you
   want the config screen — **Cloth Config** and **Mod Menu**.
3. On Windows and macOS start Logi Options+ with HapticWeb enabled, on Linux add
   the udev rule below, then launch the game.
4. In the game log you'll see `connected to …`. If the plugin or the mouse isn't
   available you'll see a single line about it and the mod will keep retrying
   quietly in the background. The game continues normally either way.

## Linux

Logi Options+ doesn't exist on Linux, so the mod sends HID++ commands straight to
the mouse through `/dev/hidraw*`. It works over Bluetooth and with the Logi Bolt
receiver.

By default only root can open those devices. If you already have
[Solaar](https://github.com/pwr-Solaar/Solaar) installed from your distribution
you're probably set. Otherwise create `/etc/udev/rules.d/70-mxhaptics.rules`:

```
SUBSYSTEM=="hidraw", KERNELS=="0005:046D:B042.*", TAG+="uaccess"
SUBSYSTEM=="hidraw", ATTRS{idVendor}=="046d", ATTRS{idProduct}=="c548", TAG+="uaccess"
```

Then reload the rules and reconnect the mouse or the receiver:

```bash
sudo udevadm control --reload && sudo udevadm trigger
```

If you changed `bridgeUrl` to your own WebSocket server, the mod keeps using it on
Linux too. Set `connection` to `linux` to force the direct connection.

## Testing the vibration

- **Keybind (one-click):** open `Options → Controls → Key Binds`, find "MX
  Haptics" → "Test haptic vibration", assign a key. Pressing that key fires a
  fixed test vibration (pattern 1, intensity 75) any time.
- **In-screen:** open MX Haptics from Mod Menu, toggle "Test vibration" ON in
  the General category (or in any event's category), then click "Save Changes".
  Per-event test toggles use the pattern/intensity as edited in that session.
- **From chat:** type `/mxhaptics_test 1 75` (or
  `/mxhaptics_test <pattern> <intensity>`).

## Configuration

### From Mod Menu (with Cloth Config)

Mod Menu → MX Haptics → gear icon. A **General** category for the connection,
the bridge URL and the TLS option, plus one category per event (Enabled, Pattern, Intensity,
Cooldown). Saving reconnects only if the connection settings changed.

### From file (`config/mxhaptics.json`)

```json
{
  "configVersion": 4,
  "connection": "auto",
  "bridgeUrl": "wss://local.jmw.nz:41443/ws",
  "trustAllCertificates": false,
  "events": {
    "damage":       { "enabled": true,  "pattern": 0, "intensity": 100, "cooldownMs": 80 },
    "blockBreak":   { "enabled": false, "pattern": 1, "intensity": 75,  "cooldownMs": 80 },
    "airBubble":    { "enabled": true,  "pattern": 1, "intensity": 75,  "cooldownMs": 200 },
    "blockPlace":   { "enabled": false, "pattern": 1, "intensity": 75,  "cooldownMs": 80 },
    "shieldBlock":  { "enabled": true,  "pattern": 3, "intensity": 50,  "cooldownMs": 80 },
    "hotbarChange": { "enabled": false, "pattern": 6, "intensity": 5,   "cooldownMs": 20 }
  }
}
```

- `connection`: `auto`, `hapticweb` or `linux`.
- `bridgeUrl`: change it if you use a plugin other than HapticWeb or a
  different port.
- `trustAllCertificates`: set to `true` **only** if your local plugin uses a
  self-signed TLS certificate (not needed with HapticWeb).
- The file is read at game launch; if you edit it by hand, restart the game
  (or save once from the GUI, which reloads the connection).

## Delayed vibrations when the mouse is idle

If you keep the mouse completely still (for example while waiting underwater for air bubbles), some vibrations may arrive late, sometimes by a second or two. This is not caused by the mod: when the MX Master 4 isn't being moved it enters a low power state, and the wireless connection receives the haptic command with a delay. Events that happen while you're using the mouse, like scrolling through the hotbar, feel instant for the same reason. Logi Options+ doesn't currently offer a setting to change this, but moving the mouse slightly or using the Logi Bolt receiver instead of Bluetooth can help.

## Build from source

Requires **JDK 25**. Gradle wrapper is included, so no separate Gradle install
needed.

```bash
./gradlew build
# Windows: gradlew.bat build
```

The output jar is `build/libs/mxhaptics-1.4.0+mc26.4.1.jar`.

For the dev environment: `./gradlew runClient` (uncomment the `localRuntime`
lines in `build.gradle` if you want Cloth Config and Mod Menu in dev too).

## How it works

- `HapticBridge` picks the connection, reconnects with exponential backoff and
  runs on its own daemon thread. **Nothing blocks the game thread.**
- `WebSocketConnection` talks to HapticWeb, `LinuxHidConnection` talks to the
  mouse over HID++ (feature `0x19B0`).
- `HapticManager` — single trigger entry point: applies enabled/cooldown per
  event, forwards to the bridge.
- `TickObservers` at the end of each client tick detects damage taken
  (health or absorption drop), air bubbles (bubble-icon drop) and hotbar change
  (selected slot change).
- `ClientPacketListenerMixin` catches the shield's block sound sent by the server,
  so every blocked hit counts, even the ones that don't wear the shield.
- `BlockItemMixin` — client-side mixin on `BlockItem#place` for block placement.
- Fabric API event `ClientPlayerBlockBreakEvents.AFTER` for block breaks.

## Wire protocol

The mod sends binary WebSocket frames of **2 bytes**: `[pattern, intensity]`
where `pattern` is 0–15 and `intensity` is 0–100. HapticWeb reads only the first
byte and ignores the second, so the mod is fully backward-compatible; plugins
that support intensity can use the second byte.

## License

MIT — see [LICENSE](LICENSE).
