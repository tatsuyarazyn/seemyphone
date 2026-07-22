package com.example.seemyphone.service

import android.content.Context
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.concurrent.Executor

class CaptureManager(private val context: Context) {

    private val client = OkHttpClient()
    private val scope = CoroutineScope(Dispatchers.IO)
    private var isCapturing = false

    fun capturePhoto(cameraFacing: String) {
        if (isCapturing) return
        isCapturing = true
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val mainExecutor: Executor = ContextCompat.getMainExecutor(context)

        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()
                
                // Select camera lens facing
                val cameraSelector = if (cameraFacing.lowercase() == "front") {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }

                // Configure ImageCapture
                val imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .build()

                // Create custom LifecycleOwner for headless background service
                val lifecycleOwner = ServiceLifecycleOwner()
                lifecycleOwner.start()

                // Bind use cases to lifecycle
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    cameraSelector,
                    imageCapture
                )

                // Output file setup
                val photoFile = File(context.cacheDir, "temp_${System.currentTimeMillis()}_$cameraFacing.jpg")
                val outputFileOptions = ImageCapture.OutputFileOptions.Builder(photoFile).build()

                imageCapture.takePicture(
                    outputFileOptions,
                    mainExecutor,
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            cameraProvider.unbindAll()
                            lifecycleOwner.stop()
                            uploadPhoto(photoFile, cameraFacing)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (photoFile.exists()) photoFile.delete()
                            cameraProvider.unbindAll()
                            lifecycleOwner.stop()
                            isCapturing = false
                        }
                    }
                )
            } catch (e: Exception) {
                // Handling camera provider initialization errors
                isCapturing = false
            }
        }, mainExecutor)
    }

    private fun uploadPhoto(file: File, facing: String) {
        val prefs = context.getSharedPreferences("seemyphone_prefs", Context.MODE_PRIVATE)
        val serverUrl = prefs.getString("server_url", "") ?: ""
        val deviceId = prefs.getString("device_id", "") ?: ""
        val deviceToken = prefs.getString("device_token", "") ?: ""

        if (serverUrl.isEmpty() || deviceId.isEmpty() || deviceToken.isEmpty()) {
            if (file.exists()) file.delete()
            return
        }

        val baseUrl = if (serverUrl.endsWith("/")) serverUrl else "$serverUrl/"
        val uploadUrl = "${baseUrl}capture/upload"

        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("camera", facing)
            .addFormDataPart(
                "image",
                file.name,
                file.asRequestBody("image/jpeg".toMediaType())
            )
            .build()

        val request = Request.Builder()
            .url(uploadUrl)
            .post(requestBody)
            .addHeader("X-Device-Id", deviceId)
            .addHeader("X-Device-Token", deviceToken)
            .build()

        scope.launch {
            try {
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        // Clean cache file
                        file.delete()
                    }
                }
            } catch (e: Exception) {
                // Upload failed, clean file or retry later
                if (file.exists()) file.delete()
            } finally {
                isCapturing = false
            }
        }
    }

    // Custom LifecycleOwner implementation
    private class ServiceLifecycleOwner : LifecycleOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)

        init {
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
        }

        fun start() {
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }

        fun stop() {
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        }

        override val lifecycle: Lifecycle
            get() = lifecycleRegistry
    }
}
