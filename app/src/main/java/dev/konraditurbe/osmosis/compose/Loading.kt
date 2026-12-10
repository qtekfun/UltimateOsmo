package dev.konraditurbe.osmosis.compose

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LoadingIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * The Expressive loading indicator (morphing shapes) for waits with no known length. The API is still
 * experimental in Material 3 1.5, so the opt-in lives here and nowhere else.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UoLoading(modifier: Modifier = Modifier, color: Color = LoadingIndicatorDefaults.indicatorColor) =
    LoadingIndicator(modifier, color)
