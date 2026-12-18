# SmartAir2 Direct

**Local control of Haier SmartAir2 air conditioners through the stock KZW-W002 Wi-Fi dongle.**
No ESP board, no soldering, no cloud: an Android app and a Home Assistant integration
talk straight to the original Haier dongle on your home network.

[Polski opis → README.pl.md](README.pl.md)

<p>
  <img src="docs/screenshots/main.png" width="260" alt="Main screen: room temperature, power, fan only, off timer, mode">
  <img src="docs/screenshots/controls.png" width="260" alt="Target temperature, fan speed and louver controls">
  <img src="docs/screenshots/history.png" width="260" alt="Usage history chart split by mode">
</p>

## What's inside

| | |
|---|---|
| `android/` | **SmartAir2 Direct** Android app (Android 8.0+, English and Polish) |
| `custom_components/haier_kzw/` | Home Assistant integration (`climate` entity, local polling) |
| `docs/PROTOCOL.md` | the dongle's local protocol, byte by byte, with what was verified |
| `tools/smartair2_status.py` | read-only command-line status dump, handy for checking your own unit |

## Before you start: pair the dongle in the Haier app

> [!IMPORTANT]
> This project does **not** put the dongle on your Wi-Fi. The KZW-W002 only learns your
> network through the manufacturer's pairing flow, so **pair it in the official Haier
> smartAir2 app first.** Only then can this app or Home Assistant find it.

1. Plug the KZW-W002 dongle into the AC's Wi-Fi module port (see the AC manual for where it is).
2. Install the official **Haier smartAir2** app on your phone. The store name can differ by region.
3. Add the air conditioner in that app and go through its Wi-Fi pairing steps. Use a
   **2.4 GHz** network; the dongle does not support 5 GHz.
4. Check that the Haier app can switch the AC on and off. This confirms the dongle is on
   your network.
5. In your router, give the dongle a **fixed IP address** (a DHCP reservation), so it does
   not move around.

After that, the app and the integration below talk to the dongle directly over your LAN.

## Android app

**Install**: download the APK from the
[Releases](../../releases) page and open it on the phone, or build it yourself (see below).

**First start**: the app scans your Wi-Fi network for the dongle (TCP 56800) and saves the
address it finds. If it can't find one, it opens the settings, where you can type the
address or tap **Find on network** again. The phone has to be on the same Wi-Fi as the dongle.

**Features**

* power on/off and a one-tap **Fan only** button
* modes: auto, cool, heat, dry, fan
* target temperature 16–30 °C, fan speed auto / low / medium / high
* louver: off, up–down swing, fixed fully down
* **off timer**: presets or any number of minutes. It uses an exact system alarm, so it
  fires with the app closed and survives a reboot.
* **usage history** for 24 hours, 30 days and 12 months, split by mode. The phone builds it
  itself, with no server and no Home Assistant: a small background service reads the AC
  mode once a minute while the phone is on the home network.
* English and Polish, following the phone language. On Android 13+ you can also pick the
  language per app in system settings.

The connection settings open with a tap on the status line under the title.

An optional **ESPHome** mode is kept for people who run an ESPHome `haier` (smartAir2)
board with `web_server` instead of the dongle. That mode expects the climate entity to be
named `Klima`.

### Build

Requirements: JDK 17+ and the Android SDK (platform 36).

```sh
cd android
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
```

Signed release builds read their key from `android/keystore.properties` (see
`keystore.properties.example`). That file and the keystore are git-ignored, so keep backups:
an update has to be signed with the same key as the installed app.

## Home Assistant

**Install manually**: copy `custom_components/haier_kzw` into your Home Assistant config
folder, so that you get `<config>/custom_components/haier_kzw/`, and restart Home Assistant.

**Install with HACS**: add this repository as a custom repository (category *Integration*),
install **Haier SmartAir2 (KZW-W002, local)** and restart.

Then go to **Settings → Devices & services → Add integration**, choose
**Haier SmartAir2 (KZW-W002, local)** and enter the dongle's IP address.

You get one `climate` entity with:

* HVAC modes off / heat-cool (auto) / cool / heat / fan only / dry
* target temperature, fan modes auto / low / medium / high
* swing modes `off`, `vertical` (up–down) and `max_down` (fixed fully down)
* `turn_on` / `turn_off`, so the entity works in automations and with voice assistants

The state is polled every 30 seconds and refreshed right after each command.

## Using the app and Home Assistant together

The dongle accepts one TCP connection at a time. Both the app and the integration open a
short connection, do their work and close it, so they can run side by side. A command sent
at the same moment as another client's poll may have to be repeated.

## Limitations

* Tested on **one** Haier SmartAir2 unit with a KZW-W002 dongle. Other SmartAir2 models
  probably work, but their bytes may differ. `tools/smartair2_status.py --raw` and
  [`docs/PROTOCOL.md`](docs/PROTOCOL.md) are there to help you check.
* **Left–right swing** could not be switched on through the dongle on the test unit, so it
  is not offered.
* The dongle's local protocol has **no authentication**: anyone on the same network can
  control the AC. Keep it on a network you trust, for example an IoT VLAN.
* Usage history only covers the time the phone is on the home network, since that is when
  the app can read the AC. When the mode does not change, the time away is still counted.

## Disclaimer

This is an independent project. It is not affiliated with, endorsed by or supported by
Haier. "Haier" and "smartAir2" are trademarks of their owners and are used here only to
describe compatible hardware. Use at your own risk.

## License

[MIT](LICENSE) © 2026 VGsofthome
