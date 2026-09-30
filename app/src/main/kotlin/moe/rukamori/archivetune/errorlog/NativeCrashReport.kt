/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.errorlog

/**
 * Turns the tombstone Android keeps for a native crash into readable text: the signal and its
 * cause, the abort message, the crashing thread's backtrace and the process's last log lines.
 *
 * The tombstone is the protobuf that ApplicationExitInfo.getTraceInputStream returns for a native
 * crash on Android 12 and later; its schema is AOSP's system/core/debuggerd/proto/tombstone.proto.
 * Only the fields used here are decoded, so no generated protobuf classes are needed.
 */
internal object NativeCrashReport {
    private const val MAX_FRAMES_HEAD = 48
    private const val MAX_FRAMES_TAIL = 8
    private const val MAX_LOG_LINES = 60
    private const val MAX_LOG_MESSAGE_LENGTH = 300

    fun format(tombstone: ByteArray): String? =
        runCatching { decode(ProtoReader(tombstone)).render() }
            .getOrNull()
            ?.takeIf(String::isNotBlank)

    private fun decode(reader: ProtoReader): Tombstone {
        val tombstone = Tombstone()
        try {
            while (reader.hasMore()) {
                val tag = reader.readTag()
                when (tag.field) {
                    4 -> if (tag.isLengthDelimited) tombstone.timestamp = reader.readString() else reader.skip(tag)
                    5 -> if (tag.isVarint) tombstone.pid = reader.readVarint().toInt() else reader.skip(tag)
                    6 -> if (tag.isVarint) tombstone.tid = reader.readVarint().toInt() else reader.skip(tag)
                    9 -> if (tag.isLengthDelimited) tombstone.commandLine += reader.readString() else reader.skip(tag)
                    10 -> if (tag.isLengthDelimited) tombstone.signal = decodeSignal(reader.readMessage()) else reader.skip(tag)
                    14 -> if (tag.isLengthDelimited) tombstone.abortMessage = reader.readString() else reader.skip(tag)
                    15 -> if (tag.isLengthDelimited) decodeCause(reader.readMessage())?.let(tombstone.causes::add) else reader.skip(tag)
                    16 -> if (tag.isLengthDelimited) decodeThreadEntry(reader.readMessage())?.let { tombstone.threads += it } else reader.skip(tag)
                    18 -> if (tag.isLengthDelimited) tombstone.logs += decodeLogBuffer(reader.readMessage()) else reader.skip(tag)
                    else -> reader.skip(tag)
                }
            }
        } catch (e: IllegalStateException) {
            // A tombstone cut off by the read limit still yields everything decoded before the cut;
            // the signal and the threads come before the large memory maps.
        }
        return tombstone
    }

    private fun decodeSignal(reader: ProtoReader): Signal {
        val signal = Signal()
        while (reader.hasMore()) {
            val tag = reader.readTag()
            when (tag.field) {
                1 -> if (tag.isVarint) signal.number = reader.readVarint().toInt() else reader.skip(tag)
                2 -> if (tag.isLengthDelimited) signal.name = reader.readString() else reader.skip(tag)
                3 -> if (tag.isVarint) signal.code = reader.readVarint().toInt() else reader.skip(tag)
                4 -> if (tag.isLengthDelimited) signal.codeName = reader.readString() else reader.skip(tag)
                8 -> if (tag.isVarint) signal.hasFaultAddress = reader.readVarint() != 0L else reader.skip(tag)
                9 -> if (tag.isVarint) signal.faultAddress = reader.readVarint() else reader.skip(tag)
                else -> reader.skip(tag)
            }
        }
        return signal
    }

    private fun decodeCause(reader: ProtoReader): String? {
        var text: String? = null
        while (reader.hasMore()) {
            val tag = reader.readTag()
            if (tag.field == 1 && tag.isLengthDelimited) text = reader.readString() else reader.skip(tag)
        }
        return text?.takeIf(String::isNotBlank)
    }

    /** One entry of `map<uint32, Thread> threads`: key = 1, value = 2. */
    private fun decodeThreadEntry(reader: ProtoReader): NativeThread? {
        var thread: NativeThread? = null
        while (reader.hasMore()) {
            val tag = reader.readTag()
            if (tag.field == 2 && tag.isLengthDelimited) thread = decodeThread(reader.readMessage()) else reader.skip(tag)
        }
        return thread
    }

    private fun decodeThread(reader: ProtoReader): NativeThread {
        val thread = NativeThread()
        while (reader.hasMore()) {
            val tag = reader.readTag()
            when (tag.field) {
                1 -> if (tag.isVarint) thread.id = reader.readVarint().toInt() else reader.skip(tag)
                2 -> if (tag.isLengthDelimited) thread.name = reader.readString() else reader.skip(tag)
                4 -> if (tag.isLengthDelimited) thread.frames += decodeFrame(reader.readMessage()) else reader.skip(tag)
                7 -> if (tag.isLengthDelimited) thread.notes += reader.readString() else reader.skip(tag)
                else -> reader.skip(tag)
            }
        }
        return thread
    }

    private fun decodeFrame(reader: ProtoReader): Frame {
        val frame = Frame()
        while (reader.hasMore()) {
            val tag = reader.readTag()
            when (tag.field) {
                1 -> if (tag.isVarint) frame.relPc = reader.readVarint() else reader.skip(tag)
                4 -> if (tag.isLengthDelimited) frame.functionName = reader.readString() else reader.skip(tag)
                5 -> if (tag.isVarint) frame.functionOffset = reader.readVarint() else reader.skip(tag)
                6 -> if (tag.isLengthDelimited) frame.fileName = reader.readString() else reader.skip(tag)
                8 -> if (tag.isLengthDelimited) frame.buildId = reader.readString() else reader.skip(tag)
                else -> reader.skip(tag)
            }
        }
        return frame
    }

    private fun decodeLogBuffer(reader: ProtoReader): List<LogLine> {
        val lines = ArrayList<LogLine>()
        while (reader.hasMore()) {
            val tag = reader.readTag()
            if (tag.field == 2 && tag.isLengthDelimited) lines += decodeLogLine(reader.readMessage()) else reader.skip(tag)
        }
        return lines
    }

    private fun decodeLogLine(reader: ProtoReader): LogLine {
        val line = LogLine()
        while (reader.hasMore()) {
            val tag = reader.readTag()
            when (tag.field) {
                1 -> if (tag.isLengthDelimited) line.timestamp = reader.readString() else reader.skip(tag)
                3 -> if (tag.isVarint) line.tid = reader.readVarint().toInt() else reader.skip(tag)
                4 -> if (tag.isVarint) line.priority = reader.readVarint().toInt() else reader.skip(tag)
                5 -> if (tag.isLengthDelimited) line.tag = reader.readString() else reader.skip(tag)
                6 -> if (tag.isLengthDelimited) line.message = reader.readString() else reader.skip(tag)
                else -> reader.skip(tag)
            }
        }
        return line
    }

    private fun Tombstone.render(): String =
        buildString {
            val crashingThread = threads.firstOrNull { it.id == tid } ?: threads.firstOrNull()
            signal?.let { info ->
                append("signal ").append(info.number).append(" (").append(info.name).append("), code ")
                append(info.code).append(" (").append(info.codeName).append(")")
                if (info.hasFaultAddress) append(", fault addr 0x").append(java.lang.Long.toHexString(info.faultAddress))
                append('\n')
            }
            causes.forEach { cause -> append("Cause: ").append(cause).append('\n') }
            abortMessage?.takeIf(String::isNotBlank)?.let { append("Abort message: ").append(it).append('\n') }
            append("pid: ").append(pid).append(", tid: ").append(tid)
            crashingThread?.name?.takeIf(String::isNotBlank)?.let { append(", name: ").append(it) }
            if (commandLine.isNotEmpty()) append("  >>> ").append(commandLine.joinToString(" ")).append(" <<<")
            timestamp?.takeIf(String::isNotBlank)?.let { append("\nTimestamp: ").append(it) }
            append('\n')
            crashingThread?.let { thread ->
                thread.notes.forEach { note -> append("  NOTE: ").append(note).append('\n') }
                append("backtrace (").append(thread.frames.size).append(" frames):\n")
                val frames = thread.frames
                val shown =
                    if (frames.size <= MAX_FRAMES_HEAD + MAX_FRAMES_TAIL) {
                        frames.withIndex().toList()
                    } else {
                        frames.withIndex().take(MAX_FRAMES_HEAD) + frames.withIndex().toList().takeLast(MAX_FRAMES_TAIL)
                    }
                var previousIndex = -1
                shown.forEach { (index, frame) ->
                    if (previousIndex >= 0 && index != previousIndex + 1) {
                        append("  ... ").append(index - previousIndex - 1).append(" frames omitted ...\n")
                    }
                    previousIndex = index
                    append("  #").append(index.toString().padStart(2, '0')).append(" pc ")
                    append(java.lang.Long.toHexString(frame.relPc).padStart(16, '0')).append("  ")
                    append(frame.fileName.orEmpty())
                    frame.functionName?.takeIf(String::isNotBlank)?.let { name ->
                        append(" (").append(name).append('+').append(frame.functionOffset).append(')')
                    }
                    frame.buildId?.takeIf(String::isNotBlank)?.let { append(" (BuildId: ").append(it).append(')') }
                    append('\n')
                }
            }
            val lastLogs = logs.takeLast(MAX_LOG_LINES)
            if (lastLogs.isNotEmpty()) {
                append("last log lines:\n")
                lastLogs.forEach { line ->
                    append("  ").append(line.timestamp.orEmpty()).append(' ').append(line.tid).append(' ')
                    append(priorityLetter(line.priority)).append(' ').append(line.tag.orEmpty()).append(": ")
                    append(line.message.orEmpty().trimEnd().take(MAX_LOG_MESSAGE_LENGTH)).append('\n')
                }
            }
        }.trimEnd()

    private fun priorityLetter(priority: Int): Char =
        when (priority) {
            2 -> 'V'
            3 -> 'D'
            4 -> 'I'
            5 -> 'W'
            6 -> 'E'
            7 -> 'F'
            else -> '?'
        }

    private class Tombstone {
        var timestamp: String? = null
        var pid = 0
        var tid = 0
        val commandLine = ArrayList<String>()
        var signal: Signal? = null
        var abortMessage: String? = null
        val causes = ArrayList<String>()
        val threads = ArrayList<NativeThread>()
        val logs = ArrayList<LogLine>()
    }

    private class Signal {
        var number = 0
        var name = ""
        var code = 0
        var codeName = ""
        var hasFaultAddress = false
        var faultAddress = 0L
    }

    private class NativeThread {
        var id = 0
        var name: String? = null
        val frames = ArrayList<Frame>()
        val notes = ArrayList<String>()
    }

    private class Frame {
        var relPc = 0L
        var functionName: String? = null
        var functionOffset = 0L
        var fileName: String? = null
        var buildId: String? = null
    }

    private class LogLine {
        var timestamp: String? = null
        var tid = 0
        var priority = 0
        var tag: String? = null
        var message: String? = null
    }

    @JvmInline
    private value class Tag(
        val value: Int,
    ) {
        val field: Int get() = value ushr 3
        val wireType: Int get() = value and 0x7
        val isVarint: Boolean get() = wireType == 0
        val isLengthDelimited: Boolean get() = wireType == 2
    }

    /** Minimal reader of the protobuf wire format. */
    private class ProtoReader(
        private val buffer: ByteArray,
        private var position: Int = 0,
        private val limit: Int = buffer.size,
    ) {
        fun hasMore(): Boolean = position < limit

        fun readTag(): Tag = Tag(readVarint().toInt())

        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (shift < 64) {
                check(position < limit) { "Truncated varint" }
                val byte = buffer[position++].toInt()
                result = result or ((byte and 0x7F).toLong() shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
            }
            error("Malformed varint")
        }

        fun readString(): String {
            val length = readLength()
            val value = String(buffer, position, length, Charsets.UTF_8)
            position += length
            return value
        }

        fun readMessage(): ProtoReader {
            val length = readLength()
            val reader = ProtoReader(buffer, position, position + length)
            position += length
            return reader
        }

        fun skip(tag: Tag) {
            when (tag.wireType) {
                0 -> readVarint()
                1 -> advance(8)
                2 -> advance(readLength())
                5 -> advance(4)
                else -> error("Unsupported wire type ${tag.wireType}")
            }
        }

        private fun readLength(): Int {
            val length = readVarint()
            check(length >= 0 && length <= limit - position) { "Invalid length $length" }
            return length.toInt()
        }

        private fun advance(count: Int) {
            check(count <= limit - position) { "Truncated field" }
            position += count
        }
    }
}
