package com.aura.music.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aura.music.R
import com.aura.music.ui.LocalNavigator
import com.aura.music.ui.components.AuraBottomSheet
import com.aura.music.ui.components.AuraTextAction
import com.aura.music.ui.components.AuraTextField
import com.aura.music.ui.components.EmptyState
import com.aura.music.ui.components.ErrorState
import com.aura.music.ui.components.TopBarColumn
import com.aura.music.ui.components.bouncyClickable
import com.aura.music.ui.components.rememberHaptics
import com.aura.music.ui.theme.AuraIconSize
import com.aura.music.ui.theme.AuraIcons
import com.aura.music.ui.theme.AuraTheme
import com.mikepenz.aboutlibraries.Libs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One library for the list (plain data, independent of AboutLibraries' own classes). */
data class LicensedLibrary(
    val id: String,
    val name: String,
    val version: String?,
    val by: String?,
    val website: String?,
    /** Licence names, e.g. "Apache License 2.0". */
    val licenses: List<String>,
    /** Full licence texts, in the same order. */
    val texts: List<String>,
)

/** Reads the list the AboutLibraries Gradle plugin made at build time (res/raw/aboutlibraries.json). */
object LicenseList {
    fun load(context: Context): List<LicensedLibrary> {
        val json = context.resources.openRawResource(R.raw.aboutlibraries).bufferedReader().use { it.readText() }
        return Libs.Builder().withJson(json).build().libraries
            .map { lib ->
                val licenses = lib.licenses.sortedBy { it.name }
                LicensedLibrary(
                    id = lib.uniqueId,
                    name = lib.name.ifBlank { lib.uniqueId },
                    version = lib.artifactVersion,
                    by = lib.organization?.name?.takeIf { it.isNotBlank() }
                        ?: lib.developers.mapNotNull { it.name?.takeIf(String::isNotBlank) }.joinToString(", ").ifBlank { null },
                    website = (lib.website ?: lib.scm?.url)?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
                    licenses = licenses.map { it.name },
                    texts = licenses.map { tidy(it.licenseContent.orEmpty()) },
                )
            }
            // Bill-of-materials entries list versions only, not code that ships.
            .filterNot { it.id.endsWith("-bom") || it.id.endsWith(":bom") }
            .sortedBy { it.name.lowercase() }
    }

    /** The texts come with HTML line breaks; show them as plain lines. */
    private fun tidy(text: String) = text.replace("<br />", "").replace("<br/>", "").replace("<br>", "").trim()

    /** Matches name, id, organisation or licence. */
    fun filter(all: List<LicensedLibrary>, query: String): List<LicensedLibrary> {
        val q = query.trim()
        if (q.isEmpty()) return all
        return all.filter { lib ->
            lib.name.contains(q, true) || lib.id.contains(q, true) || lib.by?.contains(q, true) == true ||
                lib.licenses.any { it.contains(q, true) }
        }
    }
}

/** About > Open source licences: every library inside LYRIX, searchable, with full licence texts. */
@Composable
fun LicensesScreen(contentPadding: PaddingValues) {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val libraries by produceState<Result<List<LicensedLibrary>>?>(null) {
        value = withContext(Dispatchers.IO) { runCatching { LicenseList.load(context.applicationContext) } }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }

    TopBarColumn(
        topBar = { PageTopBar(title = stringResource(R.string.licenses_title), onBack = navigator.back) },
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) { topInset ->
        val result = libraries
        when {
            result == null -> Box(Modifier.fillMaxSize()) // reading takes a moment
            result.isFailure -> ErrorState(
                onRetry = navigator.back,
                message = stringResource(R.string.licenses_error),
                modifier = Modifier.fillMaxSize(),
            )
            else -> {
                val all = result.getOrThrow()
                val shown = remember(all, query) { LicenseList.filter(all, query) }
                LazyColumn(
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp + topInset,
                        bottom = contentPadding.calculateBottomPadding() + 24.dp,
                    ),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item(key = "search") {
                        AuraTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = stringResource(R.string.licenses_search),
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            stringResource(R.string.licenses_count, shown.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = AuraTheme.colors.textSecondary,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                        )
                    }
                    if (shown.isEmpty()) item(key = "empty") {
                        EmptyState(
                            icon = AuraIcons.Search,
                            title = stringResource(R.string.licenses_empty, query.trim()),
                            message = stringResource(R.string.licenses_empty_hint),
                            modifier = Modifier.padding(top = 32.dp),
                        )
                    }
                    items(shown, key = { it.id }) { lib -> LibraryRow(lib) { openId = lib.id } }
                }
                all.firstOrNull { it.id == openId }?.let { lib -> LicenseSheet(lib, onDismiss = { openId = null }) }
            }
        }
    }
}

@Composable
private fun LibraryRow(lib: LicensedLibrary, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .bouncyClickable(pressedScale = 0.98f) {
                haptics.tap()
                onClick()
            }
            .padding(horizontal = 4.dp, vertical = 12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(lib.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(lib.version, lib.licenses.joinToString(", ").ifEmpty { stringResource(R.string.license_unknown) })
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = AuraTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(AuraIcons.ChevronRight, contentDescription = null, tint = AuraTheme.colors.textSecondary, modifier = Modifier.size(AuraIconSize.Medium))
    }
}

/** The full licence text of one library, in a full-screen sheet. */
@Composable
private fun LicenseSheet(lib: LicensedLibrary, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AuraBottomSheet(onDismiss = onDismiss, fullScreen = true) { sheet ->
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            PageTopBar(title = lib.name, onBack = { sheet.close() })
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                listOfNotNull(lib.id, lib.version, lib.by).forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = AuraTheme.colors.textSecondary)
                }
                lib.website?.let { site ->
                    AuraTextAction(
                        stringResource(R.string.license_open_site),
                        onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(site))) } },
                        icon = AuraIcons.ExternalLink,
                        color = AuraTheme.colors.accentOnDark,
                        modifier = Modifier.padding(start = 0.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (lib.licenses.isEmpty()) {
                    Text(stringResource(R.string.license_unknown), style = MaterialTheme.typography.bodyMedium)
                }
                lib.licenses.forEachIndexed { i, name ->
                    Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                    SelectionContainer {
                        Text(
                            lib.texts.getOrNull(i).orEmpty().ifBlank { stringResource(R.string.license_unknown) },
                            style = MaterialTheme.typography.bodySmall,
                            color = AuraTheme.colors.textSecondary,
                        )
                    }
                }
                Spacer(Modifier.width(1.dp).height(24.dp))
            }
        }
    }
}
