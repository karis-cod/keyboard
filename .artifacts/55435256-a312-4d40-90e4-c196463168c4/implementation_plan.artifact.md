# Fix Redundant Bucket Prefix in Storage Path

This fix addresses the `Object not found` error caused by the bucket name being redundantly included in the `storage_uri` retrieved from the database.

## Proposed Changes

### supabase/functions/language-packs

#### [MODIFY] [index.ts](file:///C:/Users/USER/Downloads/NimbusKey_Multipart_LanguagePacks/NimbusKey/supabase/functions/language-packs/index.ts)

1.  **Centralized Path Normalization**: Implement logic in `createSignedUrlWithFallback` to detect and strip the `language-packs/` prefix from the incoming path.
2.  **Required Diagnostics**: Add the requested debug logs showing the "Original URI" and "Normalized URI".
3.  **Update Signature Requests**: Ensure all downstream storage calls use the normalized path.

```typescript
async function createSignedUrlWithFallback(...) {
  const prefix = `${PRIMARY_STORAGE_BUCKET}/`;
  const normalizedPath = path.startsWith(prefix) ? path.slice(prefix.length) : path;

  console.log(`Original URI: ${path}`);
  console.log(`Normalized URI: ${normalizedPath}`);

  // Use normalizedPath for createSignedUrl
}
```

## Verification Plan

### Manual Verification
1.  Redeploy the `language-packs` Edge Function.
2.  Trigger a download in the app.
3.  Verify the logs in the Supabase Dashboard show the prefix being stripped.
4.  Confirm the signed URL is successfully generated without the "Object not found" error.
