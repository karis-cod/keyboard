package com.nimbuskey.ime.language.pack.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nimbuskey.ime.R
import com.nimbuskey.ime.language.pack.LanguagePack
import com.nimbuskey.ime.language.pack.LanguagePackDownloadState
import com.nimbuskey.ime.language.pack.LanguagePackError

/**
 * Language Downloads / Offline Models screen (PRD §18.7: "Lists available
 * language packs with size, download/pause/resume/delete controls,
 * download progress, and current storage usage; surfaces low-storage
 * warnings inline"; SRS §14.1).
 *
 * Storage-usage display and a dedicated low-storage banner (beyond the
 * per-pack [LanguagePackError.STORAGE_LOW] failure state already shown
 * inline on a pack that failed for that reason) are intentionally not
 * included yet — PRD §18.7 lists them alongside per-pack controls, but
 * this phase's scope is the download/pause/resume/delete pipeline itself;
 * see [LanguagePackListUiState]'s doc for what this screen does surface.
 * TODO(Phase 3C polish pass): add an aggregate "X GB used across N packs /
 * Y GB free" summary card once that becomes a real usability gap.
 */
@Composable
fun LanguagePackListScreen(
    uiState: LanguagePackListUiState,
    onAction: (LanguagePackListAction) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(modifier = modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
        Column {
            LanguagePackListHeader(onBack = onBack)

            if (uiState.catalogueSyncFailed) {
                CatalogueSyncFailedBanner(
                    onRetry = { onAction(LanguagePackListAction.RefreshCatalogue) }
                )
            }

            if (uiState.packs.isEmpty()) {
                EmptyPacksMessage(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = { onAction(LanguagePackListAction.RefreshCatalogue) }
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(uiState.packs, key = { it.id }) { pack ->
                        LanguagePackCard(pack = pack, onAction = onAction)
                    }
                    item { Spacer(modifier = Modifier.height(20.dp)) }
                }
            }
        }
    }
}

@Composable
private fun LanguagePackListHeader(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val backInteractionSource = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = BACK_GLYPH,
            fontSize = 20.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .clickable(
                    interactionSource = backInteractionSource,
                    indication = null,
                    onClick = onBack
                )
                .padding(8.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.language_packs_title),
            style = MaterialTheme.typography.titleMedium
        )
    }
}

private const val BACK_GLYPH = "\u2190"

@Composable
private fun CatalogueSyncFailedBanner(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.language_packs_sync_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onRetry) { Text(stringResource(R.string.language_packs_retry)) }
        }
    }
}

@Composable
private fun EmptyPacksMessage(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (isRefreshing) {
            CircularProgressIndicator()
            Spacer(modifier = Modifier.height(12.dp))
        }
        Text(
            text = if (isRefreshing) stringResource(R.string.language_packs_checking)
            else stringResource(R.string.language_packs_empty),
            style = MaterialTheme.typography.bodyLarge
        )
        // Root-cause note (see SUPABASE_SETUP.md): an empty list here means
        // the `language-packs` Edge Function call *succeeded* but returned
        // zero LAUNCH_READY catalogue rows — this is distinct from
        // [CatalogueSyncFailedBanner]'s network/server-failure case above,
        // which already has its own retry affordance. This screen
        // previously had no way to re-sync without leaving and reopening
        // it, which matters once the missing server-side catalogue rows
        // are published: the user should be able to confirm the fix from
        // right here rather than guessing whether a re-open is needed.
        if (!isRefreshing) {
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(onClick = onRefresh) {
                Text(stringResource(R.string.language_packs_action_refresh))
            }
        }
    }
}

@Composable
private fun LanguagePackCard(
    pack: LanguagePack,
    onAction: (LanguagePackListAction) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${pack.sourceLanguageCode.uppercase()} → ${pack.targetLanguageCode.uppercase()}",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = formatSize(pack.sizeBytes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            LanguagePackStateRow(pack = pack, onAction = onAction)
        }
    }
}

@Composable
private fun LanguagePackStateRow(
    pack: LanguagePack,
    onAction: (LanguagePackListAction) -> Unit,
    modifier: Modifier = Modifier
) {
    when (val state = pack.downloadState) {
        LanguagePackDownloadState.NotDownloaded -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            OutlinedButton(onClick = { onAction(LanguagePackListAction.Download(pack.id)) }) {
                Text(stringResource(R.string.language_packs_action_download))
            }
        }

        LanguagePackDownloadState.Queued -> StatusLine(text = stringResource(R.string.language_packs_status_queued))

        is LanguagePackDownloadState.Downloading -> Column(modifier = modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { state.progressFraction },
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.language_packs_status_progress, (state.progressFraction * 100).toInt()),
                    style = MaterialTheme.typography.labelSmall
                )
                TextButton(onClick = { onAction(LanguagePackListAction.Pause(pack.id)) }) {
                    Text(stringResource(R.string.language_packs_action_pause))
                }
            }
        }

        is LanguagePackDownloadState.Paused -> Column(modifier = modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { state.progressFraction },
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.language_packs_status_paused, (state.progressFraction * 100).toInt()),
                    style = MaterialTheme.typography.labelSmall
                )
                TextButton(onClick = { onAction(LanguagePackListAction.Resume(pack.id)) }) {
                    Text(stringResource(R.string.language_packs_action_resume))
                }
            }
        }

        LanguagePackDownloadState.Verifying -> StatusLine(text = stringResource(R.string.language_packs_status_verifying))

        LanguagePackDownloadState.Downloaded -> Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.language_packs_status_downloaded),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            TextButton(onClick = { onAction(LanguagePackListAction.Delete(pack.id)) }) {
                Text(stringResource(R.string.language_packs_action_delete))
            }
        }

        is LanguagePackDownloadState.Failed -> Column(modifier = modifier.fillMaxWidth()) {
            Text(
                text = errorMessageFor(state.error),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { onAction(LanguagePackListAction.Download(pack.id)) }) {
                    Text(stringResource(R.string.language_packs_action_retry_download))
                }
            }
        }

        LanguagePackDownloadState.Invalid -> Column(modifier = modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.language_packs_error_invalid),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = { onAction(LanguagePackListAction.Download(pack.id)) }) {
                    Text(stringResource(R.string.language_packs_action_redownload))
                }
            }
        }
    }
}

@Composable
private fun StatusLine(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
    )
}

/** PRD §10.7 error rows, restated as short plain-language text — mirrors
 * the Error Handling Matrix's user-facing message column rather than
 * exposing [LanguagePackError]'s developer-facing enum name. */
@Composable
private fun errorMessageFor(error: LanguagePackError): String = when (error) {
    LanguagePackError.NETWORK_ERROR -> stringResource(R.string.language_packs_error_network)
    LanguagePackError.SERVER_ERROR -> stringResource(R.string.language_packs_error_server)
    LanguagePackError.CHECKSUM_MISMATCH -> stringResource(R.string.language_packs_error_checksum)
    LanguagePackError.STORAGE_LOW -> stringResource(R.string.language_packs_error_storage_low)
    LanguagePackError.PACK_CORRUPTED -> stringResource(R.string.language_packs_error_corrupted)
    LanguagePackError.PACK_NOT_FOUND -> stringResource(R.string.language_packs_error_not_found)
    LanguagePackError.IO_ERROR -> stringResource(R.string.language_packs_error_io)
}

private fun formatSize(bytes: Long): String {
    val megabytes = bytes / (1024.0 * 1024.0)
    return if (megabytes >= 1024) {
        "%.1f GB".format(megabytes / 1024.0)
    } else {
        "%.0f MB".format(megabytes)
    }
}
