/*  Copyright (C) 2026 devindudeman

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.polar.pmd

import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.util.GB
import org.slf4j.LoggerFactory
import kotlin.math.abs

/**
 * The PMD ECG handshake and recording, without the BLE plumbing: the device support feeds it
 * control point indications and data notifications, and it writes commands back through
 * [Transport]. Start is GET settings, then START; stop is `03 00`.
 *
 * The H10 clock resets to 2019 after a shutdown, so a recording is anchored to the phone clock
 * at its first frame and spaced by the sensor frame timestamps; a jump in the sensor clock
 * re-anchors it.
 */
class PmdEcgRecorder @JvmOverloads constructor(
    private val device: GBDevice,
    private val transport: Transport,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxChunksPerRecord: Int = MAX_CHUNKS_PER_RECORD,
) {
    interface Transport {
        /** Writes a command to the PMD control point. */
        fun writeControlPoint(command: ByteArray, taskName: String)

        /** Recording ended, normally ([error] null) or because of [error]. */
        fun onRecordingStopped(error: String?)
    }

    enum class State { IDLE, GETTING_SETTINGS, STARTING, STREAMING }

    var state: State = State.IDLE
        @Synchronized get
        private set

    val isActive: Boolean
        @Synchronized get() = state != State.IDLE

    private val samplesPerRecord = maxChunksPerRecord * EcgRecordingSession.CHUNK_SAMPLES
    private var sampleRateHz = PmdConstants.H10_ECG_SAMPLE_RATE_HZ
    private var pendingSettings: ByteArray? = null
    private var strayStopSent = false
    private var finishedAt: Long? = null

    // per recording
    private var anchorPhoneMillis = 0L
    private var anchorSensorNanos = 0L
    private var previousFrameNanos: Long? = null
    private var lastSampleMillis = 0L
    private var frames = 0
    private var samples = 0L
    private var badFrames = 0
    private var consecutiveBadFrames = 0
    private var gaps = 0

    // per stored record; a recording rolls over to a new one every samplesPerRecord samples
    private var session: EcgRecordingSession? = null
    private var recordSamples = 0
    private var recordFrames = 0
    private var recordGaps = 0
    private var recordBadFrames = 0
    private var recordClockJumped = false
    private var rateRefNanos: Long? = null
    private var rateRefSamples = 0
    private var rateLastNanos = 0L
    private var rateLastSamples = 0

    @Synchronized
    fun start(): Boolean {
        if (state != State.IDLE) {
            LOG.warn("PMD ECG start ignored, already {}", state)
            return false
        }
        LOG.info("PMD ECG: requesting measurement settings")
        state = State.GETTING_SETTINGS
        strayStopSent = false
        pendingSettings = null
        previousFrameNanos = null
        frames = 0
        samples = 0
        badFrames = 0
        consecutiveBadFrames = 0
        gaps = 0
        sampleRateHz = PmdConstants.H10_ECG_SAMPLE_RATE_HZ
        transport.writeControlPoint(PmdConstants.getSettingsCommand(PmdConstants.MEASUREMENT_TYPE_ECG), "pmd ecg get settings")
        return true
    }

    /** Stops streaming and closes the recording. Sends the stop command unless already idle. */
    @Synchronized
    fun stop(reason: String) {
        if (state == State.IDLE) {
            LOG.debug("PMD ECG stop ({}) ignored, not recording", reason)
            return
        }
        LOG.info("PMD ECG: stopping ({}), state {}", reason, state)
        sendStop("pmd ecg stop")
        finish(null)
    }

    /** The link is gone: nothing can be sent, just close the recording. */
    @Synchronized
    fun onDisconnected(reason: String) {
        if (state == State.IDLE) {
            return
        }
        LOG.warn("PMD ECG: link lost while {} ({}), closing the recording", state, reason)
        finish(null)
    }

    /** Called some seconds after [start]; fails the start if no valid frame arrived. */
    @Synchronized
    fun onStartTimeout() {
        if (state != State.IDLE && frames == 0) {
            LOG.error("PMD ECG: no data in time, state {}", state)
            sendStop("pmd ecg stop after timeout")
            finish("no ECG data from the sensor")
        }
    }

    /** Result of a plain read of the control point: `0F <feature bitmask>`. */
    fun onFeatures(value: ByteArray) {
        if (value.size < 2 || (value[0].toInt() and 0xFF) != PmdConstants.CONTROL_POINT_FEATURES) {
            LOG.warn("PMD features: unexpected value {}", GB.lazyHexdump(value))
            return
        }
        val ecg = value[1].toInt() and 0x01 != 0
        LOG.info("PMD features: {} (ECG supported: {})", GB.lazyHexdump(value), ecg)
        if (!ecg) {
            LOG.warn("PMD features do not list ECG; starting it will probably fail")
        }
    }

    /** A control point indication, routed by its first byte. */
    @Synchronized
    fun onControlPoint(value: ByteArray) {
        if (value.isEmpty()) {
            LOG.warn("PMD control point: empty indication")
            return
        }
        when (value[0].toInt() and 0xFF) {
            PmdConstants.CONTROL_POINT_RESPONSE -> handleResponse(value)
            PmdConstants.OP_GET_MEASUREMENT_SETTINGS -> {
                // 01 here is not GET: the sensor stopped the listed measurement types on its own
                val types = value.drop(1).map { it.toInt() and PmdConstants.MEASUREMENT_TYPE_MASK }
                if (state != State.IDLE && PmdConstants.MEASUREMENT_TYPE_ECG in types) {
                    LOG.warn("PMD: sensor stopped ECG on its own: {}", GB.lazyHexdump(value))
                    finish("the sensor stopped the measurement")
                } else {
                    LOG.info("PMD: sensor stopped measurement types {} (ECG {})", types, state)
                }
            }
            PmdConstants.CONTROL_POINT_FEATURES -> LOG.debug("PMD: ignoring feature echo {}", GB.lazyHexdump(value))
            else -> LOG.warn("PMD control point: unknown indication {}", GB.lazyHexdump(value))
        }
    }

    private fun handleResponse(value: ByteArray) {
        val response = try {
            PmdControlPointParser.parseResponse(value)
        } catch (e: PmdParseException) {
            LOG.warn("PMD control point: unparseable response {}", GB.lazyHexdump(value), e)
            return
        }
        LOG.info(
            "PMD response: op {} type {} status {} ({}) more {} params {} (state {})",
            response.opCode, response.measurementType, response.statusCode, response.status,
            response.more, GB.lazyHexdump(response.parameters), state
        )
        if (response.measurementType != PmdConstants.MEASUREMENT_TYPE_ECG) {
            LOG.warn("PMD response for measurement type {} ignored", response.measurementType)
            return
        }
        when (response.opCode) {
            PmdConstants.OP_GET_MEASUREMENT_SETTINGS -> onSettings(response)
            PmdConstants.OP_REQUEST_MEASUREMENT_START -> onStartAck(response)
            PmdConstants.OP_STOP_MEASUREMENT -> LOG.info("PMD ECG stop acknowledged, status {}", response.status)
            else -> LOG.warn("PMD response to unexpected op code {}", response.opCode)
        }
    }

    private fun onSettings(response: PmdControlPointResponse) {
        if (state != State.GETTING_SETTINGS) {
            LOG.warn("PMD settings response while {}, ignoring", state)
            return
        }
        if (!response.isSuccess) {
            finish("get settings failed: ${response.status} (${response.statusCode})")
            return
        }
        // with `more` set, the next indication continues the parameters
        val parameters = (pendingSettings ?: ByteArray(0)) + response.parameters
        if (response.more) {
            pendingSettings = parameters
            return
        }
        pendingSettings = null
        val offered = try {
            PmdControlPointParser.parseSettings(parameters)
        } catch (e: PmdParseException) {
            LOG.warn("PMD settings unparseable, assuming the H10 defaults", e)
            PmdSettings()
        }
        LOG.info("PMD ECG settings offered: {}", offered)
        offered.factor?.let { LOG.info("PMD ECG: sensor reports factor {}, not applied to ECG", it) }
        val rate = choose("sample rate", offered.sampleRates, PmdConstants.H10_ECG_SAMPLE_RATE_HZ)
        val resolution = choose("resolution", offered.resolutions, PmdConstants.H10_ECG_RESOLUTION_BITS)
        if (rate == null || resolution == null) {
            finish("the sensor offers no valid ECG settings")
            return
        }
        sampleRateHz = rate
        val command = PmdConstants.startCommand(
            PmdConstants.MEASUREMENT_TYPE_ECG,
            linkedMapOf(PmdConstants.SETTING_SAMPLE_RATE to rate, PmdConstants.SETTING_RESOLUTION to resolution)
        )
        LOG.info("PMD ECG: starting at {} Hz, {} bit: {}", rate, resolution, GB.lazyHexdump(command))
        state = State.STARTING
        transport.writeControlPoint(command, "pmd ecg start")
    }

    /** [preferred] if offered, else the first valid offer; null if the sensor offers only invalid values. */
    private fun choose(name: String, offered: List<Int>, preferred: Int): Int? {
        if (offered.isEmpty()) {
            LOG.warn("PMD ECG: no {} offered, sending {}", name, preferred)
            return preferred
        }
        val valid = offered.filter { it > 0 }
        return when {
            valid.isEmpty() -> {
                LOG.error("PMD ECG: no valid {} offered ({})", name, offered)
                null
            }
            preferred in valid -> preferred
            else -> {
                LOG.warn("PMD ECG: {} {} not offered ({}), using {}", name, preferred, offered, valid[0])
                valid[0]
            }
        }
    }

    private fun onStartAck(response: PmdControlPointResponse) {
        if (state != State.STARTING && state != State.STREAMING) {
            LOG.warn("PMD start response while {}, ignoring", state)
            return
        }
        when {
            response.isSuccess -> {
                val ack = try {
                    PmdControlPointParser.parseSettings(response.parameters)
                } catch (e: PmdParseException) {
                    LOG.debug("PMD start ack parameters are not settings: {}", e.message)
                    PmdSettings()
                }
                ack.factor?.let { LOG.info("PMD ECG: start ack reports factor {}, not applied to ECG", it) }
            }
            response.status == PmdStatus.ALREADY_IN_STATE ->
                LOG.warn("PMD ECG already streaming (another app, or a lost connection); recording it")
            else -> {
                if (response.status == PmdStatus.INVALID_MTU) {
                    LOG.error("PMD ECG start rejected for the MTU; the requested MTU was probably not granted")
                }
                finish("start failed: ${response.status} (${response.statusCode})")
                return
            }
        }
        if (state == State.STARTING) {
            state = State.STREAMING
            LOG.info("PMD ECG streaming, waiting for frames")
        }
    }

    /** A notification from the PMD data characteristic. */
    @Synchronized
    fun onData(value: ByteArray) {
        if (state == State.IDLE) {
            onStrayData(value)
            return
        }
        if (state == State.GETTING_SETTINGS) {
            LOG.debug("PMD data before START, ignored")
            return
        }
        if (value.isNotEmpty() && (value[0].toInt() and PmdConstants.MEASUREMENT_TYPE_MASK) != PmdConstants.MEASUREMENT_TYPE_ECG) {
            LOG.debug("PMD data for measurement type {} ignored", value[0].toInt() and PmdConstants.MEASUREMENT_TYPE_MASK)
            return
        }
        val frame = try {
            PmdEcgFrameParser.parse(value)
        } catch (e: PmdParseException) {
            onBadFrame(value, e)
            return
        }
        consecutiveBadFrames = 0
        if (frame.samplesMicroVolts.isEmpty()) {
            LOG.warn("PMD ECG: frame without samples")
            return
        }
        if (state == State.STARTING) {
            LOG.warn("PMD ECG: frames before the start acknowledgement, recording anyway")
            state = State.STREAMING
        }
        val n = frame.samplesMicroVolts.size
        val ts = frame.lastSampleTimestampNanosPolarEpoch
        val stepMillis = 1000.0 / sampleRateHz

        val prev = previousFrameNanos
        if (prev == null) {
            val now = clock()
            anchorPhoneMillis = now
            anchorSensorNanos = ts
            LOG.info(
                "PMD ECG first frame: {} samples, sensor time {} (plausible wall clock: {}), {} bytes, first values {}",
                n, frame.lastSampleUnixMillis, frame.isClockPlausible(now), value.size,
                frame.samplesMicroVolts.take(5)
            )
            openRecord(now - Math.round((n - 1) * stepMillis))
        } else {
            val delta = ts - prev
            val expected = n * 1e9 / sampleRateHz
            if (delta <= 0 || delta > MAX_FRAME_DELTA_NANOS) {
                LOG.warn("PMD ECG: sensor clock jumped by {} ms before frame {}, re-anchoring", delta / 1_000_000L, frames)
                anchorPhoneMillis = lastSampleMillis + Math.round(n * stepMillis)
                anchorSensorNanos = ts
                recordClockJumped = true
            } else if (delta > expected * 1.5) {
                gaps++
                recordGaps++
                LOG.warn("PMD ECG: gap of {} ms before frame {} (~{} samples lost)", Math.round((delta - expected) / 1e6), frames, Math.round((delta - expected) * sampleRateHz / 1e9))
            }
        }
        lastSampleMillis = anchorPhoneMillis + (ts - anchorSensorNanos) / 1_000_000L

        val values = frame.samplesMicroVolts
        var offset = 0
        while (offset < n) {
            if (recordSamples >= samplesPerRecord) {
                rollOver(lastSampleMillis - Math.round((n - 1 - offset) * stepMillis))
            }
            val take = minOf(samplesPerRecord - recordSamples, n - offset)
            val part = if (take == n) values else values.copyOfRange(offset, offset + take)
            offset += take
            if (requireNotNull(session).append(part, lastSampleMillis - Math.round((n - offset) * stepMillis))) {
                samples += take
                recordSamples += take
            } else {
                // dropped because storage fell behind: a hole in the stored samples, like a radio gap
                gaps++
                recordGaps++
            }
        }
        if (rateRefNanos == null) {
            rateRefNanos = ts
            rateRefSamples = recordSamples
        }
        rateLastNanos = ts
        rateLastSamples = recordSamples
        previousFrameNanos = ts
        frames++
        recordFrames++
        if (frames % 60 == 0) {
            LOG.info(
                "PMD ECG: {} frames, {} samples, {} gaps, {} bad frames, drift vs phone {} ms",
                frames, samples, gaps, badFrames, lastSampleMillis - clock()
            )
        }
    }

    /** Data while idle: a stream left running by an earlier connection, or frames still in flight after a stop. */
    private fun onStrayData(value: ByteArray) {
        val since = finishedAt?.let { clock() - it }
        if (strayStopSent || (since != null && since <= STRAY_STOP_GRACE_MILLIS)) {
            return
        }
        LOG.warn("PMD data while idle (left over from an earlier connection?), sending stop: {}", GB.lazyHexdump(value, 0, minOf(value.size, 16)))
        sendStop("pmd ecg stop stray stream")
    }

    private fun onBadFrame(value: ByteArray, e: PmdParseException) {
        badFrames++
        recordBadFrames++
        consecutiveBadFrames++
        if (badFrames <= 5) {
            LOG.warn("PMD ECG: dropping bad frame #{} ({}): {}", badFrames, e.message, GB.lazyHexdump(value, 0, minOf(value.size, 32)))
        }
        if (consecutiveBadFrames >= MAX_CONSECUTIVE_BAD_FRAMES) {
            LOG.error("PMD ECG: {} bad frames in a row, stopping", consecutiveBadFrames)
            sendStop("pmd ecg stop after bad frames")
            finish("no valid ECG frames")
        }
    }

    private fun openRecord(firstSampleMillis: Long) {
        session = EcgRecordingSession.start(device, firstSampleMillis, sampleRateHz.toFloat(), ::onStoreFailed)
        recordSamples = 0
        recordFrames = 0
        recordGaps = 0
        recordBadFrames = 0
        recordClockJumped = false
        rateRefNanos = null
    }

    private fun rollOver(firstSampleMillis: Long) {
        LOG.info("PMD ECG: record full at {} samples, continuing in a new record", recordSamples)
        requireNotNull(session).close(measuredRate(), recordGaps)
        openRecord(firstSampleMillis)
    }

    private fun sendStop(taskName: String) {
        strayStopSent = true
        transport.writeControlPoint(PmdConstants.stopCommand(PmdConstants.MEASUREMENT_TYPE_ECG), taskName)
    }

    /** The session could not create its record; called on its storage thread. */
    @Synchronized
    private fun onStoreFailed(failed: EcgRecordingSession) {
        if (session !== failed) {
            return
        }
        sendStop("pmd ecg stop after db error")
        finish("could not save the recording")
    }

    private fun finish(error: String?) {
        val s = session
        session = null
        pendingSettings = null
        if (s != null) {
            s.close(measuredRate(), recordGaps)
            LOG.info("PMD ECG recording finished: {} frames, {} samples, {} gaps, {} bad frames", frames, samples, gaps, badFrames)
        }
        state = State.IDLE
        finishedAt = clock()
        if (error != null) {
            LOG.error("PMD ECG recording failed: {}", error)
        }
        transport.onRecordingStopped(error)
    }

    /** Rate of the current record measured over the sensor timestamps; null if too short or not trustworthy. */
    private fun measuredRate(): Float? {
        val ref = rateRefNanos ?: return null
        val span = rateLastNanos - ref
        if (recordFrames < 10 || span <= 0) {
            return null
        }
        if (recordClockJumped || recordGaps > 0 || recordBadFrames > 0) {
            // Lost samples are not padded and a clock jump breaks the span, so a measured rate
            // would mislead. Upgrade path: pad gaps with a sentinel, or store frame timestamps.
            LOG.warn("PMD ECG: clock jump {}, {} gaps, {} bad frames: keeping the nominal rate", recordClockJumped, recordGaps, recordBadFrames)
            return null
        }
        val rate = (rateLastSamples - rateRefSamples) * 1e9 / span
        if (abs(rate - sampleRateHz) > sampleRateHz * 0.05) {
            LOG.warn("PMD ECG: measured rate {} Hz is implausible (nominal {} Hz), keeping nominal", rate, sampleRateHz)
            return null
        }
        LOG.info("PMD ECG: measured rate {} Hz (nominal {} Hz)", rate, sampleRateHz)
        return rate.toFloat()
    }

    companion object {
        private val LOG = LoggerFactory.getLogger(PmdEcgRecorder::class.java)

        /**
         * Chunks per stored record, one hour at 130 Hz. The ECG detail view loads a whole record
         * into memory (sample and chart objects, ~220 MB for 8 h), so long recordings roll over
         * into consecutive records until a windowed viewer exists. No samples are lost.
         */
        const val MAX_CHUNKS_PER_RECORD = 3600

        /** Bad frames in a row after which the sensor is assumed to send nothing usable. */
        const val MAX_CONSECUTIVE_BAD_FRAMES = 20

        /** Frame spacing beyond which the sensor clock is assumed to have jumped, not a radio gap. */
        private const val MAX_FRAME_DELTA_NANOS = 60_000_000_000L

        /** Frames still in flight after a stop are not a stray stream. */
        private const val STRAY_STOP_GRACE_MILLIS = 1_000L
    }
}
