// NimbusKey — `licensing` Edge Function: device-scoped session tokens.
//
// Source: SRS v1.1 §8.3 (Authentication — "Device-scoped tokens are
// short-lived JWTs (15-minute expiry)"), §9.6 (License Validation —
// re-validated server-side on every request, not just at issuance).
//
// DEVIATION (flagged, not silent): SRS §8.3 describes these tokens as
// "issued and signed by Supabase Authentication (RS256)." Wiring devices
// into Supabase Authentication as a first-class identity (custom claims,
// admin-API user creation, etc.) is a real design decision not specified
// anywhere in the PRD/SRS, and current Supabase projects sign with
// asymmetric keys that aren't straightforwardly mintable from an Edge
// Function without that design. This implementation instead self-issues a
// short-lived (15-minute, matching §8.3's TTL) HS256 JWT signed with a new
// Edge Function secret (`DEVICE_SESSION_JWT_SECRET`, must be set — never
// in source control), verified server-side on every /status and
// /heartbeat call (satisfying §9.6's "re-validated on every request, not
// just at token issuance"). Supabase Authentication itself is not
// involved in issuing or verifying it. See the phase writeup.

import { create, verify, getNumericDate, type Header, type Payload } from "djwt";

const ALG = "HS256";

async function importKey(secret: string): Promise<CryptoKey> {
  return await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign", "verify"],
  );
}

export interface DeviceTokenClaims {
  deviceId: string;
  organizationId: string;
  state: string;
}

/** Issues a device-scoped session token. Throws if
 * `DEVICE_SESSION_JWT_SECRET` is not configured — callers must not
 * silently issue an unsigned or weakly-signed token. */
export async function issueDeviceSessionToken(
  claims: DeviceTokenClaims,
  ttlSeconds: number,
): Promise<string> {
  const secret = Deno.env.get("DEVICE_SESSION_JWT_SECRET");
  if (!secret) {
    throw new Error("DEVICE_SESSION_JWT_SECRET is not configured.");
  }
  const key = await importKey(secret);
  const header: Header = { alg: ALG, typ: "JWT" };
  const payload: Payload = {
    deviceId: claims.deviceId,
    organizationId: claims.organizationId,
    state: claims.state,
    exp: getNumericDate(ttlSeconds),
  };
  return await create(header, payload, key);
}

/** Verifies a device-scoped session token's signature and expiry.
 * Returns `null` on any failure (missing secret, bad signature, expired,
 * malformed claims) — callers treat `null` as 401 UNAUTHENTICATED. */
export async function verifyDeviceSessionToken(
  token: string,
): Promise<DeviceTokenClaims | null> {
  const secret = Deno.env.get("DEVICE_SESSION_JWT_SECRET");
  if (!secret) return null;

  const key = await importKey(secret);
  try {
    const payload = await verify(token, key);
    if (
      typeof payload.deviceId !== "string" ||
      typeof payload.organizationId !== "string" ||
      typeof payload.state !== "string"
    ) {
      return null;
    }
    return {
      deviceId: payload.deviceId,
      organizationId: payload.organizationId,
      state: payload.state,
    };
  } catch {
    // djwt throws on bad signature, malformed token, or expired `exp`.
    return null;
  }
}

/** Extracts the bearer token from an `Authorization: Bearer <token>`
 * header, or `null` if absent/malformed. */
export function extractBearerToken(req: Request): string | null {
  const header = req.headers.get("authorization") ?? req.headers.get("Authorization");
  if (!header) return null;
  const match = header.match(/^Bearer\s+(.+)$/i);
  return match ? match[1].trim() : null;
}
