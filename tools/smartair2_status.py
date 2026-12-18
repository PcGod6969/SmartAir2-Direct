#!/usr/bin/env python3
"""Read-only status dump for a Haier KZW-W002 dongle (SmartAir2 over TCP 56800).

Usage:
    python tools/smartair2_status.py <dongle-ip>         # decoded state
    python tools/smartair2_status.py <dongle-ip> --raw   # also the s10..s33 payload bytes

It only opens a connection and reads the status frame the dongle sends; it never sends a
control command, so it is safe to run while mapping an unknown unit. Needs Python 3.10+,
no third-party packages. Reuses the protocol code of the Home Assistant integration.
"""
from __future__ import annotations

import argparse
import asyncio
import importlib.util
import pathlib
import sys

_PROTO = pathlib.Path(__file__).resolve().parent.parent / "custom_components" / "haier_kzw" / "protocol.py"
_spec = importlib.util.spec_from_file_location("smartair2_protocol", _PROTO)
protocol = importlib.util.module_from_spec(_spec)
sys.modules[_spec.name] = protocol  # dataclasses look the module up while the class is built
_spec.loader.exec_module(protocol)


async def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("host", help="IP address of the dongle")
    ap.add_argument("--raw", action="store_true", help="print the payload bytes s10..s33")
    args = ap.parse_args()

    try:
        st = await protocol.HaierModule(args.host).status()
    except protocol.HaierError as err:
        print(f"error: {err}", file=sys.stderr)
        return 1

    print(f"power        {'on' if st.power else 'off'}")
    print(f"mode         {st.mode}")
    print(f"fan          {st.fan}")
    print(f"louver       {st.swing}")
    print(f"room temp    {st.room_temperature} C")
    print(f"target temp  {st.target_temperature} C")
    if args.raw:
        print()
        for i, b in enumerate(st.raw):
            print(f"s{i + 10:02d}  0x{b:02x}  {b:3d}  {b:08b}")
    return 0


if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
