// NimbusKey — `licensing` Edge Function: device_capacity pool management.
//
// MODIFIED (Phase 6 — Admin Endpoints): logic moved to
// `_shared/capacity.ts` so `licensing` (reserves a slot on redeem) and
// `admin-audit` (releases a slot on revoke) share one implementation —
// a prior per-function copy risked the reservation/release mechanics
// drifting out of sync. Public API unchanged: redeem.ts's existing
// `import { reserveCapacitySlot, releaseCapacitySlot } from "./capacity.ts"`
// needs no changes.
//
// Source: SRS v1.1 §9.13 (Capacity Pool Management), §9.11.

export { reserveCapacitySlot, releaseCapacitySlot } from "../_shared/capacity.ts";
export type { CapacityReservationResult } from "../_shared/capacity.ts";
