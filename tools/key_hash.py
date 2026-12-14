#!/usr/bin/env python3
import hashlib
import re
import sys


def normalize(code: str) -> str:
    return re.sub(r"[^A-Z0-9]", "", code.upper())


def main() -> int:
    if len(sys.argv) != 2:
        print('Usage: python tools/key_hash.py "ACCESS-CODE"', file=sys.stderr)
        return 2

    code = normalize(sys.argv[1])
    if not code:
        print("Error: access code is empty.", file=sys.stderr)
        return 2

    digest = hashlib.sha256(code.encode("utf-8")).hexdigest()
    print(digest)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
