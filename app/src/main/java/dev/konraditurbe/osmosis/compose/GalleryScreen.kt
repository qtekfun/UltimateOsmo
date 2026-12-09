package dev.konraditurbe.osmosis.compose

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.state.ConnectionViewModel

/** Phase 1 placeholder: proves the connection end to end. The grid comes in phase 2. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(vm: ConnectionViewModel, onDisconnect: () -> Unit) {
    val session by vm.session.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    BackHandler(onBack = onDisconnect)
    val s = session ?: return
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(s.name, style = MaterialTheme.typography.titleMedium)
                        StatusChips(status)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onDisconnect) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.uo_disconnect))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (s.files.isEmpty()) {
                    Text(stringResource(R.string.uo_gallery_empty), style = MaterialTheme.typography.bodyLarge)
                } else {
                    Text(
                        pluralStringResource(R.plurals.uo_files, s.files.size, s.files.size),
                        style = MaterialTheme.typography.displaySmall,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
