package com.example.limbuszhcn.mods

internal class ModBattleSidecarReceipt {
    private data class Snapshot(val token: String, val status: String)
    @Volatile private var last: Snapshot? = null

    fun statusFor(token: String): String = last?.takeIf { it.token == token }?.status.orEmpty()

    fun record(wire: String, currentToken: String) {
        if (wire.length > 175) return
        val fields = wire.split('|', limit = 5)
        if (fields.size != 4 || fields[0] != currentToken || fields[1] !in stages) return
        val stock = fields[2].toIntOrNull() ?: return
        val sidecar = fields[3].toIntOrNull() ?: return
        if (fields[1].startsWith("coexistence") && (stock == 0 || sidecar == 0 || sidecar == stock)) return
        last = Snapshot(currentToken, fields[1] + " " + stock + " / " + sidecar)
    }

    companion object {
        private val stages = setOf("poll", "invalid-fixture-path", "unsupported-api",
            "unsupported-async-api", "unsupported-load-api", "sync-result-null", "waiting-outside-battle", "waiting-bundle-query", "waiting-stock",
            "fixture-already-present", "fixture-publication-changed", "file-string-failed",
            "async-request-failed", "async-requested", "async-timeout-no-retry", "async-status-failed",
            "async-result-null", "result-identity-unproven", "same-frame-coexistence-unproven",
            "coexistence-only-names-api-unavailable", "coexistence-only-canonical-keys-unproven",
            "coexistence-and-canonical-keys")
    }
}
