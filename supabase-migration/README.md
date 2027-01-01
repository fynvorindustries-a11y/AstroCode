# Proper migration: old avero server → Supabase `store-api`

Players keep their username, premium status, capes and granted AP. Passwords
cannot be migrated (only hashes exist on the old server), so each imported
account gets a unique temporary password; the player changes it at first
login (Accounts page → change password, or Forgot password).

## Steps

1. **Export the old users (no passwords).** From the old server's database or
   admin panel, export a CSV with as many of these columns as you have:
   `username, email, premium, disabled, is_admin, granted_ap,
   minecraft_username, cape_equipped, entitlements, created_at, last_login_at`
   (`old-export-template.csv` shows the format; `entitlements` is a
   `;`-separated list of cape/cosmetic ids). **Do not include any password or
   password-hash column** — it is not needed and must not be shared.

   **Verified for this project (2026-12-28):** the old avero users live in the
   `avero_kv` table (`coll='users'`, 10 rows; cape data in `profileMeta` /
   `equipped` / `entitlements` rows keyed by the same id; `passwordHash` is
   deliberately skipped). Run `export-from-avero-kv.sql` in the SQL Editor and
   download the result as CSV. Premium was never stored by the old backend —
   set `premium=true` by hand in the CSV for your premium players (and
   `granted_ap` if applicable) before converting.

2. **Convert locally.**
   ```
   python3 convert_export.py your-old-export.csv ./
   ```
   Produces `import-payload.json` (for the import endpoint) and
   `temp-passwords.csv` (PRIVATE — DM each player their own temporary
   password, then delete the file). ZealousSL / DCdoctorSL / admin15@astro.lk
   are auto-flagged as admins.

3. **Builder deploys Phase 2.** Give your builder AI `builder-prompt.md`
   (attach `StoreApi.java` from the launcher repo). This adds the missing
   routes (capes, wardrobe, checkout, leaderboard, forgot/reset/verify) and
   the admin-only `POST /admin/import-users` endpoint. Preferred: let the
   builder deploy the endpoint, but run the import yourself (step 4) so the
   payload with temporary passwords never leaves your PC.

4. **Run the import yourself.** Log in via curl file method to get an
   `accessToken`, then (keeping the token only in your PowerShell variable —
   never paste it in chat):
   ```powershell
   curl.exe -si -X POST "https://rzgojdzvscarhytixszk.supabase.co/functions/v1/store-api/admin/import-users" -H "Authorization: Bearer $tok" -H "Content-Type: application/json" --data-binary "@import-payload.json"
   ```
   Expect `{created: N, updated: N, failed: []}`. Re-running is safe (idempotent).

5. **Hand over to players.** DM each player their temporary password +
   "sign in, then change your password straight away". Un-check the accounts
   in the launcher Admin page to confirm counts/premium flags look right.

6. **Only then cut over.** Announce the switch, then point players at
   Supabase (`ASTRO_STORE_API` in the production build). Keep the avero
   env-var rollback ready until the new server has run cleanly for a while.
   Also change the seeded `admin15` password (`Admin123` was shared in chat).

## Files

- `convert_export.py` — old CSV → import payload + temp passwords (stdlib only)
- `old-export-template.csv` — expected export format (fake example rows)
- `builder-prompt.md` — copy-paste prompt for the Supabase builder AI
