package dev.omalauncher.linux

import dev.omalauncher.widgets.lang.Json
import dev.omalauncher.widgets.lang.Lst
import dev.omalauncher.widgets.lang.Obj
import dev.omalauncher.widgets.lang.Str
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class OpenScaleTest {
    private val pi = AGENTS.first { it.bin == "pi" }
    private val claude = AGENTS.first { it.bin == "claude" }

    @Test fun alpineOffersOnlyPi() {
        assertEquals(listOf("pi"), agentsOffered(LinuxDistro.Alpine).map { it.bin })
        assertTrue("claude" in agentsOffered(LinuxDistro.Arch).map { it.bin })
        assertTrue("pi" in agentsOffered(null).map { it.bin })
    }

    @Test fun alpineInstallsPiWithNpmAndLeavesArchOnMise() {
        val alpine = installCommand(LinuxDistro.Alpine, pi, miseInstalled = false)
        assertTrue(alpine, PI_NPM_PACKAGE in alpine)
        assertTrue(alpine, "apk add nodejs npm" in alpine)
        assertTrue(alpine, "22.19" in alpine)
        assertFalse(alpine, "mise" in alpine)
        assertFalse(alpine, "sk-" in alpine)
        assertTrue(installCommand(LinuxDistro.Alpine, claude, false).endsWith("exit 1"))
        val arch = installCommand(LinuxDistro.Arch, pi, miseInstalled = true)
        assertTrue(arch, "mise use -g 'pi'" in arch)
        assertEquals(ALPINE_PI_REMOVE, removeCommand(LinuxDistro.Alpine, pi))
        assertTrue(removeCommand(LinuxDistro.Arch, pi).startsWith("mise unuse"))
    }

    @Test fun modelsJsonPointsAtOpenScaleWithoutAKey() {
        val text = openScaleModelsJson()
        assertFalse(text, "sk-" in text)
        val root = Json.parse(text) as Obj
        val provider = ((root.fields["providers"] as Obj).fields["openscale"] as Obj)
        assertEquals("https://api.openscale.so/anthropic", (provider.fields["baseUrl"] as Str).v)
        assertEquals("anthropic-messages", (provider.fields["api"] as Str).v)
        assertEquals("\$OPENSCALE_API_KEY", (provider.fields["apiKey"] as Str).v)
        val ids =
            (provider.fields["models"] as dev.omalauncher.widgets.lang.Lst).items.map {
                ((it as Obj).fields["id"] as Str).v
            }
        assertEquals(
            listOf(
                "deepseek/deepseek-v4.1-flash",
                "z-ai/glm-5.3-flash",
                "qwen/qwen3.8-27b",
                "moonshotai/kimi-k3.1-pro",
                "deepseek/deepseek-v4.1-flash-abliterated",
                "z-ai/glm-5.3-flash-abliterated",
                "z-ai/glm-5.3-abliterated",
                "moonshotai/kimi-k3.1-pro-abliterated",
                "qwen/qwen4-35b-abliterated",
                "amazon/ergo-1.0",
                "minimax/minimax-m4",
                "meta/muse-ember-1.1",
                "deepseek/deepseek-v4.1-flash-1017",
                "deepseek/deepseek-v4.1-flash-0910",
                "z-ai/glm-5.3-flash-0828",
                "deepseek/deepseek-v4.1-flash:fast",
                "deepseek/deepseek-v4.1-flash-1017:fast",
                "deepseek/deepseek-v4.1-flash-0910:fast",
                "deepseek/deepseek-v4.1-flash-abliterated:fast",
            ),
            ids,
        )
        assertFalse(text, "openai-completions" in text)
        val settings = Json.parse(openScaleSettingsJson()) as Obj
        assertEquals("openscale", (settings.fields["defaultProvider"] as Str).v)
        assertEquals(OPENSCALE_DEFAULT_MODEL, (settings.fields["defaultModel"] as Str).v)
        assertEquals(listOf("mise", "use", "-g", "pi@{version}"), argv(settings))
        assertEquals(
            listOf("npm", "install", "-g", "--prefix", "/usr/local", "{installSpec}"),
            argv(Json.parse(openScaleSettingsJson(LinuxDistro.Alpine)) as Obj),
        )
        assertEquals(
            "mise use -g pi@{version}",
            piSelfUpdateCommand(LinuxDistro.Arch).joinToString(" "),
        )
    }

    @Test fun anEditedSettingsFileGainsTheUpdateCommand() {
        val dir = createTempDirectory("pi-settings").toFile()
        val file = File(dir, "settings.json")
        file.writeText("""{"defaultModel":"custom/model","defaultProvider":"openscale","extra":true}""")
        ensurePiSelfUpdateCommand(file, LinuxDistro.Arch)
        val root = Json.parse(file.readText()) as Obj
        assertEquals("custom/model", (root.fields["defaultModel"] as Str).v)
        assertEquals(true, (root.fields["extra"] as dev.omalauncher.widgets.lang.Bool).v)
        assertEquals(listOf("mise", "use", "-g", "pi@{version}"), argv(root))
        val written = file.readText()
        ensurePiSelfUpdateCommand(file, LinuxDistro.Alpine)
        assertEquals(written, file.readText())
        file.writeText("not json")
        ensurePiSelfUpdateCommand(file, LinuxDistro.Arch)
        assertEquals("not json", file.readText())
        dir.deleteRecursively()
    }

    @Test fun theKeyIsReadFromTheFileAndNeverPutInTheScript() {
        val dir = createTempDirectory("openscale-key").toFile()
        val key = File(dir, "openscale-key")
        val secret = "sk-openscale-test-key"
        key.writeText("$secret\r\n")
        val script = openScaleEnvPrefix(key.path) + "printf %s \"\$OPENSCALE_API_KEY\""
        assertFalse(script, secret in script)
        assertEquals(secret, sh(script))
        key.writeText("\n")
        assertEquals("", sh(openScaleEnvPrefix(key.path) + "printf %s \"\$OPENSCALE_API_KEY\""))
        key.delete()
        assertEquals("", sh(openScaleEnvPrefix(key.path) + "printf %s \"\${OPENSCALE_API_KEY-}\""))
        dir.deleteRecursively()
    }

    private fun argv(settings: Obj): List<String> =
        (settings.fields["selfUpdateCommand"] as Lst).items.map { (it as Str).v }

    private fun sh(script: String): String {
        val process = ProcessBuilder("sh", "-c", script).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(output, 0, process.waitFor())
        return output
    }
}
