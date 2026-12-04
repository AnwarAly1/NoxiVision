package com.noxideus.visionclaude.platform

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.noxideus.visionclaude.core.model.AppPermission
import com.noxideus.visionclaude.core.model.PermissionChecker
import com.noxideus.visionclaude.permission.manifestPermission
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class AndroidPermissionChecker @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : PermissionChecker {
    override fun isGranted(permission: AppPermission): Boolean {
        val name = permission.manifestPermission() ?: return true
        return ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED
    }
}
