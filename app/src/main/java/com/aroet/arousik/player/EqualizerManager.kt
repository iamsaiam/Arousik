@file:Suppress("DEPRECATION")

package com.aroet.arousik.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.os.Build

data class EqBandInfo(
    val bandIndex: Short,
    val centerFreqHz: Int,
    val minLevelMilliBel: Short,
    val maxLevelMilliBel: Short,
    var currentLevelMilliBel: Short
)

class EqualizerManager {
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    var isEnabled: Boolean = true
        private set

    fun initAudioEffects(audioSessionId: Int) {
        try {
            release()
            if (audioSessionId > 0) {
                try {
                    equalizer = Equalizer(0, audioSessionId).apply { enabled = isEnabled }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                try {
                    bassBoost = BassBoost(0, audioSessionId).apply { enabled = isEnabled }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                try {
                    virtualizer = Virtualizer(0, audioSessionId).apply { enabled = isEnabled }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                    try {
                        loudnessEnhancer = LoudnessEnhancer(audioSessionId).apply { enabled = isEnabled }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
        try {
            equalizer?.enabled = enabled
            bassBoost?.enabled = enabled
            virtualizer?.enabled = enabled
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                loudnessEnhancer?.enabled = enabled
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun getBands(): List<EqBandInfo> {
        val list = mutableListOf<EqBandInfo>()
        val eq = equalizer ?: return defaultBands()
        try {
            val numBands = eq.numberOfBands
            val range = eq.bandLevelRange
            val min = range[0]
            val max = range[1]

            for (i in 0 until numBands) {
                val band = i.toShort()
                val freq = eq.getCenterFreq(band) / 1000 // mHz -> Hz
                val current = eq.getBandLevel(band)
                list.add(EqBandInfo(band, freq, min, max, current))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        if (list.isEmpty()) return defaultBands()
        return list
    }

    private fun defaultBands(): List<EqBandInfo> {
        return listOf(
            EqBandInfo(0, 60, -1500, 1500, 0),
            EqBandInfo(1, 230, -1500, 1500, 0),
            EqBandInfo(2, 910, -1500, 1500, 0),
            EqBandInfo(3, 3600, -1500, 1500, 0),
            EqBandInfo(4, 14000, -1500, 1500, 0)
        )
    }

    fun setBandLevel(band: Short, levelMilliBel: Short) {
        try {
            equalizer?.setBandLevel(band, levelMilliBel)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun getPresets(): List<String> {
        val list = mutableListOf<String>()
        val eq = equalizer ?: return defaultPresets()
        try {
            val count = eq.numberOfPresets
            for (i in 0 until count) {
                list.add(eq.getPresetName(i.toShort()))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        if (list.isEmpty()) return defaultPresets()
        return list
    }

    private fun defaultPresets(): List<String> {
        return listOf("Normal", "Flat", "Bass Booster", "Rock", "Pop", "Jazz", "Classical", "Heavy Metal", "Vocal")
    }

    fun usePreset(presetIndex: Short) {
        try {
            equalizer?.usePreset(presetIndex)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun setBassBoostStrength(strengthPercent: Int) {
        try {
            val milliStrength = ((strengthPercent / 100f) * 1000).toInt().toShort().coerceIn(0, 1000)
            bassBoost?.setStrength(milliStrength)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun setVirtualizerStrength(strengthPercent: Int) {
        try {
            val milliStrength = ((strengthPercent / 100f) * 1000).toInt().toShort().coerceIn(0, 1000)
            virtualizer?.setStrength(milliStrength)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun setLoudnessGain(gainMb: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            try {
                loudnessEnhancer?.setTargetGain(gainMb.coerceIn(0, 1000))
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun release() {
        try {
            equalizer?.release()
            bassBoost?.release()
            virtualizer?.release()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                loudnessEnhancer?.release()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
    }
}
