// NimbusKey — `admin-audit` Edge Function shared types.
//
// Source: SRS v1.1 §11.3 (devices), §12.5 (Admin Endpoints).

export const UUID_PATTERN =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

export type DeviceState =
  | "PENDING"
  | "ACTIVE"
  | "REJECTED"
  | "EXPIRED"
  | "REVOKED"
  | "DISABLED";

export interface DeviceRow {
  id: string;
  organization_id: string;
  device_model: string | null;
  os_version: string | null;
  app_version: string | null;
  requesting_user_ref: string | null;
  state: DeviceState;
  entitlement_reason: string | null;
  registered_at: string;
  last_seen_at: string | null;
}

export interface DeviceActionResponseDto {
  deviceId: string;
  state: DeviceState;
}

export interface DeviceActionWithCodeResponseDto extends DeviceActionResponseDto {
  approvalCode: string;
  expiresAt: string;
}

export interface BulkResultItem {
  deviceId: string;
  success: boolean;
  state?: DeviceState;
  errorCode?: string;
  errorMessage?: string;
}

export interface BulkOperationResponseDto {
  results: BulkResultItem[];
}
