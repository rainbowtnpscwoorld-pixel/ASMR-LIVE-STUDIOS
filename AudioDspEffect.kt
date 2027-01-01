package com.asmr.livestudio

import android.content.Context
import com.pedro.encoder.input.audio.CustomAudioEffect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.pow

class AudioDspEffect(
    context: Context,
    private val onLevelChanged: (Float) -> Unit,
    private val onSpectrumChanged: (FloatArray) -> Unit = {}
) : CustomAudioEffect() {

    companion object {
        const val SAMPLE_RATE = 44100

        val BAND_FREQUENCIES = intArrayOf(
            31, 62, 125, 250, 500,
            1000, 2000, 4000, 8000, 16000
        )

        private const val BAND_COUNT = 10
    }

    private val prefs = context.getSharedPreferences(
        "asmr_audio_settings",
        Context.MODE_PRIVATE
    )

    @Volatile
    var muted = prefs.getBoolean("audio_muted", false)
        set(value) {
            field = value
            prefs.edit().putBoolean("audio_muted", value).apply()
        }

    @Volatile
    var noiseSuppression = prefs.getBoolean("noise_suppression", true)
        set(value) {
            field = value
            prefs.edit().putBoolean("noise_suppression", value).apply()
        }

    @Volatile
    var noiseGate = prefs.getBoolean("noise_gate", false)
        set(value) {
            field = value
            prefs.edit().putBoolean("noise_gate", value).apply()
        }

    @Volatile
    var gateThreshold = prefs.getInt("gate_threshold", 700)
        set(value) {
            field = value.coerceIn(100, 5000)
            prefs.edit().putInt("gate_threshold", field).apply()
        }

    @Volatile
    private var equalizerEnabled =
        prefs.getBoolean("equalizer", true)

    // MainActivity-யின் பழைய equalizer switch-க்கும் பொருந்தும்.
    var equalizer: Boolean
        get() = equalizerEnabled
        set(value) {
            setEqualizerEnabled(value)
        }

    @Volatile
    private var gains = FloatArray(BAND_COUNT) { index ->
        prefs.getInt("eq_band_$index", 50)
            .coerceIn(0, 100)
            .toFloat()
    }

    private data class Biquad(
        val b0: Float,
        val b1: Float,
        val b2: Float,
        val a1: Float,
        val a2: Float
    )

    @Volatile
    private var coefficients = buildCoefficients(gains)

    private val z1 = Array(BAND_COUNT) { FloatArray(2) }
    private val z2 = Array(BAND_COUNT) { FloatArray(2) }
    private val spectrumSmooth = FloatArray(BAND_COUNT)

    fun setEqualizerEnabled(enabled: Boolean) {
        equalizerEnabled = enabled
        prefs.edit().putBoolean("equalizer", enabled).apply()
    }

    fun isEqualizerEnabled(): Boolean = equalizerEnabled

    fun setBandGain(index: Int, value: Int) {
        if (index !in 0 until BAND_COUNT) return

        val updated = gains.copyOf()
        updated[index] = value.coerceIn(0, 100).toFloat()

        gains = updated
        coefficients = buildCoefficients(updated)

        prefs.edit()
            .putInt("eq_band_$index", updated[index].toInt())
            .apply()
    }

    fun getBandGain(index: Int): Int {
        if (index !in 0 until BAND_COUNT) return 50
        return gains[index].toInt()
    }

    fun getAllBandGains(): IntArray {
        return IntArray(BAND_COUNT) {
            gains[it].toInt()
        }
    }

    // பழைய 3-band UI compatibility.
    var bass: Int
        get() = getBandGain(2)
        set(value) = setBandGain(2, value)

    var mid: Int
        get() = getBandGain(5)
        set(value) = setBandGain(5, value)

    var treble: Int
        get() = getBandGain(8)
        set(value) = setBandGain(8, value)

    private fun buildCoefficients(
        values: FloatArray
    ): Array<Biquad> {

        return Array(BAND_COUNT) { index ->

            val frequency = BAND_FREQUENCIES[index].toDouble()
            val db = ((values[index].toDouble() - 50.0) / 50.0) * 12.0

            val amplitude = 10.0.pow(db / 40.0)
            val q = 1.0

            val omega = 2.0 * PI * frequency / SAMPLE_RATE
            val alpha = sin(omega) / (2.0 * q)
            val cosine = cos(omega)

            val a0 = 1.0 + alpha / amplitude

            Biquad(
                ((1.0 + alpha * amplitude) / a0).toFloat(),
                ((-2.0 * cosine) / a0).toFloat(),
                ((1.0 - alpha * amplitude) / a0).toFloat(),
                ((-2.0 * cosine) / a0).toFloat(),
                ((1.0 - alpha / amplitude) / a0).toFloat()
            )
        }
    }

    override fun process(pcmBuffer: ByteArray): ByteArray {

        if (pcmBuffer.size < 4) return pcmBuffer

        if (muted) {
            pcmBuffer.fill(0)
            onLevelChanged(0f)
            onSpectrumChanged(FloatArray(BAND_COUNT))
            return pcmBuffer
        }

        val frameCount = pcmBuffer.size / 4
        if (frameCount <= 0) return pcmBuffer

        val activeCoefficients = coefficients
        val useEq = equalizerEnabled
        val useGate = noiseGate
        val useSuppression = noiseSuppression
        val threshold = gateThreshold

        var sumSquares = 0.0

        for (frame in 0 until frameCount) {
            val offset = frame * 4

            val left = readPcm(pcmBuffer, offset)
            val right = readPcm(pcmBuffer, offset + 2)

            val mono = (left + right) * 0.5
            sumSquares += mono * mono
        }

        val rms = sqrt(sumSquares / frameCount)

        onLevelChanged(
            (rms / 12000.0).toFloat().coerceIn(0f, 1f)
        )

        calculateSpectrum(pcmBuffer, frameCount)

        for (frame in 0 until frameCount) {

            val offset = frame * 4

            for (channel in 0..1) {

                val sampleOffset = offset + channel * 2
                val original = readPcm(pcmBuffer, sampleOffset)

                var value = original.toFloat()

                if (useGate && abs(value) < threshold) {
                    value = 0f
                } else {

                    if (useSuppression && abs(value) < 450f) {
                        value *= 0.35f
                    }

                    if (useEq) {

                        for (band in 0 until BAND_COUNT) {

                            val c = activeCoefficients[band]

                            val output =
                                c.b0 * value + z1[band][channel]

                            z1[band][channel] =
                                c.b1 * value -
                                c.a1 * output +
                                z2[band][channel]

                            z2[band][channel] =
                                c.b2 * value -
                                c.a2 * output

                            value = output
                        }
                    }
                }

                writePcm(
                    pcmBuffer,
                    sampleOffset,
                    value.toInt().coerceIn(-32768, 32767)
                )
            }
        }

        return pcmBuffer
    }

    private fun calculateSpectrum(
        buffer: ByteArray,
        frameCount: Int
    ) {

        val result = FloatArray(BAND_COUNT)

        if (frameCount < 8) {
            onSpectrumChanged(result)
            return
        }

        for (band in 0 until BAND_COUNT) {

            val omega =
                2.0 * PI * BAND_FREQUENCIES[band] / SAMPLE_RATE

            val coefficient = 2.0 * cos(omega)

            var q1 = 0.0
            var q2 = 0.0

            for (frame in 0 until frameCount) {

                val offset = frame * 4

                val left = readPcm(buffer, offset)
                val right = readPcm(buffer, offset + 2)

                val sample = (left + right) * 0.5

                val q0 = sample + coefficient * q1 - q2

                q2 = q1
                q1 = q0
            }

            val power =
                q1 * q1 + q2 * q2 - coefficient * q1 * q2

            val magnitude =
                sqrt(power.coerceAtLeast(0.0)) / frameCount

            val db =
                20.0 * ln(magnitude + 1.0) / ln(10.0)

            val normalized =
                (db / 45.0).toFloat().coerceIn(0f, 1f)

            spectrumSmooth[band] =
                spectrumSmooth[band] * 0.65f +
                normalized * 0.35f

            result[band] = spectrumSmooth[band]
        }

        onSpectrumChanged(result)
    }

    private fun readPcm(
        buffer: ByteArray,
        offset: Int
    ): Int {
        return (
            (buffer[offset].toInt() and 0xFF) or
            (buffer[offset + 1].toInt() shl 8)
        ).toShort().toInt()
    }

    private fun writePcm(
        buffer: ByteArray,
        offset: Int,
        value: Int
    ) {
        buffer[offset] = (value and 0xFF).toByte()
        buffer[offset + 1] =
            ((value shr 8) and 0xFF).toByte()
    }
}
