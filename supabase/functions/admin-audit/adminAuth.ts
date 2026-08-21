// NimbusKey — `admin-audit` Edge Function: administrator authentication
// & authorization.
//
// Source: SRS v1.1 §10.1 (Admin Dashboard Authentication — "issued by
// Supabase Authentication, issuing a session JWT"), §10.2 (Roles and
// Permissions), §11.6 (admin_users), §12.5 ("additionally scoped to the
// caller's organization_id — an admin can never act on another
// organization's devices").
//
// Admin identity comes from real Supabase Authentication user sessions —
// unlike `licensing`'s device-scoped tokens (self-issued HS256, see
// licensing/auth.ts's header note), admin callers authenticate as
// genuine Supabase Auth users, and this function verifies their bearer
// token via `supabase.auth.getUser(token)`, then cross-references the
// authenticated user's email against `admin_users` (SRS §11.6) to
// resolve role and organization scope. No custom JWT signing/verification
// is needed here because Supabase Authentication already issues and can
// verify these tokens itself — this is the literal SRS §10.1 mechanism,
// not a deviation.
//
// Every endpoint in this function requires at minimum the ADMIN role
// (SRS §12.5's table lists "Min Role: ADMIN" for every mutating device
// endpoint) — AUDITOR (read-only) never satisfies these checks, and
// SUPER_ADMIN satisfies them because SRS §10.2 defines it as
// "All [ADMIN] actions... plus role assignment."

import type { SupabaseClient } from "@supabase/supabase-js";

export type AdminRole = "SUPER_ADMIN" | "ADMIN" | "AUDITOR";

const ROLE_RANK: Record<AdminRole, number> = {
  AUDITOR: 0,
  ADMIN: 1,
  SUPER_ADMIN: 2,
};

export interface AdminIdentity {
  adminId: string;
  organizationId: string;
  role: AdminRole;
  email: string;
}

export type AdminAuthResult =
  | { ok: true; admin: AdminIdentity }
  | {
    ok: false;
    code: "UNAUTHENTICATED" | "FORBIDDEN";
    message: string;
    status: 401 | 403;
  };

function extractBearerToken(req: Request): string | null {
  const header = req.headers.get("authorization") ?? req.headers.get("Authorization");
  if (!header) return null;
  const match = header.match(/^Bearer\s+(.+)$/i);
  return match ? match[1].trim() : null;
}

/**
 * Resolves the calling administrator's identity and enforces the minimum
 * role required for an endpoint. Every caller of this function must
 * short-circuit on `ok: false` and return the mapped error response —
 * see approve.ts etc. for the pattern.
 */
export async function requireAdmin(
  supabase: SupabaseClient,
  req: Request,
  minRole: AdminRole,
): Promise<AdminAuthResult> {
  const token = extractBearerToken(req);
  if (!token) {
    return { ok: false, code: "UNAUTHENTICATED", message: "Missing bearer token.", status: 401 };
  }

  const { data: userData, error: userError } = await supabase.auth.getUser(token);
  if (userError || !userData?.user?.email) {
    return {
      ok: false,
      code: "UNAUTHENTICATED",
      message: "Invalid or expired admin session token.",
      status: 401,
    };
  }

  const email = userData.user.email;

  const { data: adminRow, error: adminError } = await supabase
    .from("admin_users")
    .select("id, organization_id, email, role, disabled")
    .eq("email", email)
    .maybeSingle();

  if (adminError) {
    return {
      ok: false,
      code: "FORBIDDEN",
      message: "Could not verify administrator record.",
      status: 403,
    };
  }

  if (!adminRow || adminRow.disabled) {
    return {
      ok: false,
      code: "FORBIDDEN",
      message: "This account is not an active NimbusKey administrator.",
      status: 403,
    };
  }

  const role = adminRow.role as AdminRole;
  if (ROLE_RANK[role] < ROLE_RANK[minRole]) {
    return {
      ok: false,
      code: "FORBIDDEN",
      message: `This action requires the ${minRole} role or higher.`,
      status: 403,
    };
  }

  return {
    ok: true,
    admin: {
      adminId: adminRow.id,
      organizationId: adminRow.organization_id,
      role,
      email: adminRow.email,
    },
  };
}
