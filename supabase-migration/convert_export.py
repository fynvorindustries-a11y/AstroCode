#!/usr/bin/env python3
"""Convert an old-server (avero) user export CSV into a Supabase import payload.

Reads a CSV export of the old accounts (WITHOUT any password column — passwords
cannot and must not be migrated) and writes:
  * import-payload.json    — POST body for POST /admin/import-users (see builder-prompt.md)
  * temp-passwords.csv     — one unique temporary password per user (PRIVATE: DM each
                             player theirs, then delete the file)

Usage:
    python3 convert_export.py old-export.csv [output-dir]

Recognised columns (case-insensitive, underscores optional):
    username, email, premium, disabled (or suspended/banned), is_admin,
    granted_ap, minecraft_username, cape_equipped, entitlements (or capes/cosmetics,
    separated by ';' or '|'), created_at, last_login_at
Extra columns are ignored. Rows with an invalid/missing username or email, and
later duplicates of a username/email, are skipped and reported.
"""

import csv
import json
import re
import secrets
import string
import sys
from pathlib import Path

ADMIN_USERNAMES = {"zealoussl", "dcdoctorsl"}
ADMIN_EMAILS = {"admin15@astro.lk"}
USERNAME_RE = re.compile(r"^[A-Za-z0-9_]{3,20}$")
EMAIL_RE = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")
TRUE_VALUES = {"1", "true", "yes", "y", "t", "premium", "on"}
FALSE_VALUES = {"0", "false", "no", "n", "f", "", "off"}
NULL_TOKENS = {"null", "none", "nil", "-", "n/a"}


def pick(row, *names):
    """First non-empty value among header variants (headers already normalised)."""
    for name in names:
        value = row.get(name)
        if value is not None and str(value).strip() != "":
            return str(value).strip()
    return ""


def opt(row, *names):
    """Like pick(), but SQL exports often write the text 'null' for empty fields."""
    value = pick(row, *names)
    return None if value.lower() in NULL_TOKENS else (value or None)


def as_bool(value, default=False):
    v = str(value).strip().lower()
    if v in TRUE_VALUES:
        return True
    if v in FALSE_VALUES:
        return default
    return default


def as_int(value):
    try:
        return int(float(str(value).strip() or 0))
    except ValueError:
        return 0


def split_ids(value):
    parts = re.split(r"[;|]", value or "")
    seen, out = set(), []
    for part in parts:
        item = part.strip()
        if item and item.lower() not in NULL_TOKENS and item.lower() not in seen:
            seen.add(item.lower())
            out.append(item)
    return out


def temp_password():
    alphabet = string.ascii_letters + string.digits
    return "Astro-" + "".join(secrets.choice(alphabet) for _ in range(10)) + "!"


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    src = Path(argv[1])
    out_dir = Path(argv[2]) if len(argv) > 2 else Path(".")
    out_dir.mkdir(parents=True, exist_ok=True)

    users, skipped, seen_users, seen_emails = [], [], set(), set()
    with src.open(newline="", encoding="utf-8-sig") as fh:
        reader = csv.DictReader(fh)
        if not reader.fieldnames:
            print(f"ERROR: {src} has no header row")
            return 1
        # Normalise headers: lower-case, spaces -> underscore.
        reader.fieldnames = [re.sub(r"\s+", "_", (h or "").strip().lower()) for h in reader.fieldnames]
        for line_no, raw in enumerate(reader, start=2):
            username = pick(raw, "username", "user", "name")
            email = pick(raw, "email", "email_address")
            if not USERNAME_RE.match(username):
                skipped.append((line_no, f"invalid/missing username {username!r}"))
                continue
            if not EMAIL_RE.match(email):
                skipped.append((line_no, f"invalid/missing email {email!r}"))
                continue
            if username.lower() in seen_users:
                skipped.append((line_no, f"duplicate username {username!r}"))
                continue
            if email.lower() in seen_emails:
                skipped.append((line_no, f"duplicate email {email!r}"))
                continue
            seen_users.add(username.lower())
            seen_emails.add(email.lower())

            is_admin = as_bool(pick(raw, "is_admin", "admin")) or \
                username.lower() in ADMIN_USERNAMES or email.lower() in ADMIN_EMAILS
            users.append({
                "username": username,
                "email": email,
                "premium": as_bool(pick(raw, "premium", "is_premium")),
                "disabled": as_bool(pick(raw, "disabled", "is_disabled", "suspended", "banned")),
                "isAdmin": is_admin,
                "grantedAp": as_int(pick(raw, "granted_ap", "grantedap", "ap")),
                "minecraftUsername": opt(raw, "minecraft_username", "minecraftusername", "mc_username"),
                "capeEquipped": opt(raw, "cape_equipped", "capeequipped", "equipped_cape", "equipped"),
                "entitlements": split_ids(pick(raw, "entitlements", "capes", "cosmetics", "owned_capes", "owned")),
                "createdAt": opt(raw, "created_at", "createdat", "member_since", "join_date"),
                "lastLoginAt": opt(raw, "last_login_at", "lastloginat"),
                "temporaryPassword": temp_password(),
            })

    payload_path = out_dir / "import-payload.json"
    payload_path.write_text(json.dumps({"users": users}, indent=2), encoding="utf-8")

    passwords_path = out_dir / "temp-passwords.csv"
    with passwords_path.open("w", newline="", encoding="utf-8") as fh:
        writer = csv.writer(fh)
        writer.writerow(["username", "email", "temporaryPassword"])
        for user in users:
            writer.writerow([user["username"], user["email"], user["temporaryPassword"]])

    print(f"Converted {len(users)} user(s) -> {payload_path}")
    print(f"Temporary passwords (PRIVATE, DM each player, then delete) -> {passwords_path}")
    print(f"Admins flagged: {sum(1 for u in users if u['isAdmin'])}  "
          f"Premium: {sum(1 for u in users if u['premium'])}  "
          f"Disabled: {sum(1 for u in users if u['disabled'])}  "
          f"With entitlements: {sum(1 for u in users if u['entitlements'])}")
    for line_no, reason in skipped:
        print(f"  skipped line {line_no}: {reason}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
