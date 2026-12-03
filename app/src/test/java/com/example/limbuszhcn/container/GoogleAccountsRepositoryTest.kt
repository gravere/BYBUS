package com.example.limbuszhcn.container

import com.lody.virtual.helper.compat.AccountManagerCompat
import org.junit.Assert.*
import org.junit.Test

class GoogleAccountsRepositoryTest {
    @Test fun expiredAccountCanBeRemovedLocallyWithoutAffectingOtherAccounts() {
        val saved = mutableListOf("expired@example.test", "other@example.test")
        val deleted = mutableListOf<String>()
        val repository = GoogleAccountsRepository({ saved.toList() }, { name ->
            deleted += name; saved.remove(name)
        })
        assertEquals(listOf("other@example.test"), repository.remove("expired@example.test"))
        assertEquals(listOf("expired@example.test"), deleted)
        assertEquals(listOf("other@example.test"), repository.list())
    }

    @Test fun staleSelectionCannotDeleteAnotherAccountOrRepeatRemoval() {
        val saved = mutableListOf("other@example.test")
        val repository = GoogleAccountsRepository({ saved.toList() }, { error("Must not delete") })
        assertEquals(saved, repository.remove("already-removed@example.test"))
    }

    @Test fun reportedSuccessIsVerifiedAgainstFreshAccountList() {
        val saved = listOf("still-present@example.test")
        val repository = GoogleAccountsRepository({ saved }, { true })
        try { repository.remove(saved.single()); fail("Account still exists") }
        catch (e: IllegalStateException) { assertFalse(e.message.orEmpty().contains(saved.single())) }
    }

    @Test fun failedPersistenceRestoresSelectedRecordAndOrder() {
        val records = mutableListOf("first", "selected", "last")
        try {
            AccountManagerCompat.removeAndSave(records, { it == "selected" }, {
                assertEquals(listOf("first", "last"), records)
                throw IllegalStateException("Disk full")
            })
            fail("Persistence failure must surface")
        } catch (_: IllegalStateException) { }
        assertEquals(listOf("first", "selected", "last"), records)
    }

    @Test fun durableRemovalLeavesOtherUsersAndAccountTypesUntouched() {
        data class Record(val user: Int, val type: String, val name: String)
        val selected = Record(0, "com.google", "same@example.test")
        val records = mutableListOf(selected, Record(1, selected.type, selected.name),
            Record(0, "other", selected.name), Record(0, selected.type, "other@example.test"))
        var disk = records.toList()
        var writes = 0
        assertSame(selected, AccountManagerCompat.removeAndSave(records, { it == selected }, {
            disk = records.toList(); writes++
        }))
        assertEquals(3, disk.size)
        assertEquals(records, disk)
        assertNull(AccountManagerCompat.removeAndSave(records, { it == selected }, { writes++ }))
        assertEquals(1, writes)
    }
}
