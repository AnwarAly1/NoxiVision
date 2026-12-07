package com.noxideus.noxivision.platform

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.permission.manifestPermissions
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class AndroidPermissionChecker @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : PermissionChecker {
    override fun isGranted(permission: AppPermission): Boolean {
        val names = permission.manifestPermissions()
        return names.isEmpty() || names.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    }
}
