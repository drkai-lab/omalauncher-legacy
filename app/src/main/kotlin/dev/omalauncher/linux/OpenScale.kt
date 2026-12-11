package dev.omalauncher.linux

import dev.omalauncher.upgrade.writeAtomically
import dev.omalauncher.widgets.lang.shQuote
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

const val OPENSCALE_KEY_FILE = "/root/.config/omalauncher/openscale-key"

const val PI_NPM_PACKAGE = "@earendil-works/pi-coding-agent"

const val PI_INSTALLED_MARKER = "usr/local/lib/node_modules/@earendil-works/pi-coding-agent/package.json"

const val OPENSCALE_DEFAULT_MODEL = "deepseek/deepseek-v4.1-flash"

const val ALPINE_PI_INSTALL =
    "apk add nodejs npm && " +
        "node -e 'const p=process.versions.node.split(\".\").map(Number);" +
        "if(p[0]<22||(p[0]===22&&p[1]<19)){console.error(\"Node \"+process.versions.node+\" is older than 22.19\");process.exit(1)}' && " +
        "npm install -g --prefix /usr/local $PI_NPM_PACKAGE && test -x /usr/local/bin/pi"

const val ALPINE_PI_REMOVE =
    "{ npm uninstall -g --prefix /usr/local $PI_NPM_PACKAGE || true; } && " +
        "rm -rf /usr/local/lib/node_modules/@earendil-works /usr/local/bin/pi"

fun agentsOffered(distro: LinuxDistro?): List<Agent> =
    if (distro == LinuxDistro.Alpine) AGENTS.filter { it.bin == "pi" } else AGENTS

fun installCommand(
    distro: LinuxDistro?,
    agent: Agent,
    miseInstalled: Boolean,
): String {
    if (distro == LinuxDistro.Alpine) {
        return if (agent.bin == "pi") ALPINE_PI_INSTALL else "echo 'only Pi installs on Alpine' >&2; exit 1"
    }
    return agent.own?.install
        ?: buildString {
            append(if (miseInstalled) "$MISE_SELF_UPDATE && " else "curl -fsSL https://mise.run | sh && ")
            if (agent.node) append("mise use -g node@lts && ")
            append("mise use -g ${shQuote(agent.pkg)} && $MISE_CLEANUP")
        }
}

fun removeCommand(
    distro: LinuxDistro?,
    agent: Agent,
): String =
    when {
        distro == LinuxDistro.Alpine && agent.bin == "pi" -> ALPINE_PI_REMOVE
        else -> agent.own?.remove ?: "mise unuse -g ${shQuote(agent.pkg)} && $MISE_PRUNE"
    }

fun openScaleEnvPrefix(keyFile: String = OPENSCALE_KEY_FILE): String {
    val quoted = shQuote(keyFile)
    return "if [ -f $quoted ]; then " +
        "chmod 600 $quoted 2>/dev/null || true; " +
        "IFS= read -r OPENSCALE_API_KEY < $quoted || true; " +
        "cr=\$(printf '\\r'); OPENSCALE_API_KEY=\${OPENSCALE_API_KEY%\"\$cr\"}; " +
        "if [ -n \"\$OPENSCALE_API_KEY\" ]; then export OPENSCALE_API_KEY; else unset OPENSCALE_API_KEY; fi; " +
        "unset cr; fi; "
}

fun piSelfUpdateCommand(distro: LinuxDistro?): List<String> =
    if (distro == LinuxDistro.Alpine) {
        listOf("npm", "install", "-g", "--prefix", "/usr/local", "{installSpec}")
    } else {
        listOf("mise", "use", "-g", "pi@{version}")
    }

fun openScaleModelsJson(): String =
    """
    {
      "${'$'}schema": "https://pi.dev/schemas/models.schema.json",
      "providers": {
        "openscale": {
          "name": "OpenScale",
          "baseUrl": "https://api.openscale.so/anthropic",
          "api": "anthropic-messages",
          "apiKey": "${'$'}OPENSCALE_API_KEY",
          "models": [
            {
              "id": "deepseek/deepseek-v4.1-flash",
              "name": "DeepSeek V4.1 Flash",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048568,
              "maxTokens": 384000,
              "cost": {"input": 0.06, "output": 0.24, "cacheRead": 0.003, "cacheWrite": 0.06}
            },
            {
              "id": "z-ai/glm-5.3-flash",
              "name": "GLM 5.3 Flash",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048576,
              "maxTokens": 131072,
              "cost": {"input": 0.12, "output": 0.4, "cacheRead": 0.024, "cacheWrite": 0.12}
            },
            {
              "id": "qwen/qwen3.8-27b",
              "name": "Qwen3.8 27B",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 262144,
              "maxTokens": 131072,
              "cost": {"input": 0.04, "output": 1.25, "cacheRead": 0.01, "cacheWrite": 0.04}
            },
            {
              "id": "moonshotai/kimi-k3.1-pro",
              "name": "Kimi K3.1 Pro",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048576,
              "maxTokens": 262144,
              "cost": {"input": 0.3, "output": 9, "cacheRead": 0.2, "cacheWrite": 0.3}
            },
            {
              "id": "deepseek/deepseek-v4.1-flash-abliterated",
              "name": "DeepSeek V4.1 Flash Abliterated",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048576,
              "maxTokens": 1000000,
              "cost": {"input": 0.12, "output": 0.45, "cacheRead": 0.019, "cacheWrite": 0.12}
            },
            {
              "id": "z-ai/glm-5.3-flash-abliterated",
              "name": "GLM 5.3 Flash Abliterated",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048576,
              "maxTokens": 1000000,
              "cost": {"input": 0.12, "output": 0.5, "cacheRead": 0.025, "cacheWrite": 0.12}
            },
            {
              "id": "z-ai/glm-5.3-abliterated",
              "name": "GLM 5.3 Abliterated",
              "reasoning": true,
              "input": ["text"],
              "contextWindow": 1048576,
              "maxTokens": 131072,
              "cost": {"input": 1, "output": 2, "cacheRead": 0.15, "cacheWrite": 1}
            },
            {
              "id": "moonshotai/kimi-k3.1-pro-abliterated",
              "name": "Kimi K3.1 Pro Abliterated",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048576,
              "maxTokens": 131072,
              "cost": {"input": 1.5, "output": 3, "cacheRead": 0.15, "cacheWrite": 1.5}
            },
            {
              "id": "qwen/qwen4-35b-abliterated",
              "name": "Qwen4 35B Abliterated",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048576,
              "maxTokens": 131072,
              "cost": {"input": 0.05, "output": 0.16, "cacheRead": 0.0075, "cacheWrite": 0.05}
            },
            {
              "id": "amazon/ergo-1.0",
              "name": "Ergo 1.0",
              "reasoning": true,
              "input": ["text"],
              "contextWindow": 1048576,
              "maxTokens": 131072,
              "cost": {"input": 0.8, "output": 1.5, "cacheRead": 0.02, "cacheWrite": 0.8}
            },
            {
              "id": "minimax/minimax-m4",
              "name": "MiniMax M4",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1000000,
              "maxTokens": 262144,
              "cost": {"input": 0.76, "output": 2.945, "cacheRead": 0.0475, "cacheWrite": 0.76}
            },
            {
              "id": "meta/muse-ember-1.1",
              "name": "Muse Ember 1.1",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048576,
              "maxTokens": 524288,
              "cost": {"input": 0.07, "output": 0.35, "cacheRead": 0.002, "cacheWrite": 0.07}
            },
            {
              "id": "deepseek/deepseek-v4.1-flash-1017",
              "name": "DeepSeek V4.1 Flash 1017",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048568,
              "maxTokens": 384000,
              "cost": {"input": 0.06, "output": 0.24, "cacheRead": 0.003, "cacheWrite": 0.06}
            },
            {
              "id": "deepseek/deepseek-v4.1-flash-0910",
              "name": "DeepSeek V4.1 Flash 0910",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048568,
              "maxTokens": 384000,
              "cost": {"input": 0.06, "output": 0.24, "cacheRead": 0.003, "cacheWrite": 0.06}
            },
            {
              "id": "z-ai/glm-5.3-flash-0828",
              "name": "GLM 5.3 Flash 0828",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048576,
              "maxTokens": 131072,
              "cost": {"input": 0.12, "output": 0.4, "cacheRead": 0.024, "cacheWrite": 0.12}
            },
            {
              "id": "deepseek/deepseek-v4.1-flash:fast",
              "name": "DeepSeek V4.1 Flash (fast)",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048568,
              "maxTokens": 384000,
              "cost": {"input": 0.28, "output": 1.1, "cacheRead": 0.028, "cacheWrite": 0.28}
            },
            {
              "id": "deepseek/deepseek-v4.1-flash-1017:fast",
              "name": "DeepSeek V4.1 Flash 1017 (fast)",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048568,
              "maxTokens": 384000,
              "cost": {"input": 0.28, "output": 1.1, "cacheRead": 0.028, "cacheWrite": 0.28}
            },
            {
              "id": "deepseek/deepseek-v4.1-flash-0910:fast",
              "name": "DeepSeek V4.1 Flash 0910 (fast)",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048568,
              "maxTokens": 384000,
              "cost": {"input": 0.28, "output": 1.1, "cacheRead": 0.028, "cacheWrite": 0.28}
            },
            {
              "id": "deepseek/deepseek-v4.1-flash-abliterated:fast",
              "name": "DeepSeek V4.1 Flash Abliterated (fast)",
              "reasoning": true,
              "input": ["text", "image"],
              "contextWindow": 1048576,
              "maxTokens": 131072,
              "cost": {"input": 0.12, "output": 0.45, "cacheRead": 0.025, "cacheWrite": 0.12}
            }
          ]
        }
      }
    }
    """.trimIndent() + "\n"

fun openScaleSettingsJson(distro: LinuxDistro? = null): String {
    val command = piSelfUpdateCommand(distro).joinToString(", ") { "\"${it}\"" }
    return """
    {
      "${'$'}schema": "https://pi.dev/schemas/settings.schema.json",
      "defaultProvider": "openscale",
      "defaultModel": "$OPENSCALE_DEFAULT_MODEL",
      "selfUpdateCommand": [$command]
    }
    """.trimIndent() + "\n"
}

fun ensurePiSelfUpdateCommand(file: File, distro: LinuxDistro?) {
    if (!file.isFile) return
    val root = try {
        JSONObject(file.readText())
    } catch (_: Exception) {
        return
    }
    if (root.has("selfUpdateCommand")) return
    val command = JSONArray()
    for (arg in piSelfUpdateCommand(distro)) command.put(arg)
    root.put("selfUpdateCommand", command)
    writeAtomically(file, (root.toString(2) + "\n").toByteArray())
}
