-- NimbusKey — Initial schema (Phase 0 subset)
--
-- Source: SRS v1.1 §11.2 (Organizations & Capacity) and §11.3 (Devices).
--
-- Scope note: this migration intentionally creates ONLY the tables needed
-- to unblock later phases without a day-one migration surprise. It does
-- NOT create `approval_codes`, `device_state_transitions`, `audit_log`,
-- `admin_users`, or `language_packs` — those are owned by Phase 5
-- (Licensing) and Phase 6 (Admin Dashboard) per the Engineering
-- Implementation Roadmap, and will arrive as additive migrations
-- (SRS §11.1 "every schema evolves via additive, backward-compatible
-- migration") in the commits that implement those phases.

-- Required for the trigram search index used later by the Admin Dashboard
-- device roster (SRS §10.6); enabled now since extensions are cheap to
-- enable once and this avoids a later migration needing superuser context.
create extension if not exists pg_trgm;

-- ---------------------------------------------------------------------------
-- organizations (SRS §11.2)
-- ---------------------------------------------------------------------------
create table organizations (
    id          uuid primary key default gen_random_uuid(),
    name        text not null,
    created_at  timestamptz not null default now(),
    status      text not null check (status in ('ACTIVE', 'SUSPENDED'))
);

-- ---------------------------------------------------------------------------
-- device_capacity (SRS §11.2)
-- ---------------------------------------------------------------------------
create table device_capacity (
    organization_id  uuid primary key references organizations(id),
    total_slots      integer not null default 0 check (total_slots >= 0),
    consumed_slots   integer not null default 0 check (consumed_slots >= 0),
    updated_at       timestamptz not null default now(),
    constraint consumed_within_total check (consumed_slots <= total_slots)
);

-- ---------------------------------------------------------------------------
-- devices (SRS §11.3)
--
-- entitlement_reason is deliberately a free-text/enum column, not a foreign
-- key to a billing/subscription table (PRD §3.14 business-model-agnostic
-- licensing requirement).
-- ---------------------------------------------------------------------------
create table devices (
    id                    uuid primary key default gen_random_uuid(),
    organization_id       uuid not null references organizations(id),
    device_model          text,
    os_version            text,
    app_version            text,
    requesting_user_ref   text,
    state                 text not null check (state in
                              ('PENDING', 'ACTIVE', 'REJECTED', 'EXPIRED', 'REVOKED', 'DISABLED')),
    entitlement_reason    text,
    registered_at         timestamptz not null default now(),
    last_seen_at          timestamptz
);

create index idx_devices_org_state on devices (organization_id, state);
create index idx_devices_search_trgm on devices using gin (device_model gin_trgm_ops);

-- ---------------------------------------------------------------------------
-- Row Level Security (SRS §11.1: RLS scoped to organization_id and role)
--
-- Policies are enabled now so no table ever goes live without RLS, but the
-- concrete policy definitions (which depend on the admin/device JWT claim
-- shape from Supabase Authentication) are added in Phase 5, where that
-- auth integration is actually built. Enabling RLS with no policies yet
-- means these tables default-deny all access until Phase 5 defines who
-- may read/write them — a safe default, not an oversight.
-- ---------------------------------------------------------------------------
alter table organizations enable row level security;
alter table device_capacity enable row level security;
alter table devices enable row level security;
