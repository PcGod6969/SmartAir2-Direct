# Changelog

## 1.6 (app) · 1.1.0 (Home Assistant)

First public release.

* Android app in English and Polish, following the phone language (per-app language on Android 13+).
* Finds the dongle on the Wi-Fi network on first start, and with **Find on network** in settings. VPN networks are skipped.
* Louver options limited to what works on the test unit: off, up–down, fixed fully down.
* New launcher icon.
* Home Assistant: English and Polish texts, setup dialog explains the pairing requirement, swing modes `off` / `vertical` / `max_down`.
* `tools/smartair2_status.py`: read-only status dump.
* `docs/PROTOCOL.md`: protocol notes with verification status.

## Before 1.6

Private builds: control through the KZW-W002 dongle (power on 4D02 / off 4D03, control frame 4D5F),
off timer, on-device usage history, and an optional ESPHome connection.