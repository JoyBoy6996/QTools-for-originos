package com.qtools.originos

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Opens a review screen only; no privileged operation from the lock screen or tile. */
class RamBoostTileService:TileService(){
    companion object {const val EXTRA="qtools.open_ram_boost"}
    override fun onStartListening(){
        super.onStartListening()
        qsTile?.apply{label="RAM Boost";state=Tile.STATE_INACTIVE;updateTile()}
    }
    override fun onClick(){
        super.onClick()
        if(isLocked)unlockAndRun{openReview()}else openReview()
    }
    @Suppress("DEPRECATION")
    private fun openReview(){
        val intent=Intent(this,MainActivity::class.java).setAction("com.qtools.OPEN_RAM_BOOST")
            .putExtra(EXTRA,true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if(Build.VERSION.SDK_INT>=34){
            startActivityAndCollapse(PendingIntent.getActivity(this,4317,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }else startActivityAndCollapse(intent)
    }
}
