package ir.infohh.gpslogger

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import ir.infohh.gpslogger.service.LocationService
import ir.infohh.gpslogger.utils.PreferenceManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var preferenceManager: PreferenceManager

    private lateinit var etAgentId: EditText
    private lateinit var btnSaveAgentId: Button
    private lateinit var btnStartTracking: Button
    private lateinit var btnStopTracking: Button
    private lateinit var tvStatus: TextView
    private lateinit var tvLastSendTime: TextView
    private lateinit var tvCoordinates: TextView
    private lateinit var tvBatteryInfo: TextView

    // دریافت وضعیت لحظه‌ای از سرویس پس‌زمینه
    private val locationUpdateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return

            when (intent.action) {
                LocationService.ACTION_STATUS_UPDATE -> {
                    val statusText = intent.getStringExtra(LocationService.EXTRA_STATUS) ?: "آماده"
                    val isSuccess = intent.getBooleanExtra(LocationService.EXTRA_SUCCESS, true)
                    val lastTime = intent.getStringExtra(LocationService.EXTRA_TIME)
                    val lat = intent.getDoubleExtra(LocationService.EXTRA_LAT, 0.0)
                    val lng = intent.getDoubleExtra(LocationService.EXTRA_LNG, 0.0)
                    val battery = intent.getIntExtra(LocationService.EXTRA_BATTERY, -1)

                    tvStatus.text = statusText
                    if (isSuccess) {
                        tvStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.status_success))
                    } else {
                        tvStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.status_error))
                    }

                    if (!lastTime.isNullOrEmpty()) {
                        tvLastSendTime.text = "آخرین زمان ارسال: $lastTime"
                    }

                    if (lat != 0.0 && lng != 0.0) {
                        tvCoordinates.text = String.format(Locale.US, "مختصات: %.5f , %.5f", lat, lng)
                    }

                    if (battery != -1) {
                        tvBatteryInfo.text = "باتری: $battery٪"
                    }
                }
            }
        }
    }

    // درخواست چندگانه مجوزها برای مکان و نوتیفیکیشن
    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineLocationGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        val coarseLocationGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] ?: false
        val postNotificationsGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions[Manifest.permission.POST_NOTIFICATIONS] ?: false
        } else true

        if (fineLocationGranted || coarseLocationGranted) {
            // در اندروید ۱۰ به بالا، درخواست مکان در پس‌زمینه
            checkBackgroundLocationPermission()
            startLocationService()
        } else {
            Toast.makeText(this, "مجوز دسترسی به مکان داده نشد! اپ نمی‌تواند موقعیت را ثبت کند.", Toast.LENGTH_LONG).show()
            tvStatus.text = "خطا: دسترسی به GPS داده نشد"
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_error))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        preferenceManager = PreferenceManager(this)

        initViews()
        loadSavedData()
        setupListeners()
        updateInitialUiState()
    }

    private fun initViews() {
        etAgentId = findViewById(R.id.etAgentId)
        btnSaveAgentId = findViewById(R.id.btnSaveAgentId)
        btnStartTracking = findViewById(R.id.btnStartTracking)
        btnStopTracking = findViewById(R.id.btnStopTracking)
        tvStatus = findViewById(R.id.tvStatus)
        tvLastSendTime = findViewById(R.id.tvLastSendTime)
        tvCoordinates = findViewById(R.id.tvCoordinates)
        tvBatteryInfo = findViewById(R.id.tvBatteryInfo)
    }

    private fun loadSavedData() {
        val savedAgentId = preferenceManager.getAgentId()
        etAgentId.setText(savedAgentId.toString())

        val lastSuccessTime = preferenceManager.getLastSuccessTime()
        if (lastSuccessTime.isNotEmpty()) {
            tvLastSendTime.text = "آخرین زمان ارسال موفق: $lastSuccessTime"
        } else {
            tvLastSendTime.text = "آخرین زمان ارسال موفق: هنوز ارسالی ثبت نشده"
        }
    }

    private fun updateInitialUiState() {
        val isRunning = LocationService.isServiceRunning
        if (isRunning) {
            tvStatus.text = "در حال ارسال موقعیت (فعال)"
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_success))
            btnStartTracking.isEnabled = false
            btnStopTracking.isEnabled = true
        } else {
            tvStatus.text = "آماده جهت ارسال موقعیت"
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_idle))
            btnStartTracking.isEnabled = true
            btnStopTracking.isEnabled = false
        }
    }

    private fun setupListeners() {
        // ذخیره کد بازاریاب در SharedPreferences
        btnSaveAgentId.setOnClickListener {
            val input = etAgentId.text.toString().trim()
            if (input.isEmpty()) {
                etAgentId.error = "لطفاً کد بازاریاب را وارد کنید"
                return@setOnClickListener
            }

            val agentId = input.toIntOrNull() ?: 1
            preferenceManager.saveAgentId(agentId)
            Toast.makeText(this, "کد بازاریاب ($agentId) با موفقیت ذخیره شد", Toast.LENGTH_SHORT).show()
        }

        // شروع ارسال موقعیت
        btnStartTracking.setOnClickListener {
            // ذخیره مقدار فعلی داخل فیلد
            val input = etAgentId.text.toString().trim()
            if (input.isNotEmpty()) {
                val agentId = input.toIntOrNull() ?: 1
                preferenceManager.saveAgentId(agentId)
            }

            checkAndRequestPermissions()
        }

        // توقف ارسال
        btnStopTracking.setOnClickListener {
            stopLocationService()
        }
    }

    private fun checkAndRequestPermissions() {
        val permissionsToRequest = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (permissionsToRequest.isNotEmpty()) {
            requestPermissionsLauncher.launch(permissionsToRequest.toTypedArray())
        } else {
            checkBackgroundLocationPermission()
            startLocationService()
        }
    }

    private fun checkBackgroundLocationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                // نمایش دیالوگ جهت راهنمایی کاربر برای دسترسی همیشگی (Allow all the time)
                AlertDialog.Builder(this)
                    .setTitle("دسترسی به موقعیت در پس‌زمینه")
                    .setMessage("برای ارسال موقعیت در زمان بسته بودن اپ، لطفاً در صفحه بعد گزینه «همیشه مجاز باشد (Allow all the time)» را انتخاب کنید.")
                    .setPositiveButton("تنظیمات") { _, _ ->
                        requestPermissionsLauncher.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                    }
                    .setNegativeButton("انصراف", null)
                    .show()
            }
        }
    }

    private fun startLocationService() {
        val serviceIntent = Intent(this, LocationService::class.java).apply {
            action = LocationService.ACTION_START
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }

        tvStatus.text = "در حال شروع و دریافت موقعیت GPS..."
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_idle))
        btnStartTracking.isEnabled = false
        btnStopTracking.isEnabled = true
        Toast.makeText(this, "سرویس ردیابی موقعیت فعال شد", Toast.LENGTH_SHORT).show()
    }

    private fun stopLocationService() {
        val serviceIntent = Intent(this, LocationService::class.java).apply {
            action = LocationService.ACTION_STOP
        }
        startService(serviceIntent)

        tvStatus.text = "ارسال متوقف شد"
        tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_idle))
        btnStartTracking.isEnabled = true
        btnStopTracking.isEnabled = false
        Toast.makeText(this, "سرویس ردیابی موقعیت متوقف شد", Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(LocationService.ACTION_STATUS_UPDATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(locationUpdateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(locationUpdateReceiver, filter)
        }
        updateInitialUiState()
    }

    override fun onPause() {
        super.onPause()
        try {
            unregisterReceiver(locationUpdateReceiver)
        } catch (e: Exception) {
            // Receiver not registered
        }
    }
}