package com.example.limbuszhcn

internal const val MANAGE_BYBUS_ACTION = "io.github.gravere.bybus.MANAGE"
internal const val CUSTOM_DESKTOP_ACTION = "io.github.gravere.bybus.DESKTOP"

internal fun shouldResumeLauncherEntry(action: String?, hasLauncherCategory: Boolean,
    fromHistory: Boolean, restored: Boolean): Boolean =
    (action == CUSTOM_DESKTOP_ACTION || action == "android.intent.action.MAIN" && hasLauncherCategory) && !fromHistory && !restored

internal fun shouldRecoverDesktopHome(request: Int, current: Int, homeCreated: Boolean,
    closed: Boolean, routeActive: Boolean): Boolean =
    request == current && !homeCreated && !closed && routeActive
