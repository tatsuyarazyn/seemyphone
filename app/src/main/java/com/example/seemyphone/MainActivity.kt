package com.example.seemyphone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.seemyphone.service.LocationService
import com.example.seemyphone.service.SocketService
import com.example.seemyphone.util.IconHider
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import org.json.JSONObject

class MainActivity : ComponentActivity() {

    private lateinit var prefs: SharedPreferences

    companion object {
        private const val DEFAULT_SERVER_URL = "https://ariprahmann.my.id"
        private const val DEFAULT_DEVICE_TOKEN = "MYPHONE_TOKEN"
    }

    // Launcher for core permissions (location, camera, notifications)
    private val requestCorePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineLocationGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] ?: false
        val cameraGranted = permissions[Manifest.permission.CAMERA] ?: false

        if (fineLocationGranted && cameraGranted) {
            checkAndRequestBackgroundLocation()
        } else {
            Toast.makeText(this, "Core permissions are required for stealth security monitoring", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    // Launcher for background location
    private val requestBackgroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startStealthMonitoring()
        } else {
            Toast.makeText(this, "Background location allows tracking to work while screen is off.", Toast.LENGTH_LONG).show()
            // Proceed to start services and hide icon anyway
            checkBatteryOptimization()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("seemyphone_prefs", Context.MODE_PRIVATE)

        // Force overwrite to new HTTPS domain
        prefs.edit().putString("server_url", "https://ariprahmann.my.id").apply()
        if (prefs.getString("device_id", null) == null) {
            prefs.edit().putString("device_id", UUID.randomUUID().toString().substring(0, 8)).apply()
        }
        if (prefs.getString("device_token", null) == null) {
            prefs.edit().putString("device_token", DEFAULT_DEVICE_TOKEN).apply()
        }

        // Start checking permission flow
        checkAndRequestCorePermissions()
    }

    private fun checkAndRequestCorePermissions() {
        val hasFineLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCamera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        if (hasFineLocation && hasCamera && hasNotif) {
            checkAndRequestBackgroundLocation()
        } else {
            val list = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                list.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            requestCorePermissionsLauncher.launch(list.toTypedArray())
        }
    }

    private fun checkAndRequestBackgroundLocation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val hasBackgroundLocation = ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

            if (hasBackgroundLocation) {
                checkBatteryOptimization()
            } else {
                Toast.makeText(this, "Please select 'Allow all the time' for background location access", Toast.LENGTH_LONG).show()
                requestBackgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
        } else {
            checkBatteryOptimization()
        }
    }

    private fun checkBatteryOptimization() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                Toast.makeText(this, "Please allow unrestricted background battery usage to keep the app alive", Toast.LENGTH_LONG).show()
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }
        startStealthMonitoring()
    }

    private fun startStealthMonitoring() {
        val serverUrl = prefs.getString("server_url", DEFAULT_SERVER_URL) ?: DEFAULT_SERVER_URL
        val deviceId = prefs.getString("device_id", "") ?: ""
        val deviceToken = prefs.getString("device_token", DEFAULT_DEVICE_TOKEN) ?: DEFAULT_DEVICE_TOKEN

        val client = OkHttpClient()
        val scope = CoroutineScope(Dispatchers.IO)

        scope.launch {
            // Register device with the backend server first
            val json = JSONObject().apply {
                put("id", deviceId)
                put("token", deviceToken)
            }
            val body = json.toString().toRequestBody("application/json".toMediaType())
            val pairUrl = if (serverUrl.endsWith("/")) "${serverUrl}auth/pair" else "$serverUrl/auth/pair"
            val request = Request.Builder()
                .url(pairUrl)
                .post(body)
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    // Device successfully registered
                }
            } catch (e: Exception) {
                // Ignore network error and proceed
            }

            withContext(Dispatchers.Main) {
                // Start foreground services
                val locationIntent = Intent(this@MainActivity, LocationService::class.java)
                val socketIntent = Intent(this@MainActivity, SocketService::class.java)
                
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(locationIntent)
                    startForegroundService(socketIntent)
                } else {
                    startService(locationIntent)
                    startService(socketIntent)
                }

                // Hide launcher icon component alias
                IconHider.hideLauncherIcon(this@MainActivity)

                Toast.makeText(this@MainActivity, "Security sync configured successfully", Toast.LENGTH_SHORT).show()
                
                // Finish immediately
                finish()
            }
        }
    }
}