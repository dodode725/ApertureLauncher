package jp.aperture.launcher

import androidx.compose.ui.geometry.Rect

/** A null interaction set denotes a preview row, not a button with no-op callbacks. */
internal data class AppRowInteractions(
    val open: (InstalledApp) -> Unit,
    val menu: (InstalledApp) -> Unit,
    val onRow: ((InstalledApp, Rect?) -> Unit)? = null,
    val actions: ((InstalledApp) -> Unit)? = null,
)
