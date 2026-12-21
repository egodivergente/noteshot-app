package dev.noteshot.app.capture

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.noteshot.app.NoteShotApp

/** Quick Settings tile "Capturar": collapses the shade and captures via active session or consent. */
class CaptureTileService : TileService() {

    override fun onStartListening() {
        qsTile?.let {
            it.state = if (CaptureSessionState.sessionActive.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            it.updateTile()
        }
    }

    @Suppress("DEPRECATION")
    override fun onClick() {
        unlockAndRun {
            val prefs = (application as NoteShotApp).prefs.current
            val intent = Intent(this, CaptureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(CaptureActivity.EXTRA_USE_SESSION, CaptureSessionState.sessionActive.value)
                .putExtra(CaptureActivity.EXTRA_KEEP_SESSION, prefs.keepSession)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(
                        this,
                        0,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                )
            } else {
                startActivityAndCollapse(intent)
            }
        }
    }
}
