package com.example.limbuszhcn

import org.junit.Assert.assertTrue
import org.junit.Test

class DirectSyscallDeviceTest {
    @Test fun preservesBtiAndCallerProvidedTrampoline() {
        val result = NativeSyscallProbe.hookVariantsCheck()
        assertTrue(result, result.startsWith("PASS:"))
    }
    @Test fun installingHookKeepsAnInFlightSyscallReturnIntact() {
        val result = NativeSyscallProbe.hookCheck()
        assertTrue(result, result.startsWith("PASS:"))
    }
    @Test fun preservesTheKernelCallingConvention() {
        val result = NativeSyscallProbe.check()
        assertTrue(result, result.startsWith("PASS:"))
    }
}
