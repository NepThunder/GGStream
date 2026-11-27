package com.livestream.dual

import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface

class CameraCapture(private val context: Context) {
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    fun start(surfaces: List<Surface>, onError: (String) -> Unit) {
        val thread = HandlerThread("camera-bg").apply { start() }
        bgThread = thread
        val handler = Handler(thread.looper)
        bgHandler = handler
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = try {
            manager.cameraIdList.firstOrNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
            } ?: manager.cameraIdList.firstOrNull()
        } catch (e: Exception) {
            onError("camera list failed: ${e.message}")
            return
        }
        if (cameraId == null) {
            onError("no camera found")
            return
        }
        try {
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    camera = device
                    createSession(device, surfaces, handler, onError)
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    camera = null
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    camera = null
                    onError("camera error $error")
                }
            }, handler)
        } catch (e: SecurityException) {
            onError("camera permission missing")
        } catch (e: Exception) {
            onError("open camera failed: ${e.message}")
        }
    }

    private fun createSession(
        device: CameraDevice,
        surfaces: List<Surface>,
        handler: Handler,
        onError: (String) -> Unit
    ) {
        try {
            val request = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                for (surface in surfaces) addTarget(surface)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
            }.build()
            device.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    this@CameraCapture.session = session
                    try {
                        session.setRepeatingRequest(request, null, handler)
                    } catch (e: Exception) {
                        onError("repeating request failed: ${e.message}")
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    onError("camera session configure failed")
                }
            }, handler)
        } catch (e: Exception) {
            onError("create session failed: ${e.message}")
        }
    }

    fun stop() {
        try {
            session?.close()
        } catch (_: Exception) {
        }
        try {
            camera?.close()
        } catch (_: Exception) {
        }
        session = null
        camera = null
        bgThread?.quitSafely()
        bgThread = null
        bgHandler = null
    }
}
