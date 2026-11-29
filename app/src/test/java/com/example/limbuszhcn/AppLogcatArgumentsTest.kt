package com.example.limbuszhcn
import org.junit.Assert.*
import org.junit.Test
class AppLogcatArgumentsTest {
    @Test fun olderLogcatDoesNotReceiveUnsupportedUidFlag() {
        val args = listOf("logcat", "-d", "--uid=10123", "--pid=301", "-b", "crash")
        for (sdk in listOf(26, 29, 30)) assertEquals(listOf("logcat", "-d", "--pid=301", "-b", "crash"), appLogcatArguments(args, sdk))
        for (sdk in listOf(31, 35, 37)) assertEquals(args, appLogcatArguments(args, sdk))
    }
}
