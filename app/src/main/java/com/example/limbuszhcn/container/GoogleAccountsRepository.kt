package com.example.limbuszhcn.container

import android.accounts.Account
import com.lody.virtual.client.ipc.VAccountManager

/** Container user 0 only. No device AccountManager, network requests or credentials. */
internal class GoogleAccountsRepository(
    private val readAccounts: () -> List<String> = {
        VAccountManager.get().getAccounts(0, "com.google").map { it.name }
    },
    private val removeAccount: (String) -> Boolean = {
        VAccountManager.get().removeAccountExplicitly(0, Account(it, "com.google"))
    }
) {
    fun list(): List<String> = readAccounts().distinct().sorted()

    fun remove(name: String): List<String> {
        val current = list()
        if (name !in current) return current
        removeAccount(name)
        return list().also { check(name !in it) { "账号未能移除，请重试" } }
    }
}
