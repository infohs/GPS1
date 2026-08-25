package ir.infohh.gpslogger.utils

import android.content.Context
import android.content.SharedPreferences

class PreferenceManager(context: Context) {

    companion object {
        private const val PREF_NAME = "ir_infohh_gps_logger_prefs"
        private const val KEY_AGENT_ID = "pref_agent_id"
        private const val KEY_LAST_SUCCESS_TIME = "pref_last_success_time"
        private const val DEFAULT_AGENT_ID = 1
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun saveAgentId(agentId: Int) {
        prefs.edit().putInt(KEY_AGENT_ID, agentId).apply()
    }

    fun getAgentId(): Int {
        return prefs.getInt(KEY_AGENT_ID, DEFAULT_AGENT_ID)
    }

    fun saveLastSuccessTime(timeString: String) {
        prefs.edit().putString(KEY_LAST_SUCCESS_TIME, timeString).apply()
    }

    fun getLastSuccessTime(): String {
        return prefs.getString(KEY_LAST_SUCCESS_TIME, "") ?: ""
    }
}