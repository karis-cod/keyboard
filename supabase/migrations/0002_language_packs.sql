-- NimbusKey — Language Pack Registry (Phase 3B subset)
--
-- Source: SRS v1.1 §11.8 (Language Pack Registry — Server-Side).
--
-- Scope note: 0001_init_schema.sql deferred this table to "Phase 5/6" —
-- that note predates the roadmap's actual phase ownership. Per the
-- Engineering Implementation Roadmap, language packs belong to Phase 3
-- (Offline Translation), and the Phase 3B scope ("Language pack manager +
-- ONNX Runtime offline inference") is exactly the feature that needs this
-- table to exist. It is created here, additively, with no change to any
-- table from 0001_init_schema.sql (SRS §11.1 "every schema evolves via
-- additive, backward-compatible migration").
--
-- TODO(Phase 5 — Licensing): once the `devices` authorization state
-- machine and device-scoped Supabase Authentication tokens exist, the
-- `language-packs` Edge Function's RLS/access story should be revisited —
-- see supabase/functions/language-packs/index.ts's own TODO for detail.
-- Language packs are not organization-scoped (they are a global catalogue,
-- not enterprise-tenant data), so no `organization_id` column belongs here.

create table language_packs (
    id                uuid primary key default gen_random_uuid(),
    source_lang       text not null,
    target_lang       text not null,
    pack_version      text not null,
    checksum_sha256   text not null,
    storage_uri       text not null,
    size_bytes        bigint not null check (size_bytes > 0),
    quality_score     numeric,
    status            text not null check (status in ('DRAFT', 'LAUNCH_READY', 'DEPRECATED')),
    published_at      timestamptz,
    created_at        timestamptz not null default now(),

    constraint uq_language_packs_pair_version unique (source_lang, target_lang, pack_version)
);

-- Supports the Language Pack Manager's "does a newer version exist for a
-- pair I already have downloaded" query (SRS §7.4) and the `GET
-- /v1/language-packs` listing query (SRS §12.4), both filtered to
-- LAUNCH_READY packs for a given pair.
create index idx_language_packs_pair_status
    on language_packs (source_lang, target_lang, status);

-- ---------------------------------------------------------------------------
-- Row Level Security
--
-- Following 0001_init_schema.sql's own precedent: RLS is enabled with no
-- client-facing policies. Direct client access (Android app, Admin
-- Dashboard) to this table is intentionally not granted — per SRS §3.1
-- ("The IME client... never talk to Postgres directly; all access goes
-- through Edge Functions"), reads are served exclusively through the
-- `language-packs` Edge Function using the service role, which is also
-- where the LAUNCH_READY-only filter (SRS §11.8) is enforced server-side
-- rather than trusted to a client-supplied query parameter.
-- ---------------------------------------------------------------------------
alter table language_packs enable row level security;
