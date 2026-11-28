package io.github.jvpgjava.creatingj.jetbrains

import io.github.jvpgjava.creatingj.jetbrains.settings.CreatingJSettingsState
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class F7ReleaseSecurityTest {
    @Test
    fun mainSourcesContainNoProviderApiKeysOrDirectUpstreamDomains() {
        val mainDir = Path.of("src", "main")
        assertTrue(Files.exists(mainDir), "Diretório src/main deve existir")

        val forbiddenTokens = listOf(
            "STAC_API_KEY",
            "CRJ_API_KEY",
            "OPENAI_API_KEY",
            "ANTHROPIC_API_KEY",
            "api.openai.com",
            "api.anthropic.com",
            "generativelanguage.googleapis.com",
        )

        Files.walk(mainDir).use { stream ->
            stream.filter { Files.isRegularFile(it) }
                .filter { path ->
                    val name = path.fileName.toString().lowercase()
                    name.endsWith(".kt") || name.endsWith(".xml") || name.endsWith(".properties")
                }
                .forEach { file ->
                    val content = Files.readString(file, StandardCharsets.UTF_8)
                    forbiddenTokens.forEach { token ->
                        assertFalse(
                            content.contains(token, ignoreCase = true),
                            "Token proibido '$token' encontrado em $file",
                        )
                    }
                }
        }
    }

    @Test
    fun settingsStateHasNoSecretOrProviderKeyFields() {
        val fieldNames = CreatingJSettingsState.State::class.java.declaredFields.map { it.name.lowercase() }
        val forbiddenFragments = listOf("apikey", "api_key", "secret", "token", "password", "provider")
        fieldNames.forEach { field ->
            forbiddenFragments.forEach { bad ->
                assertFalse(field.contains(bad), "Campo sensível '$field' não deve existir em CreatingJSettingsState")
            }
        }
    }

    @Test
    fun pluginXmlTargetsUniversalPlatformOnlyAndIncludesBrandAssets() {
        val pluginXml = Files.readString(Path.of("src", "main", "resources", "META-INF", "plugin.xml"), StandardCharsets.UTF_8)
        assertTrue(pluginXml.contains("<depends>com.intellij.modules.platform</depends>"))
        assertFalse(pluginXml.contains("com.intellij.modules.java"))

        assertNotNull(javaClass.getResource("/icons/creatingj-mascot.png"))
        assertNotNull(javaClass.getResource("/icons/creatingj-toolwindow.svg"))
        assertNotNull(javaClass.getResource("/META-INF/pluginIcon.svg"))
    }
}
