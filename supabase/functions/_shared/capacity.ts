// NimbusKey — shared device_capacity pool management.
//
// Source: SRS v1.1 §9.13 (Capacity Pool Management), §9.11 (row-level
// locking intent — "uses a row-level SELECT ... FOR UPDATE on the
// organization's capacity counter during approval, preventing a race
// condition where two simultaneous approvals both succeed past the
// capacity limit").
//
// DEVIATION (flagged): the Supabase JS client used by Edge Functions does
// not expose `SELECT ... FOR UPDATE`. This implementation instead uses
// optimistic concurrency — compare-and-swap on `consumed_slots` via an
// `.eq()` guard against the previously-read value, retried a bounded
// number of times on contention — to achieve the same "two simultaneous
// approvals cannot both succeed past the limit" guarantee without
// row-level locking. A losing writer's UPDATE simply matches zero rows
// and retries against a freshly-read value, rather than blocking. A true
// `SELECT ... FOR UPDATE` would require a Postgres RPC (stored
// procedure), which is a schema-layer change out of scope here.
//
// Shared between `licensing` (reserves a slot on redeem, via
// licensing/capacity.ts) and `admin-audit` (releases a slot on
// revoke/delete) — see licensing/capacity.ts's header note for why this
// was extracted here rather than left duplicated per-function.

import type { SupabaseClient } from "@supabase/supabase-js";

export type CapacityReservationResult =
  | { ok: true }
  | { ok: false; reason: "EXHAUSTED" | "NO_CAPACITY_RECORD" | "ERROR"; message: string };

const MAX_CAS_ATTEMPTS = 3;

interface CapacityRow {
  organization_id: string;
  total_slots: number;
  consumed_slots: number;
}

async function readCapacityRow(
  supabase: SupabaseClient,
  organizationId: string,
): Promise<{ row: CapacityRow | null; error: string | null }> {
  const { data, error } = await supabase
    .from("device_capacity")
    .select("organization_id, total_slots, consumed_slots")
    .eq("organization_id", organizationId)
    .maybeSingle();

  if (error) return { row: null, error: error.message };
  return { row: data as CapacityRow | null, error: null };
}

/**
 * Atomically increments `consumed_slots` for an organization if, and only
 * if, doing so would not exceed `total_slots` (SRS §9.13). Called by
 * `licensing/redeem.ts` before a code is consumed (SRS §9.13, §12.2 423
 * DEVICE_LOCKED_CAPACITY).
 */
export async function reserveCapacitySlot(
  supabase: SupabaseClient,
  organizationId: string,
): Promise<CapacityReservationResult> {
  for (let attempt = 0; attempt < MAX_CAS_ATTEMPTS; attempt++) {
    const { row, error } = await readCapacityRow(supabase, organizationId);
    if (error) return { ok: false, reason: "ERROR", message: error };
    if (!row) {
      return {
        ok: false,
        reason: "NO_CAPACITY_RECORD",
        message: `No device_capacity row exists for organization ${organizationId}.`,
      };
    }
    if (row.consumed_slots >= row.total_slots) {
      return {
        ok: false,
        reason: "EXHAUSTED",
        message: "Organization's device capacity is exhausted.",
      };
    }

    const { data: updatedRows, error: updateError } = await supabase
      .from("device_capacity")
      .update({ consumed_slots: row.consumed_slots + 1, updated_at: new Date().toISOString() })
      .eq("organization_id", organizationId)
      .eq("consumed_slots", row.consumed_slots)
      .select("organization_id");

    if (updateError) return { ok: false, reason: "ERROR", message: updateError.message };
    if (updatedRows && updatedRows.length > 0) {
      return { ok: true };
    }
    // Lost the compare-and-swap race — another writer changed
    // consumed_slots between our read and update. Retry against a fresh
    // read rather than failing the caller outright.
  }

  return {
    ok: false,
    reason: "ERROR",
    message:
      `Could not reserve a capacity slot for organization ${organizationId} after ` +
      `${MAX_CAS_ATTEMPTS} attempts (high contention).`,
  };
}

/**
 * Atomically decrements `consumed_slots` for an organization, floored at
 * 0 (SRS §9.13 — REVOKED devices free capacity; DISABLED devices do not,
 * per the Engineering Decision in that section — callers must only
 * invoke this for states that actually released a slot). Safe to call as
 * a best-effort compensating action; callers are not required to check
 * the result (mirroring `licensing/redeem.ts`'s existing fire-and-forget
 * usage of this function's predecessor).
 */
export async function releaseCapacitySlot(
  supabase: SupabaseClient,
  organizationId: string,
): Promise<CapacityReservationResult> {
  for (let attempt = 0; attempt < MAX_CAS_ATTEMPTS; attempt++) {
    const { row, error } = await readCapacityRow(supabase, organizationId);
    if (error) return { ok: false, reason: "ERROR", message: error };
    if (!row) {
      return {
        ok: false,
        reason: "NO_CAPACITY_RECORD",
        message: `No device_capacity row exists for organization ${organizationId}.`,
      };
    }
    if (row.consumed_slots <= 0) {
      // Already at floor — nothing to release, not an error.
      return { ok: true };
    }

    const { data: updatedRows, error: updateError } = await supabase
      .from("device_capacity")
      .update({ consumed_slots: row.consumed_slots - 1, updated_at: new Date().toISOString() })
      .eq("organization_id", organizationId)
      .eq("consumed_slots", row.consumed_slots)
      .select("organization_id");

    if (updateError) return { ok: false, reason: "ERROR", message: updateError.message };
    if (updatedRows && updatedRows.length > 0) {
      return { ok: true };
    }
  }

  return {
    ok: false,
    reason: "ERROR",
    message:
      `Could not release a capacity slot for organization ${organizationId} after ` +
      `${MAX_CAS_ATTEMPTS} attempts (high contention).`,
  };
}
