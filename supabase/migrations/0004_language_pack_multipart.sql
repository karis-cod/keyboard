-- NimbusKey — Multipart Language Pack Storage (Phase D)
--
-- Source: SRS v1.1 §11.8 (Language Pack Registry — Server-Side), extended
-- additively per §11.1 ("every schema evolves via additive,
-- backward-compatible migration — no breaking schema change without a
-- versioned API contract bump"). No existing column, row, or constraint
-- from 0002_language_packs.sql / 0003_language_pack_tokenizer_type.sql is
-- altered in a breaking way.
--
-- Problem this migration solves: Supabase's Free-tier Storage plan caps
-- individual object uploads at 50MB. A packaged `bundle.zip`
-- (model.onnx + tokenizer.json, currently ~70MB for the English<->Dutch
-- MarianMT INT8 pack) exceeds that cap as a single object — and because
-- model.onnx alone (60-90MB per MARIANMT_IMPLEMENTATION_GUIDE.md §"Ship
-- Size Estimate") already exceeds 50MB before it is ever zipped, simply
-- unzipping model.onnx and tokenizer.json into two separate objects does
-- NOT fix the problem: the model file itself is still one object over
-- the cap. This migration instead lets a single pack be published as
-- many small on-disk *parts* (each individually <= 50MB), reassembled by
-- the client after every part's own checksum is verified.
--
-- Legacy (single-bundle) packs are entirely unaffected: is_multipart
-- defaults to false, and language_packs.storage_uri/checksum_sha256 keep
-- exactly their pre-existing meaning and are still populated for every
-- non-multipart row. The two NOT NULL constraints below are relaxed only
-- because a *multipart* row has no single storage object to point at.

alter table language_packs
    add column is_multipart boolean not null default false;

alter table language_packs
    alter column storage_uri drop not null;

alter table language_packs
    alter column checksum_sha256 drop not null;

-- For a multipart row, language_packs.checksum_sha256 continues to carry
-- the checksum of the *reassembled* model.onnx (the same value the
-- pre-existing single-bundle flow already used for
-- manifest.json/modelChecksum client-side — see
-- LanguagePackManifest.kt), and language_packs.size_bytes continues to
-- carry the *total* download size (sum of every part, model + tokenizer)
-- for the existing Settings storage-size display and the existing
-- SRS §7.8 "pack size + 100MB buffer" pre-download storage check. Neither
-- column changes meaning for multipart rows; only whether a single
-- storage_uri exists changes.

create table language_pack_files (
    id                uuid primary key default gen_random_uuid(),
    pack_id           uuid not null references language_packs(id) on delete cascade,
    file_role         text not null check (file_role in ('MODEL', 'TOKENIZER')),
    part_index        integer not null default 0 check (part_index >= 0),
    storage_uri       text not null,
    size_bytes        bigint not null check (size_bytes > 0),
    checksum_sha256   text not null,

    constraint uq_language_pack_files unique (pack_id, file_role, part_index)
);

-- Supports the `GET /language-packs/{id}/files` listing query (ordered by
-- role then part_index so the client can reassemble MODEL parts by simply
-- concatenating them in the order returned).
create index idx_language_pack_files_pack
    on language_pack_files (pack_id, file_role, part_index);

-- ---------------------------------------------------------------------------
-- Row Level Security
--
-- Same precedent as 0002_language_packs.sql: RLS enabled with no
-- client-facing policies. Direct client access is not granted — reads are
-- served exclusively through the `language-packs` Edge Function using the
-- service role.
-- ---------------------------------------------------------------------------
alter table language_pack_files enable row level security;
