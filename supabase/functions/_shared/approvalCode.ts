// NimbusKey — shared approval-code hashing & generation.
//
// Source: SRS v1.1 §9.5 (Approval Code Design — "server-generated,
// 10-character, base32 (Crockford alphabet, avoiding ambiguous
// characters), single-use ... stored server-side only as a salted hash
// (never plaintext at rest)").
//
// Shared between `licensing` (verifies a submitted code on redeem, via
// licensing/crypto.ts) and `admin-audit` (issues new codes on
// approve/reactivate) so both functions hash identically — see
// licensing/crypto.ts's header note for why this was extracted here
// rather than left duplicated per-function.
//
// DEVIATION (flagged): "salted hash" in SRS §9.5 is implemented here as a
// keyed hash (HMAC-SHA256 with a server-only secret,
// `APPROVAL_CODE_HASH_SECRET`) rather than a per-row random salt. A
// per-row random salt is not compatible with this codebase's lookup
// pattern (`licensing/redeem.ts` finds a code via an exact
// `.eq("code_hash", codeHash)` equality match, which requires a
// deterministic hash for a given plaintext) unless lookups instead
// fetched every ISSUED row for a device and ran a per-row verify — a
// materially different, slower query pattern not used elsewhere in this
// codebase. A keyed hash still means a stolen `approval_codes` table
// alone cannot be used to derive plaintext codes without the secret,
// which is the security property SRS §9.5 and §9.1a are protecting.
// `APPROVAL_CODE_HASH_SECRET` must be set as an Edge Function secret
// before deploying either `licensing` or `admin-audit` — never committed
// to source control.

const ALG_NAME = "HMAC";
const HASH_NAME = "SHA-256";

// SRS §9.5: 10-character, Crockford base32, avoiding ambiguous characters
// (no I, L, O, U) — the exact same alphabet `licensing/redeem.ts`
// validates submitted codes against via APPROVAL_CODE_PATTERN
// (`/^[0-9A-HJKMNP-TV-Z]{10}$/`).
const CROCKFORD_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
const CODE_LENGTH = 10;

async function importHashKey(secret: string): Promise<CryptoKey> {
  return await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(secret),
    { name: ALG_NAME, hash: HASH_NAME },
    false,
    ["sign"],
  );
}

/**
 * Hashes an approval code with the server-only `APPROVAL_CODE_HASH_SECRET`
 * pepper. Throws if the secret is not configured — callers must not
 * silently hash with a missing/empty key (mirrors `licensing/auth.ts`'s
 * treatment of `DEVICE_SESSION_JWT_SECRET`).
 */
export async function hashApprovalCode(code: string): Promise<string> {
  const secret = Deno.env.get("APPROVAL_CODE_HASH_SECRET");
  if (!secret) {
    throw new Error("APPROVAL_CODE_HASH_SECRET is not configured.");
  }
  const key = await importHashKey(secret);
  const signature = await crypto.subtle.sign(
    ALG_NAME,
    key,
    new TextEncoder().encode(code),
  );
  return Array.from(new Uint8Array(signature))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

/**
 * Generates a new, cryptographically random 10-character Crockford
 * base32 approval code (SRS §9.5). Only ever handed to the caller once
 * (the admin-facing response body) — never persisted in plaintext;
 * callers must persist `hashApprovalCode(code)`'s output instead.
 */
export function generateApprovalCode(): string {
  const bytes = new Uint8Array(CODE_LENGTH);
  crypto.getRandomValues(bytes);
  let code = "";
  for (let i = 0; i < CODE_LENGTH; i++) {
    code += CROCKFORD_ALPHABET[bytes[i] % CROCKFORD_ALPHABET.length];
  }
  return code;
}
