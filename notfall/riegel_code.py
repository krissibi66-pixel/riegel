#!/usr/bin/env python3
"""Berechnet den Notfallcode für Riegel.

Aufruf:  python3 riegel_code.py <Anfrage-Nummer> [Schlüssel oder Datei]
Ohne zweite Angabe liest das Skript den Schlüssel aus «notfallschluessel.txt».
"""
import hashlib
import hmac
import os
import re
import sys


def code(secret_hex: str, request: str) -> str:
    secret = re.sub(r"[^0-9a-fA-F]", "", secret_hex)
    number = re.sub(r"\D", "", request)
    if len(secret) != 64:
        raise ValueError("Der Schlüssel muss 64 Zeichen haben (0-9, a-f).")
    if len(number) != 8:
        raise ValueError("Die Anfrage-Nummer muss 8 Ziffern haben.")
    digest = hmac.new(bytes.fromhex(secret), f"RIEGEL-NOTFALL:{number}".encode(), hashlib.sha256).digest()
    return f"{int.from_bytes(digest[:8], 'big') % 100_000_000:08d}"


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    here = os.path.dirname(os.path.abspath(__file__))
    source = sys.argv[2] if len(sys.argv) > 2 else os.path.join(here, "notfallschluessel.txt")
    if os.path.exists(source):
        with open(source, encoding="utf-8") as f:
            source = f.read()
    try:
        c = code(source, sys.argv[1])
    except ValueError as e:
        print(f"Fehler: {e}")
        return 1
    print(f"{c[:4]} {c[4:]}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
