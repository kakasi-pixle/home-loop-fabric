# Homes Client access-key administration

The only file you need to edit is `keys.txt` in the repository root.

## Important
This repository is public, so do not put real access codes in `keys.txt`. The file stores SHA-256 hashes instead. The mod hashes the code entered by a user and compares it with the lines in that file.

## Add a key
Generate a new code privately, then calculate its hash:

```bash
python tools/key_hash.py "YOUR-NEW-ACCESS-CODE"
```

Copy the printed 64-character hash into a new line in `keys.txt`, then commit and push.

## Revoke a key
Delete its matching hash line from `keys.txt`, then commit and push. The user will be logged out when the mod next checks the list (within 6 hours).

## Delete all access
Delete `keys.txt` or leave it empty, then push. New activations will fail, and active users will be logged out when the next check gets the missing/empty list.
