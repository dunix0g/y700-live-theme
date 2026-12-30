package local.y700.livetheme.ui

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import local.y700.livetheme.R
import local.y700.livetheme.data.PackRepository
import local.y700.livetheme.data.StateStore
import local.y700.livetheme.service.ClockAlarmTicker

/**
 * Quick Settings tile that cycles to the next theme pack on tap and displays the active
 * pack/variant in the tile subtitle.
 */
class QuickSwitchTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val appContext = applicationContext
        val repo = PackRepository.get(appContext)
        val stateStore = StateStore.get(appContext)
        stateStore.cycleNextTheme(repo, ClockAlarmTicker.currentMinuteOfDay())
        refreshTile()
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val appContext = applicationContext
        val repo = PackRepository.get(appContext)
        val stateStore = StateStore.get(appContext)
        val spec = stateStore.ensureInitialEndpoint(repo, ClockAlarmTicker.currentMinuteOfDay())
        val resolved = repo.resolve(spec, stateStore.gradeOverride)

        tile.state = Tile.STATE_ACTIVE
        tile.label = getString(R.string.tile_label)
        tile.subtitle = "${resolved.packName} · ${resolved.variantLabel}"
        tile.updateTile()
    }
}
