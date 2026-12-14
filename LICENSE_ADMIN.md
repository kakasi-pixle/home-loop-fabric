# License administration

The active list is `licenses/active.json`. Do not edit it manually; use the signed management script.

## Keep the private key safe
`license-private.pem` is the owner signing key. It is not stored in this repository and must never be committed, put inside the JAR, or shared with users. Keep a secure backup. The mod contains only its matching public key.

## Requirements
Python 3.10+ and OpenSSL 3.x.

## Add a key
Place `manage_licenses.py` and `license-private.pem` in your Codespace, then run from the repository root:

```bash
python manage_licenses.py add --private-key license-private.pem --days 0
```

Use `--days 30` for a 30-day key or `--count 5` to create five keys. The generated access key is printed once; save it and share it privately.

## List and revoke

```bash
python manage_licenses.py list
python manage_licenses.py remove --private-key license-private.pem --id LICENSE-ID
```

After add/remove, publish the signed list:

```bash
git add licenses/active.json
git commit -m "Update el_eswad access keys"
git push
```

The client checks every 30 seconds. Once GitHub serves the updated list, removed keys are locked out. CDN/network delays mean revocation is not an instantaneous push notification.
