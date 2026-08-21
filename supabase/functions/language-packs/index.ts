// NimbusKey — `language-packs` Edge Function (Phase 3B, extended Phase C)
//
// Source: SRS v1.1 §12.4 (Language Pack Endpoints), §3.2 (Component
// Inventory: "language-packs Edge Function... enforces access control and
// issues signed download URLs"), §11.8 (Language Pack Registry).

import { createClient } from "@supabase/supabase-js";
import { handleCorsPreflight, corsHeaders } from "../_shared/cors.ts";

interface LanguagePackRow {
  id: string;
  source_lang: string;
  target_lang: string;
  pack_version: string;
  checksum_sha256: string | null;
  storage_uri: string | null;
  size_bytes: number;
  status: string;
  tokenizer_type: string;
  is_multipart: boolean;
}

interface LanguagePackDto {
  id: string;
  sourceLang: string;
  targetLang: string;
  packVersion: string;
  sizeBytes: number;
  checksum: string;
  status: string;
  tokenizerType: string;
  isMultipart: boolean;
}

interface LanguagePackFileRow {
  file_role: "MODEL" | "TOKENIZER";
  part_index: number;
  storage_uri: string;
  size_bytes: number;
  checksum_sha256: string;
}

interface LanguagePackFileDto {
  role: "MODEL" | "TOKENIZER";
  partIndex: number;
  sizeBytes: number;
  checksumSha256: string;
}

const LAUNCH_READY = "LAUNCH_READY";
const DOWNLOAD_URL_TTL_SECONDS = 900;
const PRIMARY_STORAGE_BUCKET = "language-packs";
const FALLBACK_STORAGE_BUCKET = "language-pack";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...corsHeaders,
      "Content-Type": "application/json"
    },
  });
}

function errorResponse(code: string, message: string, status: number): Response {
  return jsonResponse(
    {
      error: {
        code,
        message,
        correlationId: crypto.randomUUID(),
      },
    },
    status,
  );
}

function toDto(row: LanguagePackRow): LanguagePackDto {
  return {
    id: row.id,
    sourceLang: row.source_lang,
    targetLang: row.target_lang,
    packVersion: row.pack_version,
    sizeBytes: row.size_bytes,
    checksum: row.checksum_sha256 ?? "",
    status: row.status,
    tokenizerType: row.tokenizer_type,
    isMultipart: row.is_multipart,
  };
}

function toFileDto(row: LanguagePackFileRow): LanguagePackFileDto {
  return {
    role: row.file_role,
    partIndex: row.part_index,
    sizeBytes: row.size_bytes,
    checksumSha256: row.checksum_sha256,
  };
}

Deno.serve(async (req: Request) => {
  const preflight = handleCorsPreflight(req);
  if (preflight) return preflight;

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");

  if (!supabaseUrl || !serviceRoleKey) {
    return errorResponse(
      "SERVICE_UNAVAILABLE",
      "language-packs function is missing its Supabase service configuration.",
      503,
    );
  }

  const supabase = createClient(supabaseUrl, serviceRoleKey);
  const url = new URL(req.url);

  const segments = url.pathname
    .split("/")
    .filter((segment) =>
      segment.length > 0 &&
      segment !== "functions" &&
      segment !== "v1" &&
      segment !== "language-packs"
    );

  if (req.method !== "GET") {
    return errorResponse("VALIDATION_ERROR", `Unsupported method: ${req.method}`, 400);
  }

  try {
    if (segments.length === 0) {
      return await handleList(supabase);
    }

    if (segments.length === 2 && segments[1] === "download") {
      return await handleDownload(supabase, segments[0]);
    }

    if (segments.length === 2 && segments[1] === "files") {
      return await handleListFiles(supabase, segments[0]);
    }

    if (segments.length === 5 && segments[1] === "files" && segments[4] === "download") {
      return await handleFileDownload(supabase, segments[0], segments[2], segments[3]);
    }

    return errorResponse("NOT_FOUND", "No route matches this path.", 404);
  } catch (unexpected) {
    console.error("language-packs function error:", unexpected);
    return errorResponse(
      "SERVER_ERROR",
      unexpected instanceof Error ? unexpected.message : "An unexpected error occurred.",
      500,
    );
  }
});

async function handleList(supabase: any): Promise<Response> {
  const { data, error } = await supabase
    .from("language_packs")
    .select("id, source_lang, target_lang, pack_version, checksum_sha256, storage_uri, size_bytes, status, tokenizer_type, is_multipart")
    .eq("status", LAUNCH_READY)
    .order("source_lang", { ascending: true })
    .order("target_lang", { ascending: true });

  if (error) return errorResponse("SERVICE_UNAVAILABLE", error.message, 503);
  return jsonResponse({ packs: (data as LanguagePackRow[]).map(toDto) });
}

async function handleDownload(supabase: any, packId: string): Promise<Response> {
  if (!/^[0-9a-fA-F-]{36}$/.test(packId)) {
    return errorResponse("VALIDATION_ERROR", "packId must be a UUID.", 400);
  }

  const { data: row, error: lookupError } = await supabase
    .from("language_packs")
    .select("id, storage_uri, status, is_multipart, source_lang, target_lang, pack_version")
    .eq("id", packId)
    .eq("status", LAUNCH_READY)
    .maybeSingle();

  if (lookupError) return errorResponse("SERVICE_UNAVAILABLE", lookupError.message, 503);
  if (!row) return errorResponse("NOT_FOUND", "No published language pack with this id.", 404);

  if (row.is_multipart || !row.storage_uri) {
    return errorResponse("MULTIPART_PACK", "Use /files instead of /download.", 409);
  }

  return await createSignedUrlWithFallback(supabase, row.storage_uri, {
    packId: row.id,
    sourceLang: row.source_lang,
    targetLang: row.target_lang,
    version: row.pack_version,
  });
}

async function handleListFiles(supabase: any, packId: string): Promise<Response> {
  const { data: packRow, error: packError } = await supabase
    .from("language_packs")
    .select("id, is_multipart, status")
    .eq("id", packId)
    .eq("status", LAUNCH_READY)
    .maybeSingle();

  if (packError) return errorResponse("SERVICE_UNAVAILABLE", packError.message, 503);
  if (!packRow) return errorResponse("NOT_FOUND", "No published language pack with this id.", 404);
  if (!packRow.is_multipart) return errorResponse("NOT_MULTIPART", "Use /download instead of /files.", 409);

  const { data, error } = await supabase
    .from("language_pack_files")
    .select("file_role, part_index, storage_uri, size_bytes, checksum_sha256")
    .eq("pack_id", packId)
    .order("file_role", { ascending: true })
    .order("part_index", { ascending: true });

  if (error) return errorResponse("SERVICE_UNAVAILABLE", error.message, 503);
  return jsonResponse({ files: (data as LanguagePackFileRow[]).map(toFileDto) });
}

async function handleFileDownload(supabase: any, packId: string, role: string, partIndexRaw: string): Promise<Response> {
  const partIndex = Number(partIndexRaw);
  if (isNaN(partIndex)) return errorResponse("VALIDATION_ERROR", "Invalid partIndex.", 400);

  // Phase 4.8.6 fix: retrieve metadata for logging while fetching the file.
  const { data, error: lookupError } = await supabase
    .from("language_pack_files")
    .select("storage_uri, language_packs!inner(id, source_lang, target_lang, pack_version)")
    .eq("pack_id", packId)
    .eq("file_role", role)
    .eq("part_index", partIndex)
    .eq("language_packs.status", LAUNCH_READY)
    .maybeSingle();

  if (lookupError) {
    console.error("Database lookup error:", lookupError);
    return errorResponse("SERVICE_UNAVAILABLE", `Database lookup failed: ${lookupError.message}`, 503);
  }
  if (!data) return errorResponse("NOT_FOUND", "File record not found.", 404);

  const storageUri = (data as any).storage_uri;
  const pack = (data as any).language_packs;

  // TEMP DIAGNOSTIC (Phase 3) — remove after root cause is confirmed.
  // Logs the exact row key and the raw, untransformed storage_uri as read
  // from Postgres, before createSignedUrlWithFallback does anything to it.
  console.log(
    `[PHASE3-DIAG] packId=${packId} file_role=${role} part_index=${partIndex} raw_storage_uri=${JSON.stringify(storageUri)}`
  );

  if (!storageUri) return errorResponse("SERVER_ERROR", "Missing storage_uri in database record.", 500);

  return await createSignedUrlWithFallback(supabase, storageUri, {
    packId: pack?.id ?? packId,
    sourceLang: pack?.source_lang ?? "unknown",
    targetLang: pack?.target_lang ?? "unknown",
    version: pack?.pack_version ?? "unknown",
  });
}

async function createSignedUrlWithFallback(
  supabase: any,
  path: string,
  meta: { packId: string; sourceLang: string; targetLang: string; version: string }
): Promise<Response> {
  // Phase 4.8.6 fix: normalize storage_uri by stripping the redundant bucket
  // prefix if it exists. The database storage_uri currently contains
  // "language-packs/en-nl/...", but since we call .from("language-packs"),
  // passing the full path results in a "language-packs/language-packs/..."
  // duplication that fails with 404.
  const bucketPrefix = `${PRIMARY_STORAGE_BUCKET}/`;
  const normalizedPath = path.startsWith(bucketPrefix)
    ? path.slice(bucketPrefix.length)
    : path;

  console.log(`Original URI: ${path}`);
  console.log(`Normalized URI: ${normalizedPath}`);

  const filename = normalizedPath.split('/').pop() || 'unknown';
  const expectedPath = `${meta.sourceLang}-${meta.targetLang}/${meta.version}/${filename}`;

  console.log(`--- DEBUG: Storage Path Audit ---`);
  console.log(`Bucket: ${PRIMARY_STORAGE_BUCKET}`);
  console.log(`Object path: ${normalizedPath}`);
  console.log(`Filename: ${filename}`);
  console.log(`Pack id: ${meta.packId}`);
  console.log(`storage_uri: ${path}`);
  console.log(`Version: ${meta.version}`);
  console.log(`Expected path: ${expectedPath}`);
  console.log(`Actual path: ${normalizedPath}`);
  console.log(`Complete string: storage.from("${PRIMARY_STORAGE_BUCKET}").createSignedUrl("${normalizedPath}")`);
  console.log(`---------------------------------`);

  // Try primary bucket first
  let result = await supabase.storage.from(PRIMARY_STORAGE_BUCKET).createSignedUrl(normalizedPath, DOWNLOAD_URL_TTL_SECONDS);

  // If failed because of bucket not found, try fallback
  if (result.error && (result.error.message.includes("not found") || result.error.status === 404)) {
    console.log(`Primary bucket '${PRIMARY_STORAGE_BUCKET}' not found. Trying fallback '${FALLBACK_STORAGE_BUCKET}' for Pack=${meta.packId}`);
    result = await supabase.storage.from(FALLBACK_STORAGE_BUCKET).createSignedUrl(normalizedPath, DOWNLOAD_URL_TTL_SECONDS);
  }

  if (result.error || !result.data) {
    console.error(`Storage Error for Pack=${meta.packId} (Path=${normalizedPath}):`, result.error);
    return errorResponse("SERVICE_UNAVAILABLE", result.error?.message ?? "Failed to sign URL.", 503);
  }

  return jsonResponse({
    downloadUrl: result.data.signedUrl,
    expiresInSeconds: DOWNLOAD_URL_TTL_SECONDS,
  });
}
