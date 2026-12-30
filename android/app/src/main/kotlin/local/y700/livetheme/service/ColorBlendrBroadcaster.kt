package local.y700.livetheme.service

import android.content.Context
import android.content.Intent
import local.y700.livetheme.core.MonetProfile

/**
 * Dispatches explicit APPLY_CONFIG broadcasts to ColorBlendr (v3.1+ Tasker integration)
 * so Monet style and accent/background saturation apply immediately on-device.
 */
object ColorBlendrBroadcaster {
    private const val COLORBLENDR_PKG = "com.drdisagree.colorblendr"
    private const val ACTION_APPLY_CONFIG = "com.drdisagree.colorblendr.action.APPLY_CONFIG"

    fun dispatch(context: Context, profile: MonetProfile) {
        runCatching {
            val intent = Intent(ACTION_APPLY_CONFIG).apply {
                setPackage(COLORBLENDR_PKG)
                putExtra("config", profile.toColorBlendrConfigJson())
            }
            context.sendBroadcast(intent)
        }
    }
}
