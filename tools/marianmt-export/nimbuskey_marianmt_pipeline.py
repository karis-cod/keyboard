#!/usr/bin/env python3
"""
NimbusKey — MarianMT export / package / publish pipeline (Phase C).

Converts a downloaded Helsinki-NLP OPUS-MT checkpoint (PyTorch,
transformers-format) into the exact bundle NimbusKey's existing,
unmodified client-side pipeline already knows how to install and run:

    model.onnx      -- matches OnnxOfflineTranslationEngine's documented
                        single-graph contract (input_ids, encoder_attention_mask,
                        decoder_input_ids -> logits), greedy-decode, no KV-cache.
    tokenizer.json   -- a SentencePieceVocabFile (see SentencePieceVocabFile.kt),
                        NOT the Hugging Face tokenizer.json format.

Three subcommands, run in order:

    export             HF checkpoint directory -> model.onnx + tokenizer.json
    package            model.onnx + tokenizer.json -> bundle.zip (+ checksum/size)
    publish             bundle.zip -> uploaded to Supabase Storage, row upserted into
                        the `language_packs` table (checksum_sha256/storage_uri/
                        size_bytes/tokenizer_type/status)

A fourth subcommand, added in Phase D, is an alternative to
`package`+`publish` (not a replacement -- both remain available):

    publish-multipart   model.onnx + tokenizer.json -> split into <=50MB
                        parts, uploaded directly to Supabase Storage as
                        separate objects, rows upserted into
                        `language_packs` (is_multipart=true) and the new
                        `language_pack_files` table. Use this instead of
                        `package`+`publish` when model.onnx itself exceeds
                        Supabase Free Storage's 50MB per-object upload cap
                        -- no bundle.zip is produced or needed, since
                        zipping an already-oversized model file doesn't
                        make any individual uploaded object smaller.

Nothing in this script touches NimbusKey's Kotlin/Android code or its
Supabase Edge Functions -- it only produces files
LanguagePackStorage.installBundle/installMultipart already know how to
install, and Postgres rows the `language-packs` Edge Function already
knows how to serve.

IMPORTANT -- separate_vocabs check:
NimbusKey's OnnxOfflineTranslationEngine uses a single Tokenizer instance
for both encoding the source text and decoding the generated target ids
(see Tokenizer.kt / OnnxOfflineTranslationEngine.runGreedyDecode). This is
only correct for a MarianMT checkpoint whose tokenizer_config.json has
"separate_vocabs": false (source and target share one id space via
vocab.json -- this is the standard, default layout for a single-pair
Helsinki-NLP repo such as opus-mt-en-nl / opus-mt-nl-en). The `export`
command checks this and refuses to proceed otherwise, rather than
silently producing a pack that would decode target text through the
wrong vocabulary.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import shutil
import sys
import zipfile
from pathlib import Path

import numpy as np
import onnx
import requests
import sentencepiece
import torch
from onnxruntime.quantization import QuantType, quantize_dynamic
from transformers import MarianMTModel, MarianTokenizer

DEFAULT_MAX_SEQUENCE_LENGTH = 128
UNSEEN_PIECE_SCORE = -100.0


class NimbusKeyMarianWrapper(torch.nn.Module):
    """Wraps MarianMTModel's forward pass to exactly match
    OnnxOfflineTranslationEngine's documented ONNX graph I/O contract:
    three int64 inputs in, one float32 `logits` output, no KV-cache
    (use_cache=False), matching the engine's own documented "re-run the
    full graph every generated token" V1 trade-off."""

    def __init__(self, model: MarianMTModel) -> None:
        super().__init__()
        self.model = model
        self.model.eval()

    @torch.no_grad()
    def forward(
        self,
        input_ids: torch.Tensor,
        encoder_attention_mask: torch.Tensor,
        decoder_input_ids: torch.Tensor,
    ) -> torch.Tensor:
        outputs = self.model(
            input_ids=input_ids,
            attention_mask=encoder_attention_mask,
            decoder_input_ids=decoder_input_ids,
            use_cache=False,
            return_dict=True,
        )
        return outputs.logits


def cmd_export(args: argparse.Namespace) -> None:
    src_dir = Path(args.model_dir)
    out_dir = Path(args.output_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    tokenizer_config_path = src_dir / "tokenizer_config.json"
    vocab_path = src_dir / "vocab.json"
    source_spm_path = src_dir / "source.spm"
    config_path = src_dir / "config.json"

    for required in (tokenizer_config_path, vocab_path, source_spm_path, config_path):
        if not required.exists():
            sys.exit(
                f"ERROR: expected file not found: {required}\n"
                f"Did you download the FULL Helsinki-NLP repo (not just the model "
                f"weights) into --model-dir? See the chat instructions, step 2."
            )

    tokenizer_config = json.loads(tokenizer_config_path.read_text())
    if tokenizer_config.get("separate_vocabs", False):
        sys.exit(
            "ERROR: this checkpoint's tokenizer_config.json sets "
            '"separate_vocabs": true -- source and target text use TWO '
            "DIFFERENT id spaces. NimbusKey's OnnxOfflineTranslationEngine "
            "uses a single Tokenizer instance for both encoding the source "
            "text and decoding the generated target ids, and does not "
            "support a separate-vocab checkpoint. "
            "Helsinki-NLP/opus-mt-en-nl and opus-mt-nl-en are standard "
            "single-pair repos and are expected to report "
            '"separate_vocabs": false. If you see this error for those '
            "exact repos, stop and re-verify which model directory you "
            "actually downloaded before proceeding."
        )

    print(f"[1/5] Loading MarianMTModel from {src_dir} ...")
    model = MarianMTModel.from_pretrained(str(src_dir))
    model.eval()

    print("[2/5] Exporting to ONNX (fp32) ...")
    wrapper = NimbusKeyMarianWrapper(model)

    dummy_src_len, dummy_tgt_len = 6, 3
    dummy_input_ids = torch.randint(5, 1000, (1, dummy_src_len), dtype=torch.long)
    dummy_attention_mask = torch.ones((1, dummy_src_len), dtype=torch.long)
    dummy_decoder_input_ids = torch.randint(5, 1000, (1, dummy_tgt_len), dtype=torch.long)

    fp32_path = out_dir / "model.fp32.onnx"
    torch.onnx.export(
        wrapper,
        (dummy_input_ids, dummy_attention_mask, dummy_decoder_input_ids),
        str(fp32_path),
        input_names=["input_ids", "encoder_attention_mask", "decoder_input_ids"],
        output_names=["logits"],
        dynamic_axes={
            "input_ids": {0: "batch", 1: "src_len"},
            "encoder_attention_mask": {0: "batch", 1: "src_len"},
            "decoder_input_ids": {0: "batch", 1: "tgt_len"},
            "logits": {0: "batch", 1: "tgt_len"},
        },
        opset_version=17,
        do_constant_folding=True,
    )
    onnx.checker.check_model(str(fp32_path))
    print(f"      wrote {fp32_path} ({fp32_path.stat().st_size / 1e6:.1f} MB)")

    final_model_path = out_dir / "model.onnx"
    if args.skip_quantization:
        print("[3/5] --skip-quantization set: copying fp32 model as-is (SRS §7.5 fallback).")
        shutil.copyfile(fp32_path, final_model_path)
    else:
        print("[3/5] Quantizing to INT8 (dynamic, per SRS §7.5) ...")
        quantize_dynamic(
            model_input=str(fp32_path),
            model_output=str(final_model_path),
            weight_type=QuantType.QInt8,
        )
        fp32_path.unlink()
    print(f"      wrote {final_model_path} ({final_model_path.stat().st_size / 1e6:.1f} MB)")

    print("[4/5] Building tokenizer.json from source.spm + vocab.json ...")
    sp_source = sentencepiece.SentencePieceProcessor(model_file=str(source_spm_path))
    source_piece_scores = {
        sp_source.id_to_piece(i): sp_source.get_score(i) for i in range(sp_source.get_piece_size())
    }

    vocab: dict[str, int] = json.loads(vocab_path.read_text())
    pieces = [
        {"piece": token, "id": token_id, "score": source_piece_scores.get(token, UNSEEN_PIECE_SCORE)}
        for token, token_id in vocab.items()
    ]
    pieces.sort(key=lambda entry: entry["id"])

    pad_token = tokenizer_config.get("pad_token", "<pad>")
    eos_token = tokenizer_config.get("eos_token", "</s>")
    unk_token = tokenizer_config.get("unk_token", "<unk>")
    for token, label in ((pad_token, "pad_token"), (eos_token, "eos_token"), (unk_token, "unk_token")):
        if token not in vocab:
            sys.exit(f"ERROR: {label} '{token}' from tokenizer_config.json not found in vocab.json.")

    model_config = json.loads(config_path.read_text())
    decoder_start_token_id = model_config.get("decoder_start_token_id")
    if decoder_start_token_id is None:
        decoder_start_token_id = vocab[pad_token]
        print(
            f"      config.json has no decoder_start_token_id; defaulting to the "
            f"pad id {decoder_start_token_id} (standard Marian convention)."
        )

    configured_max_len = tokenizer_config.get("model_max_length", DEFAULT_MAX_SEQUENCE_LENGTH)
    max_sequence_length = min(int(configured_max_len), args.max_sequence_length)

    tokenizer_json = {
        "pieces": pieces,
        "specialTokens": {
            "beginningOfSequence": int(decoder_start_token_id),
            "endOfSequence": int(vocab[eos_token]),
            "padding": int(vocab[pad_token]),
            "unknown": int(vocab[unk_token]),
        },
        "maxSequenceLength": max_sequence_length,
    }
    tokenizer_json_path = out_dir / "tokenizer.json"
    tokenizer_json_path.write_text(json.dumps(tokenizer_json, ensure_ascii=False, indent=2))
    print(
        f"      wrote {tokenizer_json_path} ({len(pieces)} pieces, "
        f"bos={decoder_start_token_id} eos={vocab[eos_token]} pad={vocab[pad_token]} "
        f"unk={vocab[unk_token]}, maxSequenceLength={max_sequence_length})"
    )

    if args.verify_sentence:
        print("[5/5] Smoke-testing the exported ONNX graph ...")
        _smoke_test(final_model_path, src_dir, args.verify_sentence, tokenizer_json)
    else:
        print('[5/5] Skipped smoke test (pass --verify-sentence "..." to run one).')

    print(f"\nExport complete: {out_dir}")
    print("Next: run the 'package' command to produce the installable bundle.zip.")


def _smoke_test(onnx_model_path: Path, model_dir: Path, sentence: str, tokenizer_json: dict) -> None:
    """Runs greedy decode against the exported ONNX graph using the
    OFFICIAL Hugging Face MarianTokenizer for encode/decode -- this
    isolates "did the ONNX export produce a sane translation" from
    "does SentencePieceTokenizer.kt match Python token-for-token", which
    this smoke test deliberately does NOT claim to verify. It is a graph
    sanity check, not a Kotlin/Python tokenizer parity test."""
    import onnxruntime as ort

    hf_tokenizer = MarianTokenizer.from_pretrained(str(model_dir))
    session = ort.InferenceSession(str(onnx_model_path))

    encoded = hf_tokenizer(sentence, return_tensors="np")
    input_ids = encoded["input_ids"].astype(np.int64)
    attention_mask = encoded["attention_mask"].astype(np.int64)

    bos = tokenizer_json["specialTokens"]["beginningOfSequence"]
    eos = tokenizer_json["specialTokens"]["endOfSequence"]
    max_new_tokens = tokenizer_json["maxSequenceLength"]

    decoder_ids = [bos]
    for _ in range(max_new_tokens):
        logits = session.run(
            ["logits"],
            {
                "input_ids": input_ids,
                "encoder_attention_mask": attention_mask,
                "decoder_input_ids": np.array([decoder_ids], dtype=np.int64),
            },
        )[0]
        next_id = int(np.argmax(logits[0, -1, :]))
        if next_id == eos:
            break
        decoder_ids.append(next_id)

    output_text = hf_tokenizer.decode(decoder_ids, skip_special_tokens=True)
    print(f"      Input:  {sentence!r}")
    print(f"      Output: {output_text!r}")
    print(
        "      (Encoded/decoded with the official MarianTokenizer for this "
        "smoke test only -- validates the ONNX graph, not Kotlin tokenizer parity.)"
    )


def cmd_package(args: argparse.Namespace) -> None:
    export_dir = Path(args.export_dir)
    model_path = export_dir / "model.onnx"
    tokenizer_path = export_dir / "tokenizer.json"
    for required in (model_path, tokenizer_path):
        if not required.exists():
            sys.exit(f"ERROR: {required} not found -- run the 'export' command first.")

    bundle_path = Path(args.output).resolve() if args.output else (export_dir / "bundle.zip")
    if bundle_path.exists():
        bundle_path.unlink()

    with zipfile.ZipFile(bundle_path, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.write(model_path, arcname="model.onnx")
        zf.write(tokenizer_path, arcname="tokenizer.json")

    checksum = hashlib.sha256(bundle_path.read_bytes()).hexdigest()
    size_bytes = bundle_path.stat().st_size

    print(f"Bundle written: {bundle_path}")
    print(f"  size_bytes      = {size_bytes}")
    print(f"  checksum_sha256 = {checksum}")
    print("\n'publish' recomputes and uses these itself -- you don't need to pass them in.")


def cmd_publish(args: argparse.Namespace) -> None:
    bundle_path = Path(args.bundle)
    if not bundle_path.exists():
        sys.exit(f"ERROR: bundle not found: {bundle_path}")

    supabase_url = args.supabase_url.rstrip("/")
    key = args.service_role_key

    checksum = hashlib.sha256(bundle_path.read_bytes()).hexdigest()
    size_bytes = bundle_path.stat().st_size
    storage_path = f"{args.source_lang}-{args.target_lang}/{args.pack_version}/bundle.zip"

    print(f"[1/2] Uploading {bundle_path} -> storage bucket 'language-packs' at '{storage_path}' ...")
    upload_response = requests.put(
        f"{supabase_url}/storage/v1/object/language-packs/{storage_path}",
        data=bundle_path.read_bytes(),
        headers={
            "Authorization": f"Bearer {key}",
            "apikey": key,
            "Content-Type": "application/zip",
            "x-upsert": "true",
        },
        timeout=120,
    )
    if not upload_response.ok:
        sys.exit(f"ERROR: storage upload failed ({upload_response.status_code}): {upload_response.text}")
    print("      upload OK")

    print("[2/2] Upserting language_packs row ...")
    row = {
        "source_lang": args.source_lang,
        "target_lang": args.target_lang,
        "pack_version": args.pack_version,
        "checksum_sha256": checksum,
        "storage_uri": storage_path,
        "size_bytes": size_bytes,
        "tokenizer_type": args.tokenizer_type,
        "status": args.status,
    }
    db_response = requests.post(
        f"{supabase_url}/rest/v1/language_packs?on_conflict=source_lang,target_lang,pack_version",
        json=row,
        headers={
            "Authorization": f"Bearer {key}",
            "apikey": key,
            "Content-Type": "application/json",
            "Prefer": "resolution=merge-duplicates,return=representation",
        },
        timeout=30,
    )
    if not db_response.ok:
        sys.exit(f"ERROR: language_packs upsert failed ({db_response.status_code}): {db_response.text}")

    print("      row upserted:")
    print(json.dumps(db_response.json(), indent=2))
    print(
        f"\nPublished {args.source_lang}->{args.target_lang} v{args.pack_version} "
        f"(tokenizer_type={args.tokenizer_type}, status={args.status})."
    )


# ---------------------------------------------------------------------------
# publish-multipart (Phase D)
#
# Supabase Free Storage caps a single uploaded object at 50MB. The
# INT8-quantized model.onnx this pipeline produces is already ~60-90MB by
# itself (see MARIANMT_IMPLEMENTATION_GUIDE.md's "Ship Size Estimate"
# table) -- meaning `cmd_package`'s bundle.zip (model.onnx + tokenizer.json,
# ~70MB observed for English<->Dutch) is over the cap for a reason zip
# compression can't fix: the model file alone is already bigger than the
# cap before it's ever zipped. Splitting the *bundle* into two objects
# (model.onnx, tokenizer.json) would not help either, for the same reason.
#
# This subcommand instead splits model.onnx itself into N sequential byte
# chunks, each <= --max-part-bytes (default comfortably under 50MB), and
# uploads every chunk plus tokenizer.json as separate Storage objects --
# no object this pipeline uploads is ever close to the 50MB cap. The
# client (LanguagePackDownloadWorker) downloads every part, verifies each
# part's own checksum, then reassembles model.onnx by concatenating the
# MODEL parts in order before the existing checksum-then-install flow
# runs exactly as it already did for the single-bundle path.
#
# `cmd_publish` (single-bundle) is left completely unmodified above --
# this is a new, additive subcommand, not a replacement.
# ---------------------------------------------------------------------------

# Comfortably under Supabase Free Storage's 50MB per-object cap, leaving
# headroom for the tiny amount of framing overhead a multipart/resumable
# upload can add; safe to raise (still well under 50MB) or lower via the
# --max-part-bytes flag without any client-side change, since the client
# reassembles however many parts the server reports.
DEFAULT_MAX_PART_BYTES = 45 * 1024 * 1024


def _split_file(source_path: Path, max_part_bytes: int, out_dir: Path, stem: str) -> list[Path]:
    """Splits `source_path` into sequential `<stem>.part{N}.bin` chunks of at
    most `max_part_bytes` each, written into `out_dir`. Purely a binary byte
    split (no re-encoding) -- concatenating the returned parts, in order,
    reproduces `source_path` exactly, which is what
    LanguagePackStorage.installMultipart relies on client-side."""
    out_dir.mkdir(parents=True, exist_ok=True)
    parts: list[Path] = []
    with source_path.open("rb") as source:
        index = 0
        while True:
            chunk = source.read(max_part_bytes)
            if not chunk:
                break
            part_path = out_dir / f"{stem}.part{index}.bin"
            part_path.write_bytes(chunk)
            parts.append(part_path)
            index += 1
    if not parts:
        # An empty source file would otherwise silently publish zero parts;
        # fail loudly instead since that pack could never be reassembled.
        sys.exit(f"ERROR: {source_path} is empty -- refusing to publish zero parts.")
    return parts


def _upload_object(supabase_url: str, key: str, storage_path: str, data: bytes, content_type: str) -> None:
    response = requests.put(
        f"{supabase_url}/storage/v1/object/language-packs/{storage_path}",
        data=data,
        headers={
            "Authorization": f"Bearer {key}",
            "apikey": key,
            "Content-Type": content_type,
            "x-upsert": "true",
        },
        timeout=120,
    )
    if not response.ok:
        sys.exit(f"ERROR: storage upload failed for '{storage_path}' ({response.status_code}): {response.text}")


def cmd_publish_multipart(args: argparse.Namespace) -> None:
    export_dir = Path(args.export_dir)
    model_path = export_dir / "model.onnx"
    tokenizer_path = export_dir / "tokenizer.json"
    for required in (model_path, tokenizer_path):
        if not required.exists():
            sys.exit(f"ERROR: {required} not found -- run the 'export' command first.")

    supabase_url = args.supabase_url.rstrip("/")
    key = args.service_role_key
    max_part_bytes = args.max_part_bytes
    pair_prefix = f"{args.source_lang}-{args.target_lang}/{args.pack_version}"

    staging_dir = export_dir / "_multipart_staging"
    if staging_dir.exists():
        shutil.rmtree(staging_dir)

    print(f"[1/3] Splitting model.onnx into <= {max_part_bytes / 1e6:.1f}MB parts ...")
    model_parts = _split_file(model_path, max_part_bytes, staging_dir, "model")
    print(f"      {len(model_parts)} model part(s):")
    for part in model_parts:
        print(f"        {part.name} ({part.stat().st_size / 1e6:.1f} MB)")

    # tokenizer.json is always small (a JSON vocab file, not a weights
    # tensor) but is split through the exact same mechanism for
    # consistency/future-proofing rather than special-cased as "always one
    # part" -- if a future tokenizer format ever grew past the cap, no
    # server or client code would need to change.
    tokenizer_parts = _split_file(tokenizer_path, max_part_bytes, staging_dir, "tokenizer")

    file_rows = []
    total_size_bytes = 0

    print("[2/3] Uploading parts to Supabase Storage ...")
    for role, parts in (("MODEL", model_parts), ("TOKENIZER", tokenizer_parts)):
        for part_index, part_path in enumerate(parts):
            data = part_path.read_bytes()
            checksum = hashlib.sha256(data).hexdigest()
            size_bytes = len(data)
            storage_path = f"{pair_prefix}/{role.lower()}.part{part_index}.bin"
            print(f"      {storage_path} ({size_bytes / 1e6:.1f} MB) ...")
            _upload_object(supabase_url, key, storage_path, data, "application/octet-stream")
            file_rows.append(
                {
                    "file_role": role,
                    "part_index": part_index,
                    "storage_uri": storage_path,
                    "size_bytes": size_bytes,
                    "checksum_sha256": checksum,
                }
            )
            total_size_bytes += size_bytes

    # The whole-model checksum is what LanguagePackManifest.modelChecksum
    # and the client's final integrity check compare against -- identical
    # semantics to the single-bundle path's checksum_sha256, just computed
    # over model.onnx directly instead of over bundle.zip (there is no
    # bundle.zip in this flow).
    whole_model_checksum = hashlib.sha256(model_path.read_bytes()).hexdigest()

    print("[3/3] Upserting language_packs + language_pack_files rows ...")
    pack_row = {
        "source_lang": args.source_lang,
        "target_lang": args.target_lang,
        "pack_version": args.pack_version,
        "checksum_sha256": whole_model_checksum,
        "storage_uri": None,
        "size_bytes": total_size_bytes,
        "tokenizer_type": args.tokenizer_type,
        "status": args.status,
        "is_multipart": True,
    }
    pack_response = requests.post(
        f"{supabase_url}/rest/v1/language_packs?on_conflict=source_lang,target_lang,pack_version",
        json=pack_row,
        headers={
            "Authorization": f"Bearer {key}",
            "apikey": key,
            "Content-Type": "application/json",
            "Prefer": "resolution=merge-duplicates,return=representation",
        },
        timeout=30,
    )
    if not pack_response.ok:
        sys.exit(f"ERROR: language_packs upsert failed ({pack_response.status_code}): {pack_response.text}")

    pack_id = pack_response.json()[0]["id"]
    for row in file_rows:
        row["pack_id"] = pack_id

    files_response = requests.post(
        f"{supabase_url}/rest/v1/language_pack_files?on_conflict=pack_id,file_role,part_index",
        json=file_rows,
        headers={
            "Authorization": f"Bearer {key}",
            "apikey": key,
            "Content-Type": "application/json",
            "Prefer": "resolution=merge-duplicates,return=representation",
        },
        timeout=30,
    )
    if not files_response.ok:
        sys.exit(f"ERROR: language_pack_files upsert failed ({files_response.status_code}): {files_response.text}")

    shutil.rmtree(staging_dir, ignore_errors=True)

    print(
        f"\nPublished {args.source_lang}->{args.target_lang} v{args.pack_version} as "
        f"{len(model_parts)} model part(s) + {len(tokenizer_parts)} tokenizer part(s) "
        f"(tokenizer_type={args.tokenizer_type}, status={args.status}, "
        f"total size={total_size_bytes / 1e6:.1f} MB, no object over "
        f"{max_part_bytes / 1e6:.1f} MB)."
    )


def main() -> None:
    parser = argparse.ArgumentParser(description="NimbusKey MarianMT export/package/publish pipeline (Phase C).")
    subparsers = parser.add_subparsers(dest="command", required=True)

    export_parser = subparsers.add_parser("export", help="HF checkpoint dir -> model.onnx + tokenizer.json")
    export_parser.add_argument("--model-dir", required=True)
    export_parser.add_argument("--output-dir", required=True)
    export_parser.add_argument("--max-sequence-length", type=int, default=DEFAULT_MAX_SEQUENCE_LENGTH)
    export_parser.add_argument("--skip-quantization", action="store_true")
    export_parser.add_argument("--verify-sentence", default=None)
    export_parser.set_defaults(func=cmd_export)

    package_parser = subparsers.add_parser("package", help="model.onnx + tokenizer.json -> bundle.zip")
    package_parser.add_argument("--export-dir", required=True)
    package_parser.add_argument("--output", default=None)
    package_parser.set_defaults(func=cmd_package)

    publish_parser = subparsers.add_parser("publish", help="bundle.zip -> Supabase Storage + language_packs row")
    publish_parser.add_argument("--bundle", required=True)
    publish_parser.add_argument("--supabase-url", required=True)
    publish_parser.add_argument("--service-role-key", required=True)
    publish_parser.add_argument("--source-lang", required=True)
    publish_parser.add_argument("--target-lang", required=True)
    publish_parser.add_argument("--pack-version", required=True)
    publish_parser.add_argument("--tokenizer-type", default="sentencepiece", choices=["sentencepiece", "wordpiece"])
    publish_parser.add_argument("--status", default="LAUNCH_READY", choices=["DRAFT", "LAUNCH_READY", "DEPRECATED"])
    publish_parser.set_defaults(func=cmd_publish)

    publish_multipart_parser = subparsers.add_parser(
        "publish-multipart",
        help="model.onnx + tokenizer.json -> split into <=50MB parts, uploaded directly to Supabase Storage "
        "(no bundle.zip; use this instead of package+publish when model.onnx exceeds Supabase Free's 50MB "
        "per-object upload cap)",
    )
    publish_multipart_parser.add_argument("--export-dir", required=True)
    publish_multipart_parser.add_argument("--supabase-url", required=True)
    publish_multipart_parser.add_argument("--service-role-key", required=True)
    publish_multipart_parser.add_argument("--source-lang", required=True)
    publish_multipart_parser.add_argument("--target-lang", required=True)
    publish_multipart_parser.add_argument("--pack-version", required=True)
    publish_multipart_parser.add_argument(
        "--max-part-bytes", type=int, default=DEFAULT_MAX_PART_BYTES,
        help=f"default {DEFAULT_MAX_PART_BYTES} bytes (~{DEFAULT_MAX_PART_BYTES / 1e6:.0f}MB), "
        "must stay comfortably under Supabase's 50MB per-object cap",
    )
    publish_multipart_parser.add_argument(
        "--tokenizer-type", default="sentencepiece", choices=["sentencepiece", "wordpiece"]
    )
    publish_multipart_parser.add_argument(
        "--status", default="LAUNCH_READY", choices=["DRAFT", "LAUNCH_READY", "DEPRECATED"]
    )
    publish_multipart_parser.set_defaults(func=cmd_publish_multipart)

    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
