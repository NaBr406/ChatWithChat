package cn.nabr.chatwithchat.presentation.ui.chat

import cn.nabr.chatwithchat.data.database.entity.PlatformV2
import cn.nabr.chatwithchat.data.model.ClientType
import cn.nabr.chatwithchat.data.textskill.InstalledSkillPackage
import cn.nabr.chatwithchat.data.textskill.PendingTextSkillSelection
import cn.nabr.chatwithchat.data.textskill.RegisteredTextSkillVariant
import cn.nabr.chatwithchat.data.textskill.SelectedTextSkill
import cn.nabr.chatwithchat.data.textskill.SkillFrontmatter
import cn.nabr.chatwithchat.data.textskill.SkillInvocationSource
import cn.nabr.chatwithchat.data.textskill.SkillStandardStatus
import cn.nabr.chatwithchat.data.textskill.TextSkillCompatibility
import cn.nabr.chatwithchat.data.textskill.TextSkillInvocationCandidate
import cn.nabr.chatwithchat.data.textskill.TextSkillPackageRepository
import cn.nabr.chatwithchat.data.textskill.TextSkillSelectionScope
import cn.nabr.chatwithchat.data.textskill.TextSkillVariantKey
import cn.nabr.chatwithchat.data.textskill.sha256
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSkillsTest {
    private val variant = AccountSkillVariant(
        "Brief",
        "Write a summary",
        listOf(AccountSkillText("references/style.md", "Use two sentences")),
        emptyList()
    )
    private val pack = AccountSkillPack("Brief", listOf(variant))
    private val grant = AccountSkillGrant(
        "11111111-1111-1111-1111-111111111111", sha256(pack.checkedContent()), "Brief",
        listOf(AccountSkillEntry("Brief", 1, emptyList())), 1
    )
    private val library = AccountSkillLibrary(1, listOf(grant))
    private val local = SelectedTextSkill("local", "private", "default", "private skill")
    private val devices = mapOf("a".repeat(64) to local)

    @Test
    fun sessionRoundTripPreservesOrderAndPauseWithoutUploadingLocalContentOrOneShotPicks() {
        val session = listOf(
            PendingTextSkillSelection(local, TextSkillSelectionScope.SESSION),
            PendingTextSkillSelection(grant.pick(0), TextSkillSelectionScope.SESSION, false),
            PendingTextSkillSelection(grant.pick(0), TextSkillSelectionScope.ONE_SHOT)
        )
        val wire = AccountSkillSession(2, session.accountBindings(devices), library)
        val encoded = Json.encodeToString(wire)
        assertFalse(encoded.contains("private"))
        assertFalse(encoded.contains(variant.body))
        val decoded = Json.decodeFromString<AccountSkillSession>(encoded)
        assertEquals(session.take(2), decoded.selections(devices, "Missing"))
        val otherDevice = decoded.selections(emptyMap(), "Missing")
        assertEquals("device/missing", otherDevice.first().skill.packageId)
        assertEquals(wire.bindings, otherDevice.accountBindings(emptyMap()))
        assertFalse(otherDevice.last().isEnabled)
    }

    @Test
    fun originalDeviceBindingCannotFollowAnotherInstallReplacementOrThread() {
        val registered = RegisteredTextSkillVariant(
            skillId = local.skillId, variantKey = local.variantKey, packageRelativeDir = ".",
            displayName = local.displayName, entryPath = "SKILL.md", name = "Brief", description = "Local",
            frontmatter = SkillFrontmatter(), standardStatus = SkillStandardStatus.STANDARD,
            textCompatibility = TextSkillCompatibility.TEXT_ONLY, contentHash = sha256("body")
        )
        val installed = InstalledSkillPackage(local.packageId, "brief.zip", listOf(registered), false, packageHash = sha256("package"))
        val original = deviceSkillIndex(listOf(installed), "one")
        val selection = PendingTextSkillSelection(local, TextSkillSelectionScope.SESSION)
        val session = AccountSkillSession(1, listOf(selection).accountBindings(original), library)
        assertEquals(selection, session.selections(original, "Missing").single())
        for (index in listOf(
            deviceSkillIndex(listOf(installed), "two"),
            deviceSkillIndex(listOf(installed.copy(packageId = "other")), "one"),
            deviceSkillIndex(listOf(installed.copy(packageHash = sha256("replacement"))), "one")
        )) {
            val unavailable = session.selections(index, "Missing").single()
            assertEquals("device/missing", unavailable.skill.packageId)
            assertEquals(session.bindings, listOf(unavailable).accountBindings(index))
        }
    }

    @Test
    fun revokedOrDeviceDependentVersionsCannotBecomeAccountInstructions() {
        val binding = AccountSkillBinding(grant.id, grant.digest, 0, true)
        val session = AccountSkillSession(1, listOf(binding), library)
        val restricted = grant.copy(variants = listOf(AccountSkillEntry("Brief", 1, listOf("script"))))
        for (other in listOf(grant.copy(digest = "f".repeat(64)), grant.copy(id = "22222222-2222-2222-2222-222222222222"), restricted)) {
            val changed = session.copy(library = library.copy(packages = listOf(other)))
            assertTrue(runCatching { changed.selections(emptyMap(), "Missing") }.isFailure)
        }
        assertTrue(runCatching { session.copy(bindings = listOf(binding, binding)).selections(devices, "Missing") }.isFailure)
    }

    @Test
    fun promptIncludesOnlySelectedContentAndReferencesWithoutPathsOrIds() {
        val key = TextSkillVariantKey("account/${grant.id}", grant.digest, "0")
        val selected = TextSkillInvocationCandidate(key, SkillInvocationSource.SESSION)
        val localPick = TextSkillInvocationCandidate(TextSkillVariantKey("device", "local", "default"), SkillInvocationSource.ONE_SHOT)
        val prompt = compileAccountSkills(listOf(selected, localPick, selected), mapOf(key to variant)) { picks ->
            assertEquals(listOf(localPick), picks)
            "Local body"
        }
        assertTrue(prompt.indexOf(variant.body) in 0 until prompt.indexOf("Use two sentences"))
        assertTrue(prompt.indexOf("Use two sentences") < prompt.indexOf("Local body"))
        assertEquals(prompt.indexOf(variant.body), prompt.lastIndexOf(variant.body))
        listOf(grant.id, grant.digest, "references/style.md").forEach { assertFalse(it in prompt) }
        assertTrue(runCatching { compileAccountSkills(listOf(selected), emptyMap()) { "" } }.isFailure)
    }

    @Test
    fun invalidResourcesAndProviderSecretsNeverReachUpload() {
        val platform = PlatformV2(name = "Local", compatibleType = ClientType.CUSTOM, apiUrl = "https://example.test", model = "test", token = "fixture-local-token")
        fun invalid(value: AccountSkillVariant) = runCatching {
            pack.copy(variants = listOf(value)).checkedContent(listOf(platform))
        }.isFailure
        for (path in listOf("../secrets.md", "scripts/notes.md", "a.js", "https://example.test/a.txt", ".env", "/a.md")) {
            assertTrue(invalid(variant.copy(references = listOf(AccountSkillText(path, "x")))))
        }
        assertTrue(invalid(variant.copy(body = "header fixture-local-token")))
        assertTrue(invalid(variant.copy(body = "hidden\u202ecommand")))
        assertTrue(invalid(variant.copy(references = listOf(AccountSkillText("a.md", "Bearer synthetic-test-value")))))
        assertTrue(invalid(variant.copy(body = "x".repeat(131073))))
        assertEquals(pack, Json.decodeFromString<AccountSkillPack>(pack.checkedContent()))
    }

    @Test
    fun directCloudArchiveInspectionBuildsValidatedPackWithoutInstallingLocally() = runBlocking {
        val root = Files.createTempDirectory("cloud-skill-inspect-test").toFile()
        try {
            val repository = TextSkillPackageRepository(root) { null }
            val archive = ByteArrayOutputStream().use { out ->
                ZipOutputStream(out).use { zip ->
                    zip.putNextEntry(ZipEntry("SKILL.md"))
                    zip.write(
                        """
                        ---
                        name: Brief
                        description: Summarize messages
                        ---
                        Write a summary following [style](references/style.md).
                        """.trimIndent().toByteArray()
                    )
                    zip.closeEntry()
                    zip.putNextEntry(ZipEntry("references/style.md"))
                    zip.write("Use two sentences".toByteArray())
                    zip.closeEntry()
                }
                out.toByteArray()
            }

            val inspected = repository.accountPackFromStream(ByteArrayInputStream(archive), "brief.zip")

            assertEquals("Brief", inspected.title)
            assertEquals(1, inspected.variants.size)
            val inspectedVariant = inspected.variants.single()
            assertEquals("Brief", inspectedVariant.name)
            assertTrue(inspectedVariant.body.contains("Write a summary"))
            assertEquals(listOf(AccountSkillText("references/style.md", "Use two sentences")), inspectedVariant.references)
            assertTrue(inspectedVariant.dependencies.isEmpty())
            assertEquals(inspected, Json.decodeFromString<AccountSkillPack>(inspected.checkedContent()))
            assertTrue(repository.packages.value.isEmpty())
            assertTrue(root.listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }
}
