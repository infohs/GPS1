package ir.infohh.gpslogger.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import ir.infohh.gpslogger.MainActivity
import ir.infohh.gpslogger.R
import ir.infohh.gpslogger.model.LocationPayload
import ir.infohh.gpslogger.network.ApiClient
import ir.infohh.gpslogger.utils.PreferenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LocationService : Service() {

    companion object {
        const val TAG = "LocationService"
        const val CHANNEL_ID = "gps_logger_foreground_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START = "ir.infohh.gpslogger.START"
        const val ACTION_STOP = "ir.infohh.gpslogger.STOP"
        const val ACTION_STATUS_UPDATE = "ir.infohh.gpslogger.STATUS_UPDATE"

        const val EXTRA_STATUS = "extra_status"
        const val EXTRA_SUCCESS = "extra_success"
        const val EXTRA_TIME = "extra_time"
        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LNG = "extra_lng"
        const val EXTRA_BATTERY = "extra_battery"

        var isServiceRunning = false
            private set
    }

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationCallback: LocationCallback
    private lateinit var preferenceManager: PreferenceManager
    private var wakeLock: PowerManager.WakeLock? = null

    private var lastLocation: Location? = null
    private var deviceId: String = "android-device"

    override fun onCreate() {
        super.onCreate()
        preferenceManager = PreferenceManager(this)
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        deviceId = getAndroidDeviceId()

        // آماده‌سازی WakeLock جهت جلوگیری از Sleep عمیق در وقفه‌های ۶۰ ثانیه
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GpsLogger::LocationWakeLock")

        createNotificationChannel()
        setupLocationCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START

        when (action) {
            ACTION_START -> {
                if (!isServiceRunning) {
                    startForegroundTracking()
                }
            }
            ACTION_STOP -> {
                stopForegroundTracking()
            }
        }

        return START_STICKY
    }

    private fun startForegroundTracking() {
        isServiceRunning = true
        wakeLock?.acquire(24 * 60 * 60 * 1000L) // حداکثر ۲۴ ساعت با ایمنی

        val notification = buildNotification("در حال آماده‌سازی و ارسال موقعیت GPS...")
        startForeground(NOTIFICATION_ID, notification)

        requestLocationUpdates()
        startPeriodicUploader()

        Log.d(TAG, "GpsLogger service started in foreground")
    }

    private fun stopForegroundTracking() {
        isServiceRunning = false
        fusedLocationClient.removeLocationUpdates(locationCallback)
        serviceScope.cancel()

        if (wakeLock?.isHeld == true) {
            wakeLock?.release()
        }

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        Log.d(TAG, "GpsLogger service stopped")
    }

    @SuppressLint("MissingPermission")
    private fun requestLocationUpdates() {
        // فاصله بروزرسانی ۶۰ ثانیه (60,000 میلی‌ثانیه) با حداقل فاصله ۵ متر یا زمان
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 60000L)
            .setMinUpdateIntervalMillis(30000L)
            .setMaxUpdateDelayMillis(60000L)
            .build()

        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        )
    }

    private fun setupLocationCallback() {
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                val location = locationResult.lastLocation ?: return
                lastLocation = location
                Log.d(TAG, "New GPS fix received: ${location.latitude}, ${location.longitude}")
                
                // ارسال بلافاصله با دریافت موقعیت جدید
                serviceScope.launch {
                    sendLocationToServer(location)
                }
            }
        }
    }

    // تایمر پشتیبان هر ۶۰ ثانیه برای اطمینان از ارسال حتی در صورت ایستایی
    private fun startPeriodicUploader() {
        serviceScope.launch {
            while (isActive && isServiceRunning) {
                delay(60000L) // هر ۶۰ ثانیه
                val currentLoc = lastLocation
                if (currentLoc != null) {
                    sendLocationToServer(currentLoc)
                } else {
                    // دریافت آخرین موقعیت کش شده
                    tryFetchLastKnownLocation()
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun tryFetchLastKnownLocation() {
        fusedLocationClient.lastLocation.addOnSuccessListener { loc ->
            if (loc != null) {
                lastLocation = loc
                serviceScope.launch {
                    sendLocationToServer(loc)
                }
            }
        }
    }

    private suspend fun sendLocationToServer(location: Location) {
        val agentId = preferenceManager.getAgentId()
        val batteryLevel = getBatteryPercentage()
        
        val payload = LocationPayload(
            AgentId = agentId,
            DeviceId = deviceId,
            Latitude = location.latitude,
            Longitude = location.longitude,
            Accuracy = location.accuracy.toDouble(),
            Speed = location.speed.toDouble(),
            Battery = batteryLevel
        )

        Log.d(TAG, "Posting JSON payload to server: $payload")

        val result = ApiClient.sendLocation(payload)
        val currentTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

        if (result.isSuccess) {
            val responseBody = result.getOrNull() ?: "OK"
            preferenceManager.saveLastSuccessTime(currentTime)
            updateNotification("موقعیت ارسال شد: $currentTime (کد: $agentId)")
            broadcastStatus("ارسال موفق ($currentTime)", true, currentTime, location, batteryLevel)
            Log.d(TAG, "Location successfully sent to server: $responseBody")
        } else {
            val errorMsg = result.exceptionOrNull()?.message ?: "خطای ناشناخته در ارتباط"
            updateNotification("خطا در ارسال: $currentTime")
            broadcastStatus("خطا در ارسال: $errorMsg", false, null, location, batteryLevel)
            Log.e(TAG, "Failed to send location: $errorMsg")
        }
    }

    private fun broadcastStatus(status: String, success: Boolean, time: String?, location: Location, battery: Int) {
        val intent = Intent(ACTION_STATUS_UPDATE).apply {
            putExtra(EXTRA_STATUS, status)
            putExtra(EXTRA_SUCCESS, success)
            putExtra(EXTRA_TIME, time)
            putExtra(EXTRA_LAT, location.latitude)
            putExtra(EXTRA_LNG, location.longitude)
            putExtra(EXTRA_BATTERY, battery)
            setPackage(packageName)
        }
        sendBroadcast(intent)
    }

    private fun getBatteryPercentage(): Int {
        val batteryStatus: Intent? = IntentFilter(Intent.ACTION_BATTERY_CHANGED).let { filter ->
            registerReceiver(null, filter)
        }
        val level: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) {
            (level * 100 / scale.toFloat()).toInt()
        } else 80
    }

    @SuppressLint("HardwareIds")
    private fun getAndroidDeviceId(): String {
        return try {
            Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) ?: "android-device"
        } catch (e: Exception) {
            "android-device"
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "سرویس ردیابی بازاریاب GpsLogger",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "نمایش وضعیت ارسال موقعیت بازاریاب به سرور در پس‌زمینه"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ردیاب موقعیت بازاریاب (GpsLogger)")
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_notification)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateNotification(text: String) {
        val notification = buildNotification(text)
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, notification)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        stopForegroundTracking()
    }
}