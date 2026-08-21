-- NimbusKey — Language Pack Tokenizer Type (Phase C)
--
-- Source: SRS v1.1 §11.8 (Language Pack Registry — Server-Side), extended
-- additively per §11.1 ("every schema evolves via additive,
-- backward-compatible migration — no breaking schema change without a
-- versioned API contract bump"). No existing column, row, or constraint
-- from 0002_language_packs.sql is altered.
--
-- Phase C closes the one genuine gap identified in the Phase 4.8.2
-- Technical Debt Report (#1): a real SentencePiece tokenizer for MarianMT
-- packs, sitting alongside the existing WordPiece-style placeholder
-- tokenizer used by any pre-Phase-C pack. This column is how the server
-- catalogue tells a client which on-device Tokenizer implementation
-- (com.nimbuskey.ime.translation.offline.TokenizerFactory) a given pack
-- requires.
--
-- Default 'wordpiece' preserves every existing/future non-MarianMT row's
-- current behavior with zero required follow-up write.

alter table language_packs
    add column tokenizer_type text not null default 'wordpiece'
        check (tokenizer_type in ('wordpiece', 'sentencepiece'));
