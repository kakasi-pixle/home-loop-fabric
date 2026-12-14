#!/usr/bin/env python3
"""Manage el_eswad client keys and sign licenses/active.json."""
from __future__ import annotations
import argparse, base64, datetime as dt, hashlib, json, secrets, subprocess, tempfile, uuid
from pathlib import Path

ITERATIONS = 240_000
DEFAULT_MANIFEST = Path("licenses/active.json")

def normalize(code: str) -> str:
    return "".join(c for c in code.upper() if c.isalnum())

def canonical(payload: dict) -> bytes:
    return json.dumps(payload, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")

def load_payload(path: Path) -> dict:
    if not path.exists():
        return {"schema": 1, "updatedAt": "", "licenses": []}
    envelope = json.loads(path.read_text("utf-8"))
    payload = json.loads(base64.b64decode(envelope["payload"], validate=True).decode("utf-8"))
    if payload.get("schema") != 1 or not isinstance(payload.get("licenses"), list):
        raise SystemExit("Unsupported license manifest.")
    return payload

def save_signed(payload: dict, private_key: Path, path: Path) -> None:
    payload["updatedAt"] = dt.datetime.now(dt.timezone.utc).isoformat()
    raw = canonical(payload)
    with tempfile.TemporaryDirectory() as tmp:
        source, signature = Path(tmp)/"payload.bin", Path(tmp)/"signature.bin"
        source.write_bytes(raw)
        subprocess.run(["openssl", "pkeyutl", "-sign", "-inkey", str(private_key),
                        "-rawin", "-in", str(source), "-out", str(signature)], check=True)
        envelope = {"payload": base64.b64encode(raw).decode("ascii"),
                    "signature": base64.b64encode(signature.read_bytes()).decode("ascii")}
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(envelope, indent=2) + "\n", encoding="utf-8")

def make_code() -> str:
    raw = base64.b32encode(secrets.token_bytes(15)).decode("ascii").rstrip("=")
    return "ESWAD-" + "-".join(raw[i:i+4] for i in range(0, len(raw), 4))

def add(args) -> None:
    if args.days < 0 or args.count < 1:
        raise SystemExit("--days must be >= 0 and --count must be >= 1")
    payload = load_payload(args.manifest)
    for _ in range(args.count):
        code, salt = make_code(), secrets.token_bytes(16)
        digest = hashlib.pbkdf2_hmac("sha256", normalize(code).encode(), salt, ITERATIONS, dklen=32)
        expiry = 0 if args.days == 0 else int((dt.datetime.now(dt.timezone.utc)+dt.timedelta(days=args.days)).timestamp()*1000)
        item = {"id": str(uuid.uuid4()), "salt": base64.b64encode(salt).decode("ascii"),
                "hash": base64.b64encode(digest).decode("ascii"), "iterations": ITERATIONS,
                "expiresAt": expiry, "label": args.label}
        payload["licenses"].append(item)
        print(f"ACCESS KEY: {code}\nLICENSE ID: {item['id']}\n")
    save_signed(payload, args.private_key, args.manifest)
    print(f"Signed {args.manifest}. Commit and push it to publish the keys.")

def remove(args) -> None:
    payload = load_payload(args.manifest)
    old = len(payload["licenses"])
    payload["licenses"] = [x for x in payload["licenses"] if x.get("id") != args.id]
    if len(payload["licenses"]) == old:
        raise SystemExit("License ID not found.")
    save_signed(payload, args.private_key, args.manifest)
    print("Key revoked. Commit and push licenses/active.json.")

def listing(args) -> None:
    payload = load_payload(args.manifest)
    now = int(dt.datetime.now(dt.timezone.utc).timestamp()*1000)
    for item in payload["licenses"]:
        end = int(item.get("expiresAt", 0))
        status = "active" if not end or end > now else "expired"
        print(f"{item['id']}  {status}  expires: {end or 'never'}  {item.get('label','')}")
    print("Total:", len(payload["licenses"]))

parser = argparse.ArgumentParser()
parser.add_argument("--manifest", type=Path, default=DEFAULT_MANIFEST)
commands = parser.add_subparsers(dest="command", required=True)
p_add = commands.add_parser("add")
p_add.add_argument("--private-key", type=Path, required=True)
p_add.add_argument("--days", type=int, default=0, help="0 means never expires")
p_add.add_argument("--count", type=int, default=1)
p_add.add_argument("--label", default="")
p_add.set_defaults(func=add)
p_remove = commands.add_parser("remove")
p_remove.add_argument("--private-key", type=Path, required=True)
p_remove.add_argument("--id", required=True)
p_remove.set_defaults(func=remove)
p_list = commands.add_parser("list")
p_list.set_defaults(func=listing)

if __name__ == "__main__":
    args = parser.parse_args()
    if args.command in ("add", "remove") and not args.private_key.is_file():
        raise SystemExit(f"Private key not found: {args.private_key}")
    args.func(args)
