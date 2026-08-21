// NimbusKey — `licensing` Edge Function shared types.
//
// Source: SRS v1.1 §12.2 (Device Endpoints), §11.3 (devices),
// §11.4 (device_state_transitions), §11.5 (approval_codes).

export interface ErrorEnvelope {
  error: {
    code: string;
    message: string;
    correlationId: string;
  };
}

// ---------------------------------------------------------------------------
// POST /devices/register
// ---------------------------------------------------------------------------

/**
 * `organizationId` is NOT part of SRS §12.2's literal documented request
 * shape (`{ deviceModel, osVersion, appVersion }`). It is required here as
 * a pragmatic, explicitly-flagged addition — see index.ts's header note
 * and the phase writeup delivered alongside this code.
 */
export interface RegisterRequestBody {
  deviceModel?: unknown;
  osVersion?: unknown;
  appVersion?: unknown;
  organizationId?: unknown;
}

export interface RegisterResponseDto {
  deviceId: string;
  state: "PENDING";
}

// ---------------------------------------------------------------------------
// POST /devices/{deviceId}/redeem
// ---------------------------------------------------------------------------

export interface RedeemRequestBody {
  approvalCode?: unknown;
}

export interface RedeemResponseDto {
  state: "ACTIVE";
  sessionToken: string;
  expiresIn: number;
}

// ---------------------------------------------------------------------------
// GET /devices/{deviceId}/status
// ---------------------------------------------------------------------------

export interface StatusResponseDto {
  state: string;
  lastSyncAt: string | null;
  entitlementReason: string | null;
}

// ---------------------------------------------------------------------------
// DB row shapes (SRS §11.3–§11.5)
// ---------------------------------------------------------------------------

export interface DeviceRow {
  id: string;
  organization_id: string;
  device_model: string | null;
  os_version: string | null;
  app_version: string | null;
  requesting_user_ref: string | null;
  state: "PENDING" | "ACTIVE" | "REJECTED" | "EXPIRED" | "REVOKED" | "DISABLED";
  entitlement_reason: string | null;
  registered_at: string;
  last_seen_at: string | null;
}

export interface ApprovalCodeRow {
  id: string;
  device_id: string;
  code_hash: string;
  status: "ISSUED" | "REDEEMED" | "EXPIRED" | "VOID";
  issued_at: string;
  expires_at: string;
  redeemed_at: string | null;
}
