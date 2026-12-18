package online.shpyn.easy.core.diag

/**
 * #57: why a process of the app ended, as Android reports it (ApplicationExitInfo), in a form safe to keep and
 * to show: time, which process, the system reason code and at most the name of the exception class.
 * Never the description text itself: it may carry addresses, paths or parts of a config.
 */
data class ExitRecord(val timeMs: Long, val process: Process, val reason: Int, val exception: String?) {

    enum class Process(val key: String) { APP("app"), VPN("vpn"), TASKS("tasks"), OTHER("other") }

    /** One line for storage and logcat: `time|process|reason|exception`. */
    fun encode(): String = listOf(timeMs, process.key, reason, exception.orEmpty()).joinToString("|")

    val reasonName: String get() = REASON_NAMES[reason] ?: "REASON_$reason"

    companion object {
        // ApplicationExitInfo.REASON_* (API 30+), copied so the pure module does not depend on Android.
        const val SIGNALED = 2
        const val LOW_MEMORY = 3
        const val CRASH = 4
        const val CRASH_NATIVE = 5
        const val ANR = 6
        const val INITIALIZATION_FAILURE = 7
        const val EXCESSIVE_RESOURCE_USAGE = 9
        const val FREEZER = 14

        /** Ends worth a record. Normal ends (user swipe, stopSelf, app update) are left out. */
        val ABNORMAL = setOf(SIGNALED, LOW_MEMORY, CRASH, CRASH_NATIVE, ANR, INITIALIZATION_FAILURE, EXCESSIVE_RESOURCE_USAGE, FREEZER)

        private val REASON_NAMES = mapOf(
            SIGNALED to "SIGNALED", LOW_MEMORY to "LOW_MEMORY", CRASH to "CRASH", CRASH_NATIVE to "CRASH_NATIVE", ANR to "ANR",
            INITIALIZATION_FAILURE to "INITIALIZATION_FAILURE", EXCESSIVE_RESOURCE_USAGE to "EXCESSIVE_RESOURCE_USAGE", FREEZER to "FREEZER",
        )

        // A Java-like class name ending in Exception or Error, optionally qualified and nested.
        private val EXCEPTION = Regex("""\b(?:[a-zA-Z_][\w]*\.)*(?:[A-Z][\w]*\$)*([A-Z][\w]*(?:Exception|Error))\b""")

        /** Process of [processName] (`online.shpyn.easy`, `online.shpyn.easy:daemon`, ...). */
        fun processOf(processName: String?, packageName: String): Process = when (processName) {
            packageName -> Process.APP
            "$packageName:daemon" -> Process.VPN
            "$packageName:tasks" -> Process.TASKS
            else -> Process.OTHER
        }

        /** Only the simple exception class name from [description], or null. Nothing else of the text is kept. */
        fun exceptionOf(description: String?): String? =
            description?.let { EXCEPTION.find(it)?.groupValues?.get(1) }?.take(80)

        /**
         * Java crashes reach the system as just "crash"; the app's own handler kept `time|process|ClassName` of the
         * last one ([fatalMark]). Puts that class name on the matching crash record (same process, within 15 s).
         */
        fun attachFatal(records: List<ExitRecord>, fatalMark: String?, packageName: String): List<ExitRecord> {
            val p = fatalMark?.split("|")?.takeIf { it.size == 3 } ?: return records
            val time = p[0].toLongOrNull() ?: return records
            val process = processOf(p[1], packageName)
            val cls = p[2].takeIf { EXCEPTION.matches(it) } ?: return records
            return records.map {
                if (it.reason == CRASH && it.exception == null && it.process == process && kotlin.math.abs(it.timeMs - time) < 15_000)
                    it.copy(exception = cls) else it
            }
        }

        fun decode(line: String): ExitRecord? {
            val p = line.split("|")
            if (p.size != 4) return null
            val time = p[0].toLongOrNull() ?: return null
            val process = Process.entries.firstOrNull { it.key == p[1] } ?: Process.OTHER
            val reason = p[2].toIntOrNull() ?: return null
            return ExitRecord(time, process, reason, p[3].ifEmpty { null })
        }

        /**
         * New abnormal ends since [seenUpToMs], newest first, merged with [kept] and cut to [limit].
         * Returns the records to keep and the new "seen up to" mark.
         */
        fun merge(kept: List<ExitRecord>, fresh: List<ExitRecord>, seenUpToMs: Long, limit: Int = 5): Pair<List<ExitRecord>, Long> {
            val added = fresh.filter { it.timeMs > seenUpToMs && it.reason in ABNORMAL }
            val mark = (fresh.maxOfOrNull { it.timeMs } ?: seenUpToMs).coerceAtLeast(seenUpToMs)
            return (added + kept).distinct().sortedByDescending { it.timeMs }.take(limit) to mark
        }
    }
}
