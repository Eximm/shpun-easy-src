package online.shpyn.easy.core.diag

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** #57: crash records keep only time, process, reason and the exception class name. */
class ExitRecordTest {
    private val pkg = "online.shpyn.easy"

    @Test
    fun `only the exception class name is kept from the description`() {
        // Shape of the system text from the emulator run of 0.6.18; test values.
        val d = "android.app.RemoteServiceException\$ForegroundServiceDidNotStartInTimeException: Context.startForegroundService() " +
            "did not then call Service.startForeground(): ServiceRecord{a0426e3 u0 online.shpyn.easy/com.v2ray.ang.service.CoreTestService}"
        assertEquals("ForegroundServiceDidNotStartInTimeException", ExitRecord.exceptionOf(d))
        assertEquals("IllegalStateException", ExitRecord.exceptionOf("java.lang.IllegalStateException: server 203.0.113.7:443 token=abc"))
        assertNull(ExitRecord.exceptionOf("signal 6 (SIGABRT) at 203.0.113.7"))
        assertNull(ExitRecord.exceptionOf(null))
    }

    @Test
    fun `process names map to app parts`() {
        assertEquals(ExitRecord.Process.APP, ExitRecord.processOf(pkg, pkg))
        assertEquals(ExitRecord.Process.VPN, ExitRecord.processOf("$pkg:daemon", pkg))
        assertEquals(ExitRecord.Process.TASKS, ExitRecord.processOf("$pkg:tasks", pkg))
        assertEquals(ExitRecord.Process.OTHER, ExitRecord.processOf("$pkg:bg", pkg))
    }

    @Test
    fun `encode and decode round trip`() {
        val r = ExitRecord(1_766_000_000_000, ExitRecord.Process.TASKS, ExitRecord.CRASH, "ForegroundServiceDidNotStartInTimeException")
        assertEquals(r, ExitRecord.decode(r.encode()))
        assertEquals(r.copy(exception = null), ExitRecord.decode(r.copy(exception = null).encode()))
        assertNull(ExitRecord.decode("garbage"))
    }

    @Test
    fun `merge keeps abnormal new ends, newest first, and moves the mark`() {
        val old = ExitRecord(100, ExitRecord.Process.APP, ExitRecord.ANR, null)
        val fresh = listOf(
            ExitRecord(300, ExitRecord.Process.TASKS, ExitRecord.CRASH, "X"),
            ExitRecord(250, ExitRecord.Process.APP, 10 /* USER_REQUESTED */, null),
            ExitRecord(90, ExitRecord.Process.VPN, ExitRecord.CRASH_NATIVE, null), // seen before
        )
        val (kept, mark) = ExitRecord.merge(listOf(old), fresh, seenUpToMs = 100)
        assertEquals(listOf(300L, 100L), kept.map { it.timeMs })
        assertEquals(300L, mark)
        val (again, mark2) = ExitRecord.merge(kept, fresh, mark)
        assertEquals(kept, again)
        assertEquals(300L, mark2)
    }

    @Test
    fun `the app's own fatal mark names the exception of a matching crash`() {
        val crash = ExitRecord(1_000_000, ExitRecord.Process.TASKS, ExitRecord.CRASH, null)
        val other = ExitRecord(1_000_000, ExitRecord.Process.APP, ExitRecord.CRASH, null)
        val mark = "999500|$pkg:tasks|ForegroundServiceDidNotStartInTimeException"
        val out = ExitRecord.attachFatal(listOf(crash, other), mark, pkg)
        assertEquals("ForegroundServiceDidNotStartInTimeException", out[0].exception)
        assertNull(out[1].exception) // another process
        assertNull(ExitRecord.attachFatal(listOf(crash), "1|$pkg:tasks|ForegroundServiceDidNotStartInTimeException", pkg)[0].exception) // too far
        assertNull(ExitRecord.attachFatal(listOf(crash), "999500|$pkg:tasks|server 203.0.113.7", pkg)[0].exception) // not a class name
    }
}
