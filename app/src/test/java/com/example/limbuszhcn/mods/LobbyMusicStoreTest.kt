package com.example.limbuszhcn.mods

import java.io.ByteArrayInputStream
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LobbyMusicStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val pcm = PcmWaveHeader.encode(48_000, 2, 8) + ByteArray(8) { it.toByte() }

    @Test fun transientOpenFailureUsesFreshDescriptorOnce() {
        val calls = mutableListOf<Boolean>()
        val result = openMusicSource { retry ->
            calls.add(retry)
            if (!retry) throw java.io.IOException("extractor unavailable")
            "ready"
        }
        assertEquals("ready", result)
        assertEquals(listOf(false, true), calls)
    }

    @Test fun cancellationMissingFileAndInvalidDataAreNotRetried() {
        for (error in listOf(java.io.InterruptedIOException(), java.io.FileNotFoundException(),
            IllegalArgumentException(), SecurityException())) {
            var attempts = 0
            val failed = runCatching { openMusicSource<Unit> { attempts++; throw error } }
            assertSame(error, failed.exceptionOrNull())
            assertEquals(1, attempts)
        }
    }

    @Test fun repeatedFailurePreservesEnabledTrackAndRemovesStaging() {
        val root = tmp.newFolder().toPath()
        val store = LobbyMusicStore(root)
        val previous = store.import(ByteArrayInputStream(pcm), "before.wav") { _,_ -> fail("passthrough") }
        assertTrue(store.setEnabled(previous, true))
        var attempts = 0
        val failed = runCatching {
            store.import(ByteArrayInputStream(byteArrayOf(1,2,3)), "after.mp3") { _, _ ->
                openMusicSource<Unit> { attempts++; throw java.io.IOException("cannot open") }
            }
        }
        assertTrue(failed.exceptionOrNull() is java.io.IOException)
        assertEquals(2, attempts)
        assertEquals(previous.file, store.activeFile())
        assertEquals(2L, Files.list(root).use { it.count() })
    }

    @Test fun candidatePersistsAndRemoveLeavesOtherDataAlone() {
        val owner = tmp.newFolder().toPath()
        val root = owner.resolve("lobby-music")
        val mods = Files.write(owner.resolve("mods-unrelated"), byteArrayOf(42))
        val s = LobbyMusicStore(root)
        val t = s.import(ByteArrayInputStream(pcm),"  example.wav  ") { _,_ -> fail("must preserve compatible PCM") }
        assertEquals(t,LobbyMusicStore(root).load())
        assertEquals("example.wav", t.title)
        assertArrayEquals(pcm,Files.readAllBytes(t.file))
        s.remove()
        assertNull(s.load())
        assertFalse(Files.exists(t.file))
        assertTrue(Files.exists(mods))
    }

    @Test fun failedConversionKeepsPriorCandidate() {
        val root = tmp.newFolder().toPath()
        val s = LobbyMusicStore(root)
        val original = s.import(ByteArrayInputStream(pcm),"prior.wav") { _,_ -> fail("must preserve compatible PCM") }
        assertThrows(IllegalArgumentException::class.java) {
            s.import(ByteArrayInputStream(byteArrayOf(1,2,3)),"broken.mp3") { _,to ->
                Files.write(to, byteArrayOf(4))
            }
        }
        assertEquals(original,s.load())
        assertEquals(2L,Files.list(root).use {it.count()})
    }

    @Test fun validReplacementRemovesPreviousCandidate() {
        val root = tmp.newFolder().toPath()
        val s = LobbyMusicStore(root)
        val original = s.import(ByteArrayInputStream(pcm),"prior.wav") { _,_ -> fail("passthrough") }
        val incoming = byteArrayOf(4,5,6)
        val next = s.import(ByteArrayInputStream(incoming),"new.mp3") { from,to ->
            assertArrayEquals(incoming,Files.readAllBytes(from))
            Files.write(to,pcm)
        }
        assertEquals(next,s.load())
        assertFalse(Files.exists(original.file))
        assertEquals(2L,Files.list(root).use {it.count()})
    }

    @Test fun titleAndLobbyAreIndependent() {
        val root = tmp.newFolder().toPath()
        val title = LobbyMusicStore(root.resolve(GameMusicSlot.TITLE.directory))
        val lobby = LobbyMusicStore(root.resolve(GameMusicSlot.LOBBY.directory))
        val original = title.import(ByteArrayInputStream(pcm),"title.wav") { _,_ -> fail("passthrough") }
        val changed = lobby.import(ByteArrayInputStream(pcm),"lobby.wav") { _,_ -> fail("passthrough") }
        assertNotEquals(original.file, changed.file)
        lobby.remove()
        assertEquals(original,title.load())
        assertNull(lobby.load())
    }

    @Test fun gamePlaybackRequiresOptInAndRejectsStaleSelections() {
        val root = tmp.newFolder().toPath()
        val store = LobbyMusicStore(root)
        val first = store.import(ByteArrayInputStream(pcm), "one.wav") { _, _ -> fail("passthrough") }
        assertNull(store.activeFile())
        assertTrue(store.setEnabled(first, true))
        assertEquals(first.file, LobbyMusicStore(root).activeFile())
        val second = store.import(ByteArrayInputStream(pcm), "two.wav") { _, _ -> fail("passthrough") }
        assertEquals(second.file, store.activeFile())
        assertFalse(store.setEnabled(first, false))
        assertTrue(store.setEnabled(second, false))
        assertNull(store.activeFile())
        assertEquals(second, store.load())
    }

    @Test fun queueSurvivesReopenAndOnlyAdvancesForExactOwner() {
        val root=tmp.newFolder().toPath()
        val store=LobbyMusicStore(root)
        val a=store.import(pcm.inputStream(),"before.wav"){_,_->fail()}
        val next=pcm.clone().also{ it[it.lastIndex]=88 }
        val b=store.append(next.inputStream(),"two.wav"){_,_->fail()}
        assertEquals(a,store.append(pcm.inputStream(),"duplicate.wav"){_,_->fail()})
        assertEquals(listOf(a,b),LobbyMusicStore(root).list().tracks)
        assertTrue(store.setEnabled(a,true))
        assertNull(store.nextAfter(a.file.toString()))
        store.sequence(a,true)
        assertEquals(b.file,store.nextAfter(a.file.toString()))
        assertNull(store.nextAfter("/outside/"+b.file.fileName))
        assertEquals(a.file,store.nextAfter(b.file.toString()))
        store.choose(b); store.move(b,-1)
        assertEquals(listOf(b,a),LobbyMusicStore(root).list().tracks)
        assertEquals(b.file,store.activeFile())
        assertFalse(store.setEnabled(a,false))
        store.remove(b)
        assertEquals(a.file,store.activeFile())
        assertNull(store.nextAfter(a.file.toString()))
        assertFalse(Files.exists(b.file))
        store.remove(a)
        assertNull(store.activeFile())
    }
}
