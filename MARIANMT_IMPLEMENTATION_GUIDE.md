# NimbusKey — Complete MarianMT Implementation Guide

**This is a guide, not an implementation.** No MarianMT code, model files,
or vocabularies were added to the project in this phase, per this
phase's explicit instruction. This document assumes no prior MarianMT
experience and explains every step end-to-end, from obtaining the model
through to real-device inference.

---

## 1. Where to Obtain the MarianMT Model

**Official source:** the Hugging Face Model Hub, under the
`Helsinki-NLP` organization — the Language Technology Research Group at
the University of Helsinki, who train and publish the OPUS-MT model
family (the umbrella project MarianMT models are the output of).

**Exact models for NimbusKey's V1 priority pair (PRD §3.17, English ↔
Dutch):**

| Direction | Hugging Face repository |
|---|---|
| English → Dutch | `Helsinki-NLP/opus-mt-en-nl` |
| Dutch → English | `Helsinki-NLP/opus-mt-nl-en` |

You need **both** — NimbusKey's `LanguagePair`/`LanguagePack` model
already treats `en→nl` and `nl→en` as two independent packs (see
`LanguagePack.pairKey`), matching how these are two independent
Hugging Face repos with two independently-trained models. There is no
single bidirectional MarianMT model — confirm you are not conflating the
two.

**Why this specific family:** these are the standard, widely-used,
freely-licensed (Apache 2.0/CC-BY-4.0 depending on the exact repo)
bilingual MarianMT checkpoints trained by the OPUS-MT project on the
OPUS parallel corpus collection. They are the same checkpoints referenced
throughout this project's prior phase reports as the Track B starting
candidate, and are what "MarianMT" concretely means in the SRS/PRD's
"Track B model evaluation" language.

## 2. How to Download It

1. Go to `https://huggingface.co/Helsinki-NLP/opus-mt-en-nl` in a
   browser (repeat later for `opus-mt-nl-en`).
2. Click the **"Files and versions"** tab on the model page. This is
   Hugging Face's standard repository browser for every model repo — if
   the exact tab layout has changed since this guide was written, look
   for whatever surface lists individual files with download icons; the
   file set itself (below) is what matters, not the exact click path.
3. You will find a file set matching this standard MarianMT/OPUS-MT
   layout (confirmed against multiple sibling repos in this same family,
   e.g. `opus-mt-af-nl`, `opus-mt-nl-en`):
   - `config.json` — model architecture config (layer count, hidden
     size, vocab size, special token ids).
   - `generation_config.json` — decoding defaults (beam size, max
     length, etc. — NimbusKey does not need this, since
     `OnnxOfflineTranslationEngine` implements its own greedy decode
     loop, not `transformers`' `generate()`).
   - `pytorch_model.bin` (or `model.safetensors` on newer repos) — the
     actual model weights. This is the file the ONNX export step (§4)
     consumes; it is **not** downloaded onto an Android device directly.
   - `source.spm` — the SentencePiece model for the **source**
     language's vocabulary/tokenization.
   - `target.spm` — the SentencePiece model for the **target**
     language's vocabulary/tokenization.
   - `vocab.json` — a token → id mapping, generated from the `.spm`
     files, used by the `transformers` `MarianTokenizer` at export/
     conversion time.
   - `tokenizer_config.json` — tokenizer metadata (special tokens, max
     length).
4. **Recommended download method:** rather than clicking each file's
   individual download button, install the `huggingface_hub` Python
   package on the machine doing the export (§4) and run:
   ```
   pip install huggingface_hub
   huggingface-cli download Helsinki-NLP/opus-mt-en-nl --local-dir ./opus-mt-en-nl
   huggingface-cli download Helsinki-NLP/opus-mt-nl-en --local-dir ./opus-mt-nl-en
   ```
   This downloads the exact same files as the web UI, reproducibly and
   scriptably — important since this export step should be a repeatable
   pipeline (SRS §4.2's "Track B model evaluation"), not a one-off
   manual download.
5. **What you will end up with:** two local folders, each containing
   the six files listed in step 3, totaling roughly 300 MB per
   direction in their original (unquantized, PyTorch) form. This is
   **not** the size that ships to an Android device — see §6.

**No license/payment barrier:** these models are freely downloadable,
no account gating, no API key required for download (Hugging Face may
prompt you to log in for some workflows, but these specific model
repos are public).

## 3. How NimbusKey Should Store the Model (On-Device)

NimbusKey's existing on-device layout (SRS §7.2, already implemented in
`LanguagePackStorage`) is unchanged by using MarianMT — this is exactly
the "no code change" point from the Final Engineering Report:

```
<app private storage>/language_packs/<pairKey>/
    model.onnx          ← exported per §4 below, NOT pytorch_model.bin
    tokenizer.json       ← NimbusKey's own schema (TokenizerVocabFile), NOT vocab.json/*.spm directly
    manifest.json         ← packVersion, sourceLang, targetLang, modelChecksum, minAppVersion
```

- `pairKey` matches `LanguagePack.pairKey` (e.g. `en-nl`, `nl-en`) —
  the same convention already used for every pack, MarianMT or not.
- **Naming convention:** `sourceLang`/`targetLang` in `manifest.json`
  use the same two-letter codes already in
  `SupportedLanguages`/`Language.code` (`"en"`, `"nl"`) — no new code
  scheme needed.
- **Versioning:** `packVersion` is semantic-versioned per SRS §7.4,
  independent of any Hugging Face commit hash — e.g. start at `1.0.0`
  for the first MarianMT-based EN↔NL pack, bump when you re-export
  (different quantization, a newer Helsinki-NLP checkpoint, a
  SentencePiece tokenizer fix per §5 below).
- This bundle is what gets checksummed, uploaded to Supabase Storage,
  and registered in the `language_packs` Postgres table (SRS §11.8) —
  the server-side and download-pipeline side of this (checksum,
  signed URL, `LanguagePackDownloadWorker`) is **already fully
  implemented** and requires no change to accept a MarianMT-derived
  pack.

## 4. How the Current Language Pack Manager Should Load It

**No changes required to any of these classes — they already work
correctly, model-family-agnostic:**

| Class | Role | Change needed for MarianMT? |
|---|---|---|
| `LanguagePackManager` | Download orchestration, catalogue sync, pause/resume/delete | None |
| `LanguagePackDownloadWorker` | `WorkManager`-backed download + checksum verification | None |
| `LanguagePackStorage` | On-disk path management | None |
| `LanguagePack` / `LanguagePackManifest` | Data model | None |
| `DefaultLanguageRegistry` | Derives supported pairs from downloaded packs | None (already derives live from `LanguagePackManager`, Phase 4.7.1 fix) |
| `DefaultModelLoader` | Discovery/availability reporting | None |
| `OfflineTranslationEngineFactory` | Resolves a pack to an engine instance | None |
| `OnnxSessionCache` | Loads/caches the ONNX session for the active pair | None |
| `OnnxOfflineTranslationEngine` | Runs inference | None to the engine itself, **but see the interface it depends on next** |

**One class requires a real implementation, not a modification — and
this was already anticipated, not a surprise:**

| Class | Role | What's needed |
|---|---|---|
| `Tokenizer` (interface) | Converts text ↔ token ids | A **new implementation** — see §5. The interface itself needs no change. |
| `LanguagePackTokenizer` | Current WordPiece-style implementation | **Do not modify in place.** Leave it as-is for any non-MarianMT pack. Add a sibling implementation instead (§5). |

This matches exactly what `Tokenizer.kt`'s own doc comment already
states: it exists as an interface specifically so a different tokenizer
algorithm can be swapped in per-pack without touching
`OnnxOfflineTranslationEngine`, `OfflineTranslationEngineFactory`, or
anything above them.

## 5. Tokenizer: The One Real Implementation Task

MarianMT models are trained with **SentencePiece** (confirmed directly
against the `Helsinki-NLP/opus-mt-en-nl`/`opus-mt-nl-en` file listings:
`source.spm`, `target.spm` are SentencePiece model files). NimbusKey's
current `LanguagePackTokenizer` is a greedy WordPiece-style
placeholder. Using a MarianMT model's real vocabulary through the
wrong tokenization algorithm will produce a token stream the model was
never trained to expect — it will not crash, but translation quality
will be poor (this is a tokenization *mismatch*, not a missing feature —
the model still runs).

**What to build (new code, not a modification of existing files):**

1. At export time (§6, same Python step that produces `model.onnx`),
   also convert `source.spm`/`target.spm` into a NimbusKey-owned
   tokenizer schema — either extend `TokenizerVocabFile` with a
   SentencePiece-shaped variant, or introduce a sibling
   `@Serializable` schema (e.g. `SentencePieceVocabFile`) carrying the
   piece → id → log-probability table SentencePiece's unigram
   algorithm needs.
2. Implement `class SentencePieceTokenizer(...) : Tokenizer` performing
   unigram Viterbi segmentation (the standard SentencePiece decode
   algorithm) — a self-contained, testable class, not a modification of
   `LanguagePackTokenizer`.
3. Add a `tokenizerType` field to `manifest.json`/the on-disk tokenizer
   file so `OfflineTranslationEngineFactory`/`OnnxSessionCache` can
   choose which `Tokenizer` implementation to instantiate per pack —
   this keeps any already-downloaded non-MarianMT pack (if one ever
   exists) working unchanged.

This is genuinely the one piece of engineering work MarianMT adoption
requires beyond data/export work — everything else in §4 is already
built.

## 6. How Inference Should Work — Complete Flow

```
User types a character
        │
        ▼
NimbusKeyImeService (InputConnection observed, off the input thread)
        │
        ▼
TranslationPanelViewModel.requestTranslation()
        │  (blocked entirely if isSecureField — §Phase 4.8.1/4.8.2 fix)
        ▼
TranslationCoordinator  (debounce, single-flight cancellation)
        │
        ▼
CompositeTranslationEngine.translate()
        │  offline-first ordering (TranslationEngine.pathway)
        ▼
OfflineTranslationProvider.supportsLanguagePair("en","nl")
        │  → true only if LanguagePackManager reports a Downloaded, checksum-verified pack
        ▼
OfflineTranslationEngineFactory.getEngine("en","nl")
        │  → resolves + caches an OnnxOfflineTranslationEngine instance
        ▼
OnnxOfflineTranslationEngine.translate(request)
        │
        ├─► OnnxSessionCache.getOrLoad("en-nl")
        │       → loads model.onnx (the MarianMT ONNX export) + tokenizer.json
        │         (via SentencePieceTokenizer once §5 exists) into an ONNX
        │         Runtime session, LRU-cached, one active pair resident at a time
        │
        ├─► SentencePieceTokenizer.encode(sourceText) → IntArray of token ids
        │
        ├─► runGreedyDecode(): repeatedly runs the ONNX graph
        │       (input_ids, encoder_attention_mask, decoder_input_ids) → logits,
        │       argmax the next token, append, repeat until end-of-sequence
        │       or maxSequenceLength
        │
        └─► SentencePieceTokenizer.decode(ids) → translated text
        │
        ▼
TranslationResult.Success(translatedText, engineId="offline-onnx")
        │
        ▼
CompositeTranslationEngine returns result (no fallback needed — offline succeeded)
        │
        ▼
TranslationCoordinator → TranslationPanelViewModel → TranslationPanelUiState
        │
        ▼
TranslationPanelContent (Compose) renders the translated card + Offline badge
        │
        ▼
User taps to confirm → Simulated Typing Insertion → InputConnection.commitText (char-by-char)
```

**Nothing above this line — `CompositeTranslationEngine` and
everything downstream of it — changes for MarianMT.** Only the boxes
inside `OnnxOfflineTranslationEngine`'s tokenizer step change, and only
because a new `Tokenizer` implementation is added, not because the
engine, coordinator, or panel are touched.

## 7. Memory, Storage, and Startup Considerations

| Concern | MarianMT-specific figures |
|---|---|
| **Original (PyTorch) download size** | ~300 MB per direction (`pytorch_model.bin` + `.spm` files) — this stays on the export machine, never ships to a device. |
| **ONNX export size (unquantized)** | Typically ~290-310 MB per direction (FP32) — still too large to ship as-is. |
| **INT8-quantized ONNX size (what actually ships)** | MarianMT's `opus-mt-*` bilingual models are small transformers (6-layer encoder/decoder, ~512-dim); INT8 quantization typically brings this to roughly **60-90 MB per direction** — comfortably inside the SRS §7.6 "≤60MB resident, per pair" *memory* budget once loaded, though the *on-disk* download size may run slightly above that before decompression/loading overhead is accounted for. Run the actual quantization (SRS §7.5) and measure — do not ship on this estimate alone. |
| **Resident memory once loaded** | Budgeted at ≤60MB per SRS §7.6, with only one pair's session held resident at a time (`OnnxSessionCache` LRU) — MarianMT's small architecture makes this budget realistic, unlike a larger multilingual model (e.g. NLLB-200) would. |
| **Cold inference startup** | First `session.run()` call after `OnnxSessionCache.getOrLoad()` includes ONNX Runtime session initialization — budget this against the SRS §6.12 offline "600ms hard timeout," and profile on a real mid-tier device before assuming it fits; small MarianMT models are one of the more favorable cases for this ceiling versus a larger model family. |
| **Per-translation latency** | Bounded by `Tokenizer.maxSequenceLength` and the non-KV-cached greedy decode loop (`OnnxOfflineTranslationEngine`'s documented, intentional V1 trade-off) — each generated token re-runs the full graph. For short keyboard-length input (a sentence or two, not a paragraph), this is a reasonable trade-off; watch it closely against the SRS §16 offline incremental-update target (<100ms) once real numbers exist. |
| **Loading strategy** | Already correct and unchanged: `OnnxSessionCache` loads on first use per pair, evicts the least-recently-used session when a different pair becomes active, and is notified immediately on pack deletion via `LanguagePackEvictionListener` — no MarianMT-specific loading logic needed. |
| **Caching strategy** | `TranslationResultCache`'s in-session LRU (SRS §6.7) applies identically regardless of which model produced a result — no change. |

## 8. Performance Recommendations

- **Quantize and measure before committing to a ship-size number.** The
  ranges above are informed estimates for this specific small
  bilingual-transformer architecture, not a guarantee — run the actual
  `opus-mt-en-nl`/`opus-mt-nl-en` checkpoints through the export +
  INT8 quantization pipeline (SRS §7.5) and measure real file size,
  real resident memory, and real per-token latency on a representative
  mid-tier device before finalizing anything user-facing (download-size
  UI text, storage warnings, etc.).
- **Validate quality after quantization, not just size**, per SRS
  §7.5's existing gate: run COMET/BLEU (SRS §13.1) against the
  quantized model; if quality drops below the PRD §3.21 bar, ship that
  specific pair at FP16 instead (larger, but within-quality), exactly
  as §7.5 already specifies — this logic doesn't need to be built, it
  needs to be *run* against real quantization output.
- **Do not attempt KV-cache/incremental decoding as a first pass.**
  `OnnxOfflineTranslationEngine`'s doc comment already flags this as a
  deliberate, bounded V1 simplification; MarianMT's small size makes
  the non-cached greedy loop far more survivable than it would be for a
  larger model — measure real latency first, and only invest in
  incremental decoding if a real measurement misses the SRS §16 target.
- **Test both directions independently.** `opus-mt-en-nl` and
  `opus-mt-nl-en` are separately-trained models with separately-trained
  vocabularies (separate `.spm` files) — do not assume symmetric
  quality, size, or latency between the two directions.

## 9. How Updates Should Work

Entirely handled by the already-implemented pack-versioning
infrastructure (SRS §7.4) — no new mechanism needed:

1. Re-export a newer/better-quantized version of `model.onnx` and/or a
   corrected `tokenizer.json` (e.g., after implementing the real
   SentencePiece tokenizer from §5, superseding a first placeholder
   MarianMT pack that shipped with the WordPiece tokenizer for
   expediency).
2. Bump `packVersion` (e.g. `1.0.0` → `1.1.0`) and publish the new
   bundle + checksum through the same `language-packs` Edge Function/
   Supabase Storage flow already in place.
3. `LanguagePackManager.refreshCatalogue()` picks up the new
   `packVersion` on its normal polling cadence; the client-side atomic
   swap (download-verify-then-replace, never delete-then-download)
   already specified in SRS §7.4 applies unchanged.
4. Users are prompted per the existing "an update is available" UX —
   no MarianMT-specific update path is needed.

## 10. Adding More Languages Later Without Redesigning

This is already true of the current architecture and remains true with
MarianMT specifically:

- Each additional pair is a new `Helsinki-NLP/opus-mt-<src>-<tgt>`
  checkpoint (where one exists — OPUS-MT covers 1,000+ pairs, though
  not literally every combination) run through the identical export
  pipeline in §4/§6 — same ONNX contract, same manifest schema, same
  `tokenizerType` field selecting the same `SentencePieceTokenizer`
  class already built for EN↔NL.
- `DefaultLanguageRegistry`/`DefaultModelLoader` need no change — they
  already derive supported pairs from whatever packs
  `LanguagePackManager` reports as downloaded, per pair, with no
  hardcoded pair list (Phase 4.7.1).
- `CompositeTranslationEngine`, `TranslationCoordinator`, and the
  Translation Panel need no change — a new pair is invisible to them
  except as another value flowing through the same interfaces.
- The only place a genuinely *new* language might require new work is
  §5's tokenizer if a future language pair's model uses a
  fundamentally different tokenization scheme than SentencePiece (rare,
  but e.g. some OPUS-MT models for CJK languages use different
  pre-tokenization) — handled the same way: a new `Tokenizer`
  implementation behind the same interface, selected via
  `tokenizerType`, never a change to the engine/coordinator/panel.

This directly satisfies PRD §3.17's "adding a language pair must not
require IME-layer code changes" and SRS §21.3's "a new model for an
existing pair is a new `pack_version` row... a wholly new backend engine
is a new provider adapter" — MarianMT for a new pair is neither; it's
the same provider, same engine, new data.
