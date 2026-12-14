package com.example.limbuszhcn.mods

import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Local QA: watch only files already owned by the container. Never routes or writes resources. */
internal object BundleFileObservation {
    private const val TAG = "BybusBundleWatch"
    private const val WINDOW_MS = 150_000L
    private const val MAX_ENTRIES = 100_000
    private const val MAX_WATCHES = 32
    private val targetName = Regex("""(p10807|p11009)(?:_sd)?_assets_all_[0-9a-fA-F]{32}(?:[.]bundle)?""")
    // Android catalogue names are not necessarily CDN filenames. Match the complete
    // versioned cache key, not just a short prefix or a hash on its own.
    private val catalogueKeys = mapOf(
        ("d20136a6c40864f1b4f722145ab5bb0c" to "6fcedd077873cdc4d02e2d004da38936") to "p10807",
        ("8a58254572d83d9e21a8458bba0b166f" to "49a5821b6328ef1b0057ef20ffee1d26") to "p11009",
        ("24b616377313ed6fd7c3c7bf48efb1a8" to "8b71493fcdde907f9ce07beab832aa17") to "shared-unit-sprites"
    )
    private data class Target(val label: String, val persona: String, val file: Path)
    private var active: List<FileObserver> = emptyList()
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val timeout = Runnable { stop() }

    /** Called by the host worker before launching a fresh guest; optional and bounded. */
    @Synchronized
    fun start(roots: Map<String, Path>, scratch: Path) {
        stop()
        val candidates = linkedMapOf<Path, Target>()
        var budget = MAX_ENTRIES
        var rootsFound = 0
        for ((label, root) in roots) {
            if (!Files.isDirectory(root, NOFOLLOW_LINKS)) continue
            rootsFound++
            Files.walk(root, 12).use { paths ->
                val it = paths.iterator()
                while (budget > 0 && candidates.size < MAX_WATCHES && it.hasNext()) {
                    val file = it.next()
                    budget--
                    val leaf = file.fileName.toString()
                    val name = if (leaf == "__data") file.parent?.parent?.fileName?.toString().orEmpty() else leaf
                    val persona = if (leaf == "__data") {
                        val version = file.parent?.fileName?.toString().orEmpty()
                        catalogueKeys[name to version]
                            ?: targetName.matchEntire(name)?.groupValues?.get(1)
                    } else if (leaf.endsWith(".bundle")) {
                        targetName.matchEntire(name)?.groupValues?.get(1)
                    } else null
                    if (persona == null) continue
                    if (Files.isRegularFile(file, NOFOLLOW_LINKS) && file.toRealPath().startsWith(root.toRealPath())) {
                        val real = file.toRealPath()
                        candidates.putIfAbsent(real, Target(label, persona, real))
                    }
                }
            }
        }
        Log.i(TAG, "inventory roots=$rootsFound candidates=${candidates.size} truncated=${budget == 0 || candidates.size == MAX_WATCHES}")
        // Read a byte from a scratch file in BYBUS itself to prove notifications are observable.
        val tmp = Files.createTempFile(scratch, "bundle-observer-control-", ".tmp")
        val controlPassed = try {
            Files.write(tmp, byteArrayOf(42))
            controlOpen(tmp)
        } finally {
            Files.deleteIfExists(tmp)
        }
        Log.i(TAG, "control own-file=$controlPassed")
        // Verify actual target watches independently before the guest runs. Self-reads use
        // a distinct observer instance, so they can never be counted as guest-window events.
        val verified = candidates.values.filter {
            val pass = runCatching { controlOpen(it.file) }.getOrDefault(false)
            Log.i(TAG, "control target=${it.persona} storage=${it.label} open=$pass")
            pass
        }.takeIf { controlPassed }.orEmpty()
        active = verified.map { target ->
            watch(target.file) { event ->
                Log.i(TAG, "observation target=${target.persona} storage=${target.label} event=$event")
            }.also { it.startWatching() }
        }
        Log.i(TAG, "window watches=${active.size} durationMs=$WINDOW_MS")
        if (active.isNotEmpty()) handler.postDelayed(timeout, WINDOW_MS)
    }

    @Synchronized
    fun stop() {
        if (active.isNotEmpty()) handler.removeCallbacks(timeout)
        active.forEach { it.stopWatching() }
        active = emptyList()
    }

    private fun controlOpen(file: Path): Boolean {
        val signal = CountDownLatch(1)
        val observer = watch(file) { if (it == "open") signal.countDown() }
        return try {
            observer.startWatching()
            Files.newInputStream(file, NOFOLLOW_LINKS).use { it.read() }
            signal.await(300, TimeUnit.MILLISECONDS)
        } finally {
            observer.stopWatching()
        }
    }

    @Suppress("DEPRECATION") // The string-path constructor is available on Android 8+.
    private fun watch(file: Path, observe: (String) -> Unit): FileObserver =
        object : FileObserver(file.toString(), OPEN or ACCESS) {
            private var seen = 0

            override fun onEvent(event: Int, path: String?) {
                for ((mask, label) in events) {
                    if (event and mask != 0 && seen and mask == 0) {
                        seen = seen or mask
                        observe(label)
                    }
                }
            }
        }

    private val events = listOf(FileObserver.OPEN to "open", FileObserver.ACCESS to "access")
}
