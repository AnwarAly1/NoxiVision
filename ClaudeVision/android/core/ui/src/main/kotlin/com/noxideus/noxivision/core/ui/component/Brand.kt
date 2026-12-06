package com.noxideus.noxivision.core.ui.component

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.noxideus.noxivision.core.ui.R
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite

/** The outlines' own proportions (ClaudeVision/brand/trace.py). */
private const val LOGO_ASPECT = 1076f / 1019f

/**
 * The noxi lockup, the ∞ above "noxi ✦", [width] wide in one ink (ARCHITECTURE.md §15). It names the
 * app for TalkBack unless [decorative], where the name is written next to it.
 */
@Composable
fun NoxiLogo(width: Dp, modifier: Modifier = Modifier, tint: Color = Graphite.Ink, decorative: Boolean = false) {
    Icon(
        painter = painterResource(NoxiIcons.Logo),
        contentDescription = if (decorative) null else stringResource(R.string.noxi_brand_name),
        tint = tint,
        modifier = modifier.width(width).aspectRatio(LOGO_ASPECT),
    )
}

/** The installed version name, as `app/build.gradle.kts` sets it. */
@Composable
fun rememberAppVersion(): String? {
    val context = LocalContext.current
    return remember(context) { versionName(context) }
}

private fun versionName(context: Context): String? {
    val packages = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packages.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        packages.getPackageInfo(context.packageName, 0)
    }
    return info.versionName
}
