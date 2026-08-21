// NimbusKey — `admin-audit` Edge Function: shared device-transition and
// audit-log recording helpers.
//
// Source: SRS v1.1 §9.3 (Authorization State Machine — "All state
// transitions are recorded as immutable rows in device_state_transitions"),
// §11.4, §11.7, §12.5 ("writes exactly one audit_log row ... and one
// device_state_transitions row where applicable, in the same database
// transaction as the state change itself — never as an eventually-
// consistent side effect").
//
// DEVIATION (flagged): the Supabase JS client used by this Edge Function
// does not expose multi-statement transactions, so the state-change
// UPDATE, the device_state_transitions INSERT, and the audit_log INSERT
// are three sequential calls rather than one atomic transaction. This is
// the same compensating-write pattern already used by
// `licensing/redeem.ts` (see that file's header note), not a new
// deviation introduced here. Every handler in this function performs the
// state-change UPDATE first, guarded by a `.eq("state", <state it read>)`
// optimistic-concurrency check so it can only succeed once — only then
// does it record history — so in the event of a crash between steps, the
// worst case is a state change with a missing/delayed history row
// (surfaced via console.error below), never a history row for a state
// change that didn't happen. A true single-transaction implementation
// would require a Postgres RPC (stored procedure), which is a
// schema-layer change out of scope for a "TypeScript Edge Function files
// only" deliverable — flagged as a candidate follow-up rather than
// silently introduced here.

import type { SupabaseClient } from "@supabase/supabase-js";

export type ActorType = "ADMIN" | "SYSTEM" | "USER";

export interface RecordTransitionInput {
  deviceId: string;
  fromState: string | null;
  toState: string;
  actorType: ActorType;
  actorId: string | null;
  reason: string;
}

/** Inserts a `device_state_transitions` row (SRS §11.4). Failures are
 * logged, not thrown — a history-write failure must never roll back or
 * mask an already-committed state change to the caller. */
export async function recordTransition(
  supabase: SupabaseClient,
  input: RecordTransitionInput,
): Promise<void> {
  const { error } = await supabase.from("device_state_transitions").insert({
    device_id: input.deviceId,
    from_state: input.fromState,
    to_state: input.toState,
    actor_type: input.actorType,
    actor_id: input.actorId,
    reason: input.reason,
  });
  if (error) {
    console.error(
      `admin-audit: failed to record device_state_transitions row for device ${input.deviceId}:`,
      error,
    );
  }
}

export interface RecordAuditLogInput {
  organizationId: string;
  actorAdminId: string;
  action: string;
  targetDeviceId: string | null;
  metadata?: Record<string, unknown>;
}

/** Inserts an `audit_log` row (SRS §11.7, §17.6). Failures are logged,
 * not thrown — see `recordTransition`'s note; the same reasoning applies. */
export async function recordAuditLog(
  supabase: SupabaseClient,
  input: RecordAuditLogInput,
): Promise<void> {
  const { error } = await supabase.from("audit_log").insert({
    organization_id: input.organizationId,
    actor_admin_id: input.actorAdminId,
    action: input.action,
    target_device_id: input.targetDeviceId,
    metadata: input.metadata ?? null,
  });
  if (error) {
    console.error(
      `admin-audit: failed to record audit_log row (action=${input.action}, ` +
        `device=${input.targetDeviceId}):`,
      error,
    );
  }
}
