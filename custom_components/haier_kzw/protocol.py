"""Local protocol of the Haier KZW-W002 Wi-Fi dongle (SmartAir2 over TCP 56800).

Envelope: 4-byte header (00 00 27 14 to the dongle / 00 00 27 15 from it), 36 zero bytes,
12-byte ASCII MAC of the dongle, 27 zero bytes, 1 length byte, then the Haier frame
FF FF len ... checksum. The dongle sends the current state right after a connection opens.

Status / control payload (frame bytes s10..s33), see docs/PROTOCOL.md:
  s11 room temperature, s21 mode, s23 fan speed, s25 louver swing (0 still, 1 up-down),
  s27 bit 0x01 power (power on: command 4D02, power off: 4D03),
  s29 0x11 louver fixed fully down, s33 target temperature - 16.
"""
from __future__ import annotations

import asyncio
from dataclasses import dataclass

PORT = 56800
HDR = 80
MODES = ["auto", "cool", "heat", "fan_only", "dry"]  # index = mode code
FANS = ["high", "medium", "low", "auto"]  # index = fan speed code


class HaierError(Exception):
    """Communication with the dongle failed."""


@dataclass
class HaierState:
    raw: bytes  # 24 B: s10..s33
    mac: str

    def _s(self, k: int) -> int:
        return self.raw[k - 10]

    @property
    def power(self) -> bool:
        return bool(self._s(27) & 0x01)  # s27 bit 0 = running

    @property
    def mode(self) -> str:
        m = self._s(21)
        return MODES[m] if m < len(MODES) else "auto"

    @property
    def fan(self) -> str:
        f = self._s(23)
        return FANS[f] if f < len(FANS) else "auto"

    @property
    def swing(self) -> str:
        if self._s(25) in (1, 3):  # 3 ("both") moves only up-down on units without a left-right motor
            return "vertical"
        if self._s(29) & 0x10:
            return "max_down"
        return "off"

    @property
    def room_temperature(self) -> int:
        return self._s(11)

    @property
    def target_temperature(self) -> int:
        return self._s(33) + 16


def _frame(typ: int, sub: bytes, payload: bytes = b"") -> bytes:
    body = bytes([0, 0, 0, 0, 0, 0, 1, typ]) + sub + payload
    body = bytes([len(body)]) + body[1:]
    return b"\xff\xff" + body + bytes([sum(body) & 0xFF])


class HaierModule:
    """Dongle client. Every operation is a short, separate connection (the dongle serves one at a time)."""

    def __init__(self, host: str) -> None:
        self.host = host
        self._lock = asyncio.Lock()

    async def status(self) -> HaierState:
        async with self._lock:
            reader, writer, state = await self._open()
            writer.close()
            return state

    async def power_off(self) -> HaierState:
        return await self._simple(b"\x4d\x03")

    async def power_on(self) -> HaierState:
        return await self._simple(b"\x4d\x02")

    async def control(self, *, mode: str | None = None, fan: str | None = None,
                      swing: str | None = None, temperature: float | None = None) -> HaierState:
        async with self._lock:
            reader, writer, state = await self._open()
            try:
                if mode is not None and not state.power:
                    # the control frame alone does not power the AC on: send POWER ON first
                    self._send(writer, state.mac, _frame(0x01, b"\x4d\x02"))
                    state = await self._read_status(reader, 3.0) or state
                    await asyncio.sleep(0.5)
                p = bytearray(state.raw)
                p[14 - 10] = 0x00
                if mode is not None:
                    p[21 - 10] = MODES.index(mode)
                    p[27 - 10] |= 0x01
                    if mode == "fan_only" and p[23 - 10] == 3:  # fan-only has no auto speed
                        p[23 - 10] = 2
                if fan is not None:
                    p[23 - 10] = FANS.index(fan)
                if swing is not None:
                    # verified on the unit: s25 0 = still, 1 = up-down; s29 0x11 = fixed fully down
                    p[25 - 10] = 1 if swing == "vertical" else 0
                    p[29 - 10] = (p[29 - 10] & ~0x19) | (0x11 if swing == "max_down" else 0)
                if temperature is not None:
                    p[33 - 10] = max(16, min(30, round(temperature))) - 16
                self._send(writer, state.mac, _frame(0x01, b"\x4d\x5f", bytes(p)))
                return await self._read_status(reader, 3.0) or state
            finally:
                writer.close()

    async def _simple(self, sub: bytes) -> HaierState:
        async with self._lock:
            reader, writer, state = await self._open()
            try:
                self._send(writer, state.mac, _frame(0x01, sub))
                return await self._read_status(reader, 3.0) or state
            finally:
                writer.close()

    async def _open(self):
        try:
            reader, writer = await asyncio.wait_for(asyncio.open_connection(self.host, PORT), 5)
        except (OSError, asyncio.TimeoutError) as err:
            raise HaierError(f"cannot connect to {self.host}: {err}") from err
        self._buf = b""
        self._mac = None
        state = await self._read_status(reader, 3.0)
        if state is None and self._mac is not None:
            self._send(writer, self._mac, _frame(0x01, b"\x4d\x01"))
            state = await self._read_status(reader, 3.0)
        if state is None:
            writer.close()
            raise HaierError("the AC is not responding")
        return reader, writer, state

    @staticmethod
    def _send(writer, mac: str, h: bytes) -> None:
        env = b"\x00\x00\x27\x14" + b"\x00" * 36 + mac.encode() + b"\x00" * 27 + bytes([len(h)]) + h
        writer.write(env)

    async def _read_status(self, reader, timeout: float) -> HaierState | None:
        loop = asyncio.get_running_loop()
        end = loop.time() + timeout
        found = None
        while True:
            while len(self._buf) >= HDR and len(self._buf) >= HDR + self._buf[79]:
                total = HDR + self._buf[79]
                f, self._buf = self._buf[:total], self._buf[total:]
                if self._mac is None:
                    self._mac = f[40:52].decode(errors="ignore")
                h = f[HDR:]
                if len(h) >= 37 and h[0:2] == b"\xff\xff" and h[2] == 0x22 \
                        and sum(h[2:2 + h[2]]) & 0xFF == h[2 + h[2]]:
                    found = HaierState(raw=bytes(h[12:36]), mac=self._mac)
            if found:
                return found
            left = end - loop.time()
            if left <= 0:
                return None
            try:
                data = await asyncio.wait_for(reader.read(2048), left)
            except asyncio.TimeoutError:
                return None
            if not data:
                return None
            self._buf += data
