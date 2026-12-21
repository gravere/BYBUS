package com.example.limbuszhcn.mods

import com.example.limbuszhcn.container.SessionSnapshot
import com.example.limbuszhcn.container.SessionTask
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

class ModLiveReceiptSourceTest {
    @Test fun timingCountersRejectOtherPayloads() {
        val wire=List(19){"0"}.joinToString(",")
        assertTrue(validStats(wire))
        assertTrue(validStats(List(19){"4294967295"}.joinToString(",")))
        assertFalse(validStats(wire+",0"))
        assertFalse(validStats(wire.dropLast(2)))
        assertFalse(validStats(wire.replaceFirst("0","/tmp")))
    }

    @Test fun frameDiagnosticsOmitPathsTagsAndInvalidReceipts() {
        val root=tmp.newFolder().toPath()
        val file=root.resolve(ModLiveGuest.RECEIPT)
        val input=JSONObject().put("pid",511).put("elapsed",900L).put("schema",2).put("accepted",true)
            .put("key","PRIVATE").put("frames",((1..17).toList()+listOf(324567,889910)).joinToString(","))
        fun report():String? {
            ModStore.writeJson(file,input)
            return lastSkinFrameReport(root)
        }
        val actual=requireNotNull(report())
        assertTrue(actual.contains("bodyBound=14") && actual.contains("directed=17"))
        assertFalse(actual.contains("PRIVATE")||actual.contains("324567")||actual.contains("889910"))
        input.put("accepted",false)
        assertNull(report())
        input.put("accepted",true).put("frames","broken")
        assertNull(report())
        input.put("frames",List(19){"4294967296"}.joinToString(","))
        assertNull(report())
    }

    @get:Rule val tmp = TemporaryFolder()
    private val pointer = ModLivePointer("a".repeat(64), revision = "c".repeat(32))
    private val main = 700
    private val now = 11_000L

    private fun receipt(pid: Int = main, accepted: Boolean = true, selection: ModLivePointer = pointer) = JSONObject()
        .put("schema", 2).put("key", selection.key).put("revision", selection.revision)
        .put("pid", pid).put("elapsed", 10_000L).put("accepted", accepted)

    @Test fun oldPidCannotAcknowledgeTheSameSelectionAfterColdRestart() {
        val old = receipt(pid = 699).put("portrait", "detail-applied")
        assertFalse(isCurrentModReceipt(old, pointer, now, main))
        val blocked = modReceiptPendingState(old, pointer, now, main)!!.message
        assertTrue(blocked.contains("尚未确认"))
        assertFalse(blocked.contains("已应用"))
        assertTrue(isCurrentModReceipt(receipt(), pointer, now, main))
        assertNull(modReceiptPendingState(receipt(), pointer, now, main))
    }

    @Test fun receiptRequiresAnUnambiguousLiveMainGuestWithAResumableTask() {
        val pkg = "com.ProjectMoon.LimbusCompany"
        val task = SessionTask(42, 1, "$pkg/$pkg.Main", "com.lody.virtual.client.stub.ShadowActivity\$P1", null)
        fun session(pids: Set<Int>, service: Set<Int>, tasks: List<SessionTask> = listOf(task)) =
            SessionSnapshot(pkg, pids, tasks, service)
        assertEquals(main, modReceiptGamePid(session(setOf(main, 701), setOf(701))))
        assertNull(modReceiptGamePid(session(setOf(701), setOf(701))))
        assertNull(modReceiptGamePid(session(setOf(main, 702), emptySet())))
        assertNull(modReceiptGamePid(session(setOf(main), emptySet(), emptyList())))
    }

    @Test fun staleFutureAndOtherRevisionReceiptsStayUnconfirmed() {
        for (stamp in listOf(0L, 1L, Long.MIN_VALUE, now + 1L)) {
            assertFalse(isCurrentModReceipt(receipt().put("elapsed", stamp), pointer, now, main))
        }
        val other = receipt(selection = pointer.copy(revision = "d".repeat(32)))
        assertTrue(modReceiptPendingState(other, pointer, now, main)!!.syncing)
        val corrupted = ModLivePointer(null, valid = false)
        assertTrue(modReceiptPendingState(null, corrupted, now, main)!!.message.contains("无法读取"))
    }

    @Test fun evenAFreshAcceptedSelectionDoesNotClaimWholeBundleTransitionInSameProcess() {
        val reviewed = receipt().put("sceneRestartRequired", true).put("portrait", "detail-applied")
        val message = modReceiptPendingState(reviewed, pointer, now, main)!!.message
        assertTrue(message.contains("重新启动游戏"))
        assertTrue(message.contains("重进战斗不会切换"))
        assertFalse(message.contains("已应用"))
        val off = ModLivePointer(null, revision = "b".repeat(32))
        val restoring = receipt(selection = off).put("sceneRestartRequired", true)
        assertTrue(modReceiptPendingState(restoring, off, now, main)!!.message.contains("重新启动游戏"))
    }

    @Test fun failedValidationNeverClaimsPreviouslyLoadedSceneWasRestored() {
        val failure = receipt(accepted = false).put("sceneRestartRequired", true)
        val state = modReceiptPendingState(failure, pointer, now, main)!!.message
        assertTrue(state.contains("不一定还原"))
        assertFalse(state.contains("使用原版"))
    }

    @Test fun toggleOnlySavesSelectionForSceneAssetAndBank() {
        for (kind in listOf(ModStore.Kind.APPEARANCE, ModStore.Kind.BUNDLE, ModStore.Kind.BANK)) {
            val packageWithScene = ModStore.Package("a".repeat(64), "样本", listOf(
                ModStore.Asset(kind, "fixture", "asset", "b".repeat(64), 1)))
            assertTrue(modSavedSelectionMessage(packageWithScene, true).contains("重启游戏后核对"))
            assertTrue(modSavedSelectionMessage(packageWithScene, false).contains("仅重进战斗不会切换"))
            assertFalse(modSavedSelectionMessage(packageWithScene, true).contains("已生效"))
        }
    }

    @Test fun exactAppearanceRequestsKeepTheBootSelectionAcrossReentryAndOnlyColdRestartRepins() {
        val root = tmp.newFolder().toPath()
        val stock = root.resolve("files/UnityCache/Shared/${"a".repeat(32)}/${"b".repeat(32)}/__data")
        Files.createDirectories(stock.parent)
        Files.write(stock, byteArrayOf(5))
        fun generation(bytes: ByteArray, name: String): ModRuntime {
            val dir = Files.createDirectory(root.resolve(name))
            val replacement = Files.write(dir.resolve("bundle"), bytes)
            val row = JSONObject().put("kind", "bundle").put("sceneRestart", true).put("appearanceUnit", "10101")
                .put("source", stock.toString()).put("sourceSize", Files.size(stock))
                .put("sourceModified", Files.getLastModifiedTime(stock).toMillis()).put("sourceHash", ModStore.digest(stock))
                .put("file", replacement.fileName.toString()).put("sha256", ModStore.digest(replacement))
                .put("suffix", "/UnityCache/Shared/${"a".repeat(32)}/${"b".repeat(32)}/__data")
            ModStore.writeJson(dir.resolve("generation.json"), JSONObject().put("schema", 1)
                .put("resources", JSONArray().put(row)).put("texts", JSONArray()))
            return ModRuntime.openGeneration(dir)
        }
        val selected = generation(byteArrayOf(17), "selected")
        val path = stock.toString().replace('\\', '/')
        val bootStock = SceneBundleLaunchPin(null)
        assertTrue(bootStock.needsRestart(selected))
        repeat(2) { assertNull(bootStock.managedRead(path, selected)) }
        val bootPatched = SceneBundleLaunchPin(selected)
        val bytePath = requireNotNull(bootPatched.managedRead(path, selected))
        assertArrayEquals(byteArrayOf(17), Files.readAllBytes(java.nio.file.Paths.get(bytePath)))
        assertTrue(bootPatched.needsRestart(null))
        repeat(2) { assertEquals(bytePath, bootPatched.managedRead(path, null)) }
        assertNull(SceneBundleLaunchPin(null).managedRead(path, null))
        assertArrayEquals(byteArrayOf(5), Files.readAllBytes(stock))
    }
}
