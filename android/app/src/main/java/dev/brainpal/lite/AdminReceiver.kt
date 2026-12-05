package dev.brainpal.lite

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/** Declares no policies. While active, Android requires deactivating it in Settings before the app can be uninstalled. Friction only. */
class AdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "BrainPal Lite: you set up a commitment lock. Deactivating this lets the app be uninstalled. Check that it is really what you want."
}
