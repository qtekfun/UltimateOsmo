package dev.konraditurbe.osmosis.compose

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.konraditurbe.osmosis.BuildConfig
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.state.AppGraph
import dev.konraditurbe.osmosis.state.ThemeMode
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val settings = AppGraph.get(context).settings
    val state by settings.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.uo_settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.uo_back)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            ListItem(
                content = { Text(stringResource(R.string.uo_theme)) },
                leadingContent = { Icon(Icons.Outlined.Palette, null) },
                supportingContent = {
                    val modes = listOf(ThemeMode.SYSTEM to R.string.uo_theme_system, ThemeMode.LIGHT to R.string.uo_theme_light, ThemeMode.DARK to R.string.uo_theme_dark)
                    // Expressive connected button group: one choice, the checked one changes shape.
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                        modes.forEachIndexed { i, (mode, label) ->
                            ToggleButton(
                                checked = state.theme == mode,
                                onCheckedChange = { settings.setTheme(mode) },
                                shapes = when (i) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    modes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                            ) { Text(stringResource(label), maxLines = 1) }
                        }
                    }
                },
            )
            if (Build.VERSION.SDK_INT >= 31) {
                ListItem(
                    content = { Text(stringResource(R.string.uo_dynamic_color)) },
                    trailingContent = { Switch(checked = state.dynamicColor, onCheckedChange = settings::setDynamicColor) },
                    leadingContent = { Icon(Icons.Outlined.Palette, null) },
                )
            }
            HorizontalDivider()
            ListItem(
                content = { Text(stringResource(R.string.uo_downloads_folder)) },
                supportingContent = { Text(stringResource(R.string.uo_downloads_folder_desc)) },
                leadingContent = { Icon(Icons.Outlined.Folder, null) },
            )
            ListItem(
                content = { Text(stringResource(R.string.uo_save_logs)) },
                supportingContent = { Text(stringResource(R.string.uo_save_logs_desc)) },
                leadingContent = { Icon(Icons.AutoMirrored.Outlined.ReceiptLong, null) },
                trailingContent = {
                    Switch(checked = state.saveLogs, onCheckedChange = { on ->
                        val previous = settings.setSaveLogs(on)
                        if (previous != null && previous.exists() && previous.length() > 0) shareLogGzipped(context, previous)
                    })
                },
            )
            HorizontalDivider()
            ListItem(
                content = { Text(stringResource(R.string.uo_about)) },
                supportingContent = {
                    Column {
                        Text(stringResource(R.string.uo_about_body))
                        Text(stringResource(R.string.uo_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.labelMedium)
                        Text(stringResource(R.string.uo_license), style = MaterialTheme.typography.labelMedium)
                    }
                },
                leadingContent = { Icon(Icons.Outlined.Info, null) },
            )
            LinkItem(stringResource(R.string.uo_source), "https://github.com/qtekfun/UltimateOsmo")
            LinkItem(stringResource(R.string.uo_osmosis), "https://github.com/KonradIT/osmosis")
        }
    }
}

@Composable
private fun LinkItem(label: String, url: String) {
    val context = LocalContext.current
    ListItem(
        onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
        content = { Text(label) },
        supportingContent = { Text(url) },
        leadingContent = { Icon(Icons.Outlined.Code, null) },
    )
}

/** upstream: MainActivity.shareLogGzipped — gzip the log and hand it to the share sheet, no fixed recipient. */
fun shareLogGzipped(context: Context, log: File) {
    runCatching {
        val dir = File(context.externalCacheDir, "shared_logs").apply { mkdirs() }
        val gz = File(dir, log.name + ".gz")
        java.util.zip.GZIPOutputStream(gz.outputStream().buffered()).use { out ->
            log.inputStream().buffered().use { it.copyTo(out) }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", gz)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/gzip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.logs_email_subject, log.name))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, context.getString(R.string.share_logs_chooser)))
    }.onFailure {
        Toast.makeText(context, context.getString(R.string.share_logs_failed, it.message), Toast.LENGTH_LONG).show()
    }
}
