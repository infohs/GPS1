package ir.infohh.gpslogger.model

import com.google.gson.annotations.SerializedName

/**
 * ساختار JSON مورد نیاز سرور infohh:
 * {
 *   "AgentId": 1,
 *   "DeviceId": "android-device",
 *   "Latitude": 35.6892,
 *   "Longitude": 51.3890,
 *   "Accuracy": 12.5,
 *   "Speed": 0.0,
 *   "Battery": 85
 * }
 */
data class LocationPayload(
    @SerializedName("AgentId")
    val AgentId: Int = 1,

    @SerializedName("DeviceId")
    val DeviceId: String = "android-device",

    @SerializedName("Latitude")
    val Latitude: Double,

    @SerializedName("Longitude")
    val Longitude: Double,

    @SerializedName("Accuracy")
    val Accuracy: Double,

    @SerializedName("Speed")
    val Speed: Double,

    @SerializedName("Battery")
    val Battery: Int
)