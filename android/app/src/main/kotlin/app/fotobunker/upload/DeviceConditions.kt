package app.fotobunker.upload

import android.content.Context
import android.os.BatteryManager

/** What the phone is doing right now that the upload rules ask about. */
fun interface DeviceConditions {
    fun isCharging(): Boolean
}

class AndroidDeviceConditions(
    private val context: Context,
) : DeviceConditions {
    override fun isCharging(): Boolean = context.getSystemService(BatteryManager::class.java)?.isCharging == true
}
