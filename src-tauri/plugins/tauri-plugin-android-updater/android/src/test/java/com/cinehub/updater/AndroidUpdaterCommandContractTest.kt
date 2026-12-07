package com.cinehub.updater

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidUpdaterCommandContractTest {
    @Test
    fun everyKotlinCommandIsExplicitlyAllowedAndNoUnknownCommandIsGranted() {
        val source = File("src/main/java/com/cinehub/updater/AndroidUpdaterPlugin.kt").readText()
        val permissionFile = File("../permissions/android-runtime-commands.toml").readText()

        val declaredCommands = Regex("""@Command\\s+fun\\s+(\\w+)\\s*\\(""")
            .findAll(source)
            .map { it.groupValues[1] }
            .toSet()
        val allowList = Regex("""commands\\.allow\\s*=\\s*\\[(.*?)]""", RegexOption.DOT_MATCHES_ALL)
            .find(permissionFile)
            ?.groupValues
            ?.get(1)
            ?: error("commands.allow não encontrado nas permissões do plugin")

        val allowedCommands = Regex(""""([A-Za-z][A-Za-z0-9_]*)"""")
            .findAll(allowList)
            .map { it.groupValues[1] }
            .toSet()

        assertEquals(
            "A lista de permissões precisa corresponder exatamente aos métodos @Command do plugin.",
            declaredCommands,
            allowedCommands
        )
    }
}
