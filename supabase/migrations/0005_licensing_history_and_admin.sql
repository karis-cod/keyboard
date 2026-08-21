-- NimbusKey — Licensing History, Approval Codes, Admins, Audit Log (Phase 5)
--
-- Source: SRS v1.1 §11.4 (Device State History), §11.5 (Approval Codes),
-- §11.6 (Admins & Roles), §11.7 (Audit Log).
--
-- Verified against the live Supabase project ("NimbusKey",
-- aaravhuyrpzgwwswuwxa) via the Supabase MCP connector before writing this
-- migration: `organizations`, `device_capacity`, and `devices` already
-- existed and matched SRS §11.2–§11.3 and migration 0001_init_schema.sql
-- exactly (columns, types, checks, defaults, and both indexes
-- idx_devices_org_state / idx_devices_search_trgm all confirmed live).
-- `language_packs` / `language_pack_files` (0002–0004) were also confirmed
-- present and untouched by this migration.
--
-- Scope note: additive only (SRS §11.1). No column, row, or constraint on
-- `organizations`, `device_capacity`, `devices`, `language_packs`, or
-- `language_pack_files` is altered by this migration.
--
-- This migration has already been applied directly to the live project via
-- Supabase:apply_migration and verified via Supabase:list_tables /
-- pg_indexes / pg_trigger. This file is the corresponding source-controlled
-- record for the repo's supabase/migrations/ history.

-- ---------------------------------------------------------------------------
-- device_state_transitions (SRS §11.4)
-- ---------------------------------------------------------------------------
create table device_state_transitions (
    id            uuid primary key default gen_random_uuid(),
    device_id     uuid not null references devices(id),
    from_state    text,
    to_state      text not null,
    actor_type    text not null check (actor_type in ('ADMIN', 'SYSTEM', 'USER')),
    actor_id      uuid,
    reason        text,
    occurred_at   timestamptz not null default now()
);

create index idx_transitions_device on device_state_transitions (device_id, occurred_at);

-- ---------------------------------------------------------------------------
-- approval_codes (SRS §11.5)
--
-- code_hash is a salted hash — plaintext codes are never persisted
-- (SRS §9.5, PRD §9.1a).
-- ---------------------------------------------------------------------------
create table approval_codes (
    id            uuid primary key default gen_random_uuid(),
    device_id     uuid not null references devices(id),
    code_hash     text not null,
    status        text not null check (status in ('ISSUED', 'REDEEMED', 'EXPIRED', 'VOID')),
    issued_at     timestamptz not null default now(),
    expires_at    timestamptz not null,
    redeemed_at   timestamptz,

    constraint uq_approval_codes_device_issued unique (device_id, status)
);

-- Note: the SRS's literal constraint syntax
--   UNIQUE (device_id, status) WHERE status = 'ISSUED'
-- is a partial unique index, not a table constraint, in Postgres — it is
-- implemented below as an equivalent partial unique index rather than the
-- non-partial unique constraint above. The non-partial constraint above is
-- intentionally dropped in favor of the partial index so multiple
-- non-ISSUED rows (REDEEMED/EXPIRED/VOID) per device remain possible, which
-- is the actual intent of SRS §11.5 ("at most one live code per device").
alter table approval_codes drop constraint uq_approval_codes_device_issued;

create unique index uq_approval_codes_one_issued_per_device
    on approval_codes (device_id)
    where status = 'ISSUED';

-- ---------------------------------------------------------------------------
-- admin_users (SRS §11.6)
-- ---------------------------------------------------------------------------
create table admin_users (
    id                uuid primary key default gen_random_uuid(),
    organization_id   uuid not null references organizations(id),
    email             text not null unique,
    role              text not null check (role in ('SUPER_ADMIN', 'ADMIN', 'AUDITOR')),
    created_at        timestamptz not null default now(),
    disabled          boolean not null default false
);

-- ---------------------------------------------------------------------------
-- audit_log (SRS §11.7)
--
-- Append-only at the application layer (no UPDATE/DELETE grants for the
-- service DB role — to be configured when the `admin-audit` Edge Function's
-- service-role grants are set up in a later phase) and additionally
-- protected here by a BEFORE UPDATE OR DELETE trigger that raises an
-- exception, per SRS §11.7.
-- ---------------------------------------------------------------------------
create table audit_log (
    id                 uuid primary key default gen_random_uuid(),
    organization_id    uuid not null references organizations(id),
    actor_admin_id     uuid references admin_users(id),
    action             text not null,
    target_device_id   uuid references devices(id),
    metadata           jsonb,
    occurred_at        timestamptz not null default now()
);

create index idx_audit_org_time on audit_log (organization_id, occurred_at);
create index idx_audit_actor on audit_log (actor_admin_id);

create or replace function audit_log_prevent_update_delete()
returns trigger
language plpgsql
as $$
begin
    raise exception 'audit_log is append-only: % is not permitted', tg_op;
end;
$$;

create trigger trg_audit_log_prevent_update
    before update on audit_log
    for each row execute function audit_log_prevent_update_delete();

create trigger trg_audit_log_prevent_delete
    before delete on audit_log
    for each row execute function audit_log_prevent_update_delete();

-- ---------------------------------------------------------------------------
-- Row Level Security (SRS §11.1)
--
-- Following the precedent set in 0001_init_schema.sql and
-- 0002_language_packs.sql: RLS is enabled now with no client-facing
-- policies yet. Concrete policies (scoped to organization_id and admin
-- role, per SRS §11.1 and §9.6) are deferred to the Edge Function
-- integration work in this same Phase 5, once the admin/device JWT claim
-- shape from Supabase Authentication is wired up — enabling RLS with no
-- policies is a safe default-deny, not an oversight.
-- ---------------------------------------------------------------------------
alter table device_state_transitions enable row level security;
alter table approval_codes enable row level security;
alter table admin_users enable row level security;
alter table audit_log enable row level security;
