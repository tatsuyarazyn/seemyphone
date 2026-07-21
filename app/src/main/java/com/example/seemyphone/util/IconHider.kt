package com.example.seemyphone.util

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

object IconHider {

    fun hideLauncherIcon(context: Context) {
        val componentName = ComponentName(context, "com.example.seemyphone.MainActivityAlias")
        context.packageManager.setComponentEnabledSetting(
            componentName,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }

    fun showLauncherIcon(context: Context) {
        val componentName = ComponentName(context, "com.example.seemyphone.MainActivityAlias")
        context.packageManager.setComponentEnabledSetting(
            componentName,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )
    }

    fun isIconHidden(context: Context): Boolean {
        val componentName = ComponentName(context, "com.example.seemyphone.MainActivityAlias")
        val state = context.packageManager.getComponentEnabledSetting(componentName)
        return state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }
}
