# SmartAir2 over the KZW-W002 dongle: local protocol notes

These notes describe how the stock Haier **KZW-W002** Wi-Fi dongle exposes a Haier
**SmartAir2** air conditioner on the local network. Everything here was worked out on one
real unit, and each command was checked against what the AC actually did (display, louver,
airflow), not only against what the dongle reported back.

Status legend: ✅ verified on the unit · ⚠️ observed, meaning not certain · ❌ does not work on the test unit

## Transport

| | |
|---|---|
| Port | TCP **56800** on the dongle |
| Clients | one connection at a time; keep connections short (connect, read, send, close) |
| Auth / encryption | none |
| On connect | the dongle immediately sends the current status, no request needed |

The dongle only gets onto your Wi-Fi through the manufacturer's pairing flow (Haier smartAir2
app). Nothing here provisions Wi-Fi credentials.

## Envelope

Every message, in both directions, is wrapped in an 80-byte envelope followed by one Haier frame.

| Offset | Length | Content |
|---|---|---|
| 0 | 4 | `00 00 27 14` to the dongle, `00 00 27 15` from the dongle |
| 4 | 36 | zero |
| 40 | 12 | MAC address of the dongle, ASCII hex (copy it from any frame the dongle sent) |
| 52 | 27 | zero |
| 79 | 1 | length of the Haier frame that follows |
| 80 | n | Haier frame |

## Haier frame

```
FF FF  len  00 00 00 00 00  01  type  sub(2)  payload…  checksum
```

* `len` counts from itself up to the last payload byte.
* `checksum` = sum of all bytes from `len` to the last payload byte, `& 0xFF`.
* A status frame has `len = 0x22` and a 24-byte payload.
* Payload bytes are named **s10…s33** by their position in the frame (sN = frame offset N + 2),
  the same numbering ESPHome's `smartair2` code uses.

## Commands (type `0x01`)

| sub | Payload | Meaning | |
|---|---|---|---|
| `4D 01` | none | status request (the dongle answers with a status frame) | ✅ |
| `4D 02` | none | **power on** | ✅ |
| `4D 03` | none | **power off** | ✅ |
| `4D 5F` | 24 bytes s10…s33 | **control**: take the last status payload, change the fields you need, send it back | ✅ |

A control frame on its own does **not** power the AC on, even with the power bit set. When
the AC is off, send `4D 02` first, wait about half a second, then send `4D 5F`.

## Payload map (s10…s33)

| Byte | Meaning | |
|---|---|---|
| s11 | room temperature, °C | ✅ |
| s13 | probably relative humidity, % | ⚠️ |
| s15 | `0x7F` in frames from the AC; sending it back unchanged works | ⚠️ |
| s21 | mode: `0` auto, `1` cool, `2` heat, `3` fan only, `4` dry | ✅ |
| s23 | fan speed: `0` high, `1` medium, `2` low, `3` auto (fan-only mode rejects auto) | ✅ |
| s25 | louver swing, see below | ✅ |
| s26 | other flags (°F, display light per ESPHome); leave unchanged | ⚠️ |
| s27 | bit 0 = **running** (on/off state) | ✅ |
| s29 | louver position bits, see below | ✅ |
| s33 | target temperature − 16 (16…30 °C) | ✅ |

### Louver tests

Results of setting single values on the test unit, with s29 = `0x00` unless shown:

| s25 | s29 | What the louver did | |
|---|---|---|---|
| `0` | – | stopped | ✅ |
| `1` | – | swings up–down | ✅ |
| `2` | – | stopped | ✅ |
| `3` | – | swings up–down only | ✅ |
| `4` | – | rejected, the AC set s25 to `0` | ✅ |
| `0` | `0x09` | stopped (the AC kept `0x08`) | ❌ |
| `0` | `0x11` | **fixed fully down**, no movement | ✅ |

On the test unit, **left–right swing could not be switched on through the dongle**. The
remote control can do it, so the command exists, but none of the values above reached it.

When leaving "fully down", clear the `0x19` bits in s29. Otherwise the louver stays parked.

## Example

Status while running in fan-only mode, high fan, up–down swing, 23 °C room, 30 °C target
(Haier frame only, from `len` on):

```
22 00 00 00 00 00 01 06 6D 01 00 17 00 25 00 7F 00 00 00 00 00 03 00 00 00 01 00 11 00 00 00 00 00 0E ck
```

`tools/smartair2_status.py <dongle-ip> --raw` prints the same payload byte by byte. It never
sends a control command, so it is safe to run while mapping your own unit.

## Credits

The payload layout follows the SmartAir2 structures in the ESPHome `haier` component and
the `HaierProtocol` library. The envelope and port were identified on the KZW-W002 itself.
