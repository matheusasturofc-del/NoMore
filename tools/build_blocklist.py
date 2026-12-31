#!/usr/bin/env python3
"""Baixa as listas públicas e gera app/src/main/assets/blocklist.bin.

Uso: python3 tools/build_blocklist.py
As fontes vêm de Sources.kt; o formato está documentado em HashList.kt.
"""
import array
import re
import sys
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCES = ROOT / "app/src/main/java/com/nomore/app/core/Sources.kt"
OUTPUT = ROOT / "app/src/main/assets/blocklist.bin"
VALID = re.compile(r"([a-z0-9_-]{1,63}\.)+[a-z0-9-]*[a-z][a-z0-9-]*")


def parse(line):
    text = line.split("#")[0].strip()
    if not text or text[0] == "!":
        return None
    host = text.split()[-1].removeprefix("*.").lower()
    return host if len(host) <= 253 and VALID.fullmatch(host) else None


def fnv_reversed(host):
    h = 0xCBF29CE484222325
    for b in reversed(host.encode()):
        h = ((h ^ b) * 0x100000001B3) & 0xFFFFFFFFFFFFFFFF
    return h - (1 << 64) if h >> 63 else h


def fetch(url):
    request = urllib.request.Request(url, headers={"User-Agent": "NoMore"})
    with urllib.request.urlopen(request, timeout=120) as response:
        text = response.read().decode("utf-8", "ignore")
    return url, {d for d in map(parse, text.splitlines()) if d}


def main():
    urls = re.findall(r'"(https://[^"]+)"', SOURCES.read_text())
    domains = set()
    with ThreadPoolExecutor() as pool:
        for url, found in pool.map(fetch, urls):
            print(f"{len(found):>9}  {url}")
            if not found:
                sys.exit("Fonte vazia; nada foi gravado.")
            domains |= found
    # Um subdomínio é redundante se o domínio pai já está na lista.
    parents = lambda d: (d[i + 1:] for i, c in enumerate(d) if c == ".")
    domains = [d for d in domains if not any(p in domains for p in parents(d))]
    hashes = array.array("q", sorted({fnv_reversed(d) for d in domains}))
    if sys.byteorder == "little":
        hashes.byteswap()
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_bytes(
        b"NMBL" + (1).to_bytes(4, "big") + int(time.time() * 1000).to_bytes(8, "big")
        + len(hashes).to_bytes(4, "big") + hashes.tobytes()
    )
    print(f"{len(hashes):>9}  domínios em {OUTPUT.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
