package io.github.jvpgjava.creatingj.jetbrains

import io.github.jvpgjava.creatingj.jetbrains.tools.PatchDecision
import io.github.jvpgjava.creatingj.jetbrains.tools.PatchException
import io.github.jvpgjava.creatingj.jetbrains.tools.PatchPolicy
import io.github.jvpgjava.creatingj.jetbrains.tools.PatchProposal
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class F4PatchTest {
    @Test
    fun blocksSensitiveAndTraversalPatches(@TempDir workspace: Path) {
        val blockedPaths = listOf(
            ".env",
            ".env.production",
            ".git/config",
            "certs/server.pem",
            "../outside.kt",
            "/etc/passwd",
        )
        blockedPaths.forEach { rel ->
            val res = PatchPolicy.evaluate(workspace, PatchProposal(rel, "content"))
            assertEquals(PatchDecision.BLOCK, res.decision, "Esperava BLOCK para $rel")
        }
    }

    @Test
    fun requiresExplicitApprovalForCiBuildAndScriptFiles(@TempDir workspace: Path) {
        val protectedPaths = listOf(
            "Jenkinsfile",
            ".github/workflows/ci.yml",
            "build.gradle.kts",
            "pom.xml",
            "package.json",
            "scripts/deploy.sh",
            "scripts/setup.ps1",
            "Dockerfile",
        )
        protectedPaths.forEach { rel ->
            val res = PatchPolicy.evaluate(workspace, PatchProposal(rel, "content"))
            assertEquals(
                PatchDecision.REQUIRE_EXPLICIT_APPROVAL,
                res.decision,
                "Esperava REQUIRE_EXPLICIT_APPROVAL para $rel",
            )
        }
    }

    @Test
    fun allowsNormalSourceFilesForNativeDiffReview(@TempDir workspace: Path) {
        val res = PatchPolicy.evaluate(
            workspace,
            PatchProposal("src/main/kotlin/Service.kt", "class Service"),
        )
        assertEquals(PatchDecision.ALLOW, res.decision)
    }

    @Test
    fun detectsSha256ConflictBeforeApplyingPatch() {
        val original = "val version = 1\n"
        val modified = "val version = 2\n"
        val expectedSha = PatchPolicy.sha256Hex(original)

        assertDoesNotThrow { PatchPolicy.verifyNoConflict(original, expectedSha) }

        val ex = assertThrows(PatchException::class.java) {
            PatchPolicy.verifyNoConflict(modified, expectedSha)
        }
        assertEquals("PATCH_CONFLICT", ex.code)

        val summary = PatchPolicy.buildUnifiedSummary("App.kt", original, modified)
        assertTrue(summary.contains("- val version = 1"))
        assertTrue(summary.contains("+ val version = 2"))
    }
}
