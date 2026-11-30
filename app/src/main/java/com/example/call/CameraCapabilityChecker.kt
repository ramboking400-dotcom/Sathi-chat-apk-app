package com.example.call

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.util.Size
import com.example.data.model.VideoQualityOption

data class QualitySupportInfo(
    val option: VideoQualityOption,
    val isSupported: Boolean,
    val captureWidth: Int,
    val captureHeight: Int,
    val reason: String
)

object CameraCapabilityChecker {

    fun inspectDeviceCapabilities(context: Context): List<QualitySupportInfo> {
        val cameraSizes = queryMaxCameraOutputSizes(context)
        val encoderMax = queryMaxVideoEncoderSize()

        return VideoQualityOption.entries.map { option ->
            val maxCamWidth = cameraSizes.maxOfOrNull { maxOf(it.width, it.height) } ?: 0
            val maxCamHeight = cameraSizes.maxOfOrNull { minOf(it.width, it.height) } ?: 0

            val cameraSupports = cameraSizes.any { size ->
                val w = maxOf(size.width, size.height)
                val h = minOf(size.width, size.height)
                w >= option.width && h >= option.height
            }

            // Custom dimensions for non-standard 1000p / 700p: check if camera can supply at least
            // the target height & width (or nearest higher sensor capture size scaled cleanly)
            val customCameraCapable = when (option) {
                VideoQualityOption.UHD_4K -> cameraSupports
                VideoQualityOption.HD_1000P -> maxCamHeight >= 1000 && maxCamWidth >= 1280
                VideoQualityOption.HD_700P -> maxCamHeight >= 700 && maxCamWidth >= 960
            }

            val encoderSupports = encoderMax.first >= option.width && encoderMax.second >= option.height

            val supported = customCameraCapable && encoderSupports
            val reason = when {
                cameraSizes.isEmpty() -> "No camera sensor detected on this device."
                !customCameraCapable -> "Camera sensor max is ${maxCamWidth}x${maxCamHeight}; cannot supply ${option.label}."
                !encoderSupports -> "Hardware video encoder max (${encoderMax.first}x${encoderMax.second}) cannot encode ${option.label}."
                else -> "Hardware supported (${option.width}x${option.height} @ ${option.fps}fps)"
            }

            QualitySupportInfo(
                option = option,
                isSupported = supported,
                captureWidth = option.width,
                captureHeight = option.height,
                reason = reason
            )
        }
    }

    private fun queryMaxCameraOutputSizes(context: Context): List<Size> {
        val sizes = mutableListOf<Size>()
        runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return emptyList()
            for (cameraId in manager.cameraIdList) {
                val chars = manager.getCameraCharacteristics(cameraId)
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: continue
                map.getOutputSizes(SurfaceTexture::class.java)?.let { sizes.addAll(it) }
            }
        }
        return sizes
    }

    private fun queryMaxVideoEncoderSize(): Pair<Int, Int> {
        var maxW = 1280
        var maxH = 720
        runCatching {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            for (info in list.codecInfos) {
                if (!info.isEncoder) continue
                for (type in info.supportedTypes) {
                    if (type.startsWith("video/")) {
                        val caps = info.getCapabilitiesForType(type)
                        val vc = caps.videoCapabilities ?: continue
                        val w = vc.supportedWidths.upper
                        val h = vc.supportedHeights.upper
                        if (w * h > maxW * maxH) {
                            maxW = w
                            maxH = h
                        }
                    }
                }
            }
        }
        return maxW to maxH
    }
}
