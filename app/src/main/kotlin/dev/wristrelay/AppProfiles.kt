package dev.wristrelay

import android.content.Context
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager

internal data class AppProfile(val user: UserHandle, val workSerial: Long?) {
    val work get() = workSerial != null
    fun id(pkg: String) = sourceId(pkg, workSerial)
}

internal class AppProfiles(private val context: Context) {
    val launcher = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val personal = AppProfile(Process.myUserHandle(), null)

    fun visible(): List<AppProfile> = listOf(personal) + launcher.profiles
        .filter { it != personal.user }.mapNotNull(::managed)

    fun resolve(user: UserHandle): AppProfile? = when {
        user == personal.user -> personal
        user in launcher.profiles -> managed(user)
        else -> null
    }

    private fun managed(user: UserHandle): AppProfile? = runCatching {
        // Older Android exposes managed profiles through accessibility badging.
        val work = if (Build.VERSION.SDK_INT >= 35) {
            launcher.getLauncherUserInfo(user)?.userType == UserManager.USER_TYPE_PROFILE_MANAGED
        } else {
            context.packageManager.getUserBadgedLabel("AirV", user).toString() != "AirV"
        }
        if (!work) return null
        val serial = users.getSerialNumberForUser(user)
        if (serial < 0) null else AppProfile(user, serial)
    }.getOrNull()
}
