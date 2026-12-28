package me.salzinger.intellij.coco.action

import com.intellij.compiler.ProblemsView
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.compiler.CompileScope
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.pom.Navigatable
import com.intellij.pom.java.LanguageLevel
import com.intellij.psi.PsiManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.TestActionEvent
import com.intellij.testFramework.builders.JavaModuleFixtureBuilder
import com.intellij.testFramework.fixtures.JavaCodeInsightFixtureTestCase
import com.intellij.testFramework.replaceService
import me.salzinger.intellij.coco.java.getTokenKindDeclaration
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.Collections
import java.util.UUID
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/** Coco/R reads and writes files directly, so this needs a project on disk. */
class CocoRActionTest : JavaCodeInsightFixtureTestCase() {

    private val action = CocoRAction()
    private val messages: MutableList<String> = Collections.synchronizedList(mutableListOf())

    override fun tuneFixture(moduleBuilder: JavaModuleFixtureBuilder<*>) {
        // The generated code is checked for errors, which needs the Java class library.
        // Indexing a complete JDK takes a lot of memory, so only add the packages used by the frame files.
        val classes = FileUtil.createTempDirectory("java", null).toPath()
        for (packageName in listOf("java/io", "java/lang", "java/util", "java/util/function", "java/util/stream")) {
            val target = classes.resolve(packageName).createDirectories()
            Path.of(URI("jrt:/java.base/$packageName"))
                .listDirectoryEntries("*.class")
                .forEach { Files.copy(it, target.resolve(it.name)) }
        }
        moduleBuilder.setLanguageLevel(LanguageLevel.JDK_21)
        moduleBuilder.addLibrary("java", classes.toString())
    }

    override fun setUp() {
        super.setUp()
        // tests run background tasks synchronously on the UI thread by default
        System.setProperty(IGNORE_HEADLESS, "true")
        project.replaceService(ProblemsView::class.java, RecordingProblemsView(), testRootDisposable)
    }

    override fun tearDown() {
        try {
            System.clearProperty(IGNORE_HEADLESS)
        } finally {
            super.tearDown()
        }
    }

    private fun addGrammar(production: String): VirtualFile {
        return myFixture.addFileToProject(
            "demo/Demo.ATG",
            """
            COMPILER Demo
            PRODUCTIONS
              Demo = $production .
            END Demo.
            """.trimIndent(),
        ).virtualFile
    }

    private fun addFrame(name: String) {
        myFixture.addFileToProject(name, frame(name))
    }

    private fun frame(name: String): String = File("CocoR-Java/src/main/resources/Coco/$name").readText()

    private fun addFrames() {
        addFrame("Parser.frame")
        addFrame("Scanner.frame")
    }

    private fun run(file: VirtualFile) {
        val context = SimpleDataContext.builder()
            .add(CommonDataKeys.PROJECT, project)
            .add(CommonDataKeys.VIRTUAL_FILE_ARRAY, arrayOf(file))
            .build()
        val event = TestActionEvent.createTestEvent(action, context)
        action.update(event)
        assertTrue(event.presentation.isEnabledAndVisible)
        action.actionPerformed(event)
    }

    private fun runToCompletion(file: VirtualFile) {
        run(file)
        // the last message is always the summary
        PlatformTestUtil.waitWithEventsDispatching("Coco/R did not finish", { messages.any { "completed" in it } }, 30)
    }

    private fun generated(name: String): String? {
        return myFixture.tempDirFixture.getFile("demo/$name")?.let { VfsUtil.loadText(it) }
    }

    fun testGeneratesScannerAndParser() {
        addFrames()
        runToCompletion(addGrammar("\"a\" (. int value = 1; .)"))

        assertTrue(generated("Scanner.java")!!.contains("package demo;"))
        assertTrue(generated("Parser.java")!!.contains("int value = 1;"))
        assertEquals(listOf("Coco/R Compiler for 'Demo.ATG'  completed successfully"), messages)
    }

    fun testUsesBundledFramesByDefault() {
        runToCompletion(addGrammar("\"a\""))

        assertNotNull(generated("Scanner.java"))
        assertNotNull(generated("Parser.java"))
        assertEquals(listOf("Coco/R Compiler for 'Demo.ATG'  completed successfully"), messages)
    }

    fun testUsesFramesOfProject() {
        addFrame("Scanner.frame")
        val customFrame = frame("Parser.frame").replace("class Parser {", "class Parser { // custom")
        myFixture.addFileToProject("Parser.frame", customFrame)
        runToCompletion(addGrammar("\"a\""))

        assertTrue(generated("Parser.java")!!.contains("class Parser { // custom"))
    }

    /** Also covers the submodule layout, where the frame files are not in a parent directory of the grammar. */
    fun testGeneratesParserOfCoco() {
        val sources = File("CocoR-Java/src/main")
        for (name in listOf("Coco.atg", "Copyright.frame")) {
            myFixture.addFileToProject("src/main/coco/$name", File(sources, "coco/$name").readText())
        }
        runToCompletion(myFixture.tempDirFixture.getFile("src/main/coco/Coco.atg")!!)

        // the enum is also used for completion in the grammar
        val grammar = PsiManager.getInstance(project).findFile(
            myFixture.tempDirFixture.getFile("src/main/coco/Coco.atg")!!,
        )!!
        val declaration = getTokenKindDeclaration(grammar)
        val kinds = declaration.substringAfter("{").substringBefore("}").split(",").map { it.trim() }
        val generatedKinds = File(sources, "java/Coco/Parser.java").readText()
            .substringAfter("enum TokenKind {")
            .substringBefore(";")
            .lines()
            .map { it.substringBefore("//").trim().trimEnd(',') }
            .filter { it.isNotEmpty() }
        assertEquals(generatedKinds, kinds)

        for (name in listOf("Scanner.java", "Parser.java")) {
            val file = myFixture.tempDirFixture.getFile("Coco/$name")
            assertEquals(File(sources, "java/Coco/$name").readText(), file?.let { VfsUtil.loadText(it) })
        }
    }

    fun testMissingFrameIsReportedOnce() {
        val notifications = Collections.synchronizedList(mutableListOf<String>())
        project.messageBus.connect(testRootDisposable).subscribe(
            Notifications.TOPIC,
            object : Notifications {
                override fun notify(notification: Notification) {
                    notifications.add(notification.content)
                }
            },
        )
        addFrame("Parser.frame")
        run(addGrammar("\"a\""))

        PlatformTestUtil.waitWithEventsDispatching("No notification", { notifications.isNotEmpty() }, 30)
        assertEquals(listOf("Scanner.frame not found!"), notifications)
        assertNull(generated("Parser.java"))
    }

    fun testInvalidGrammar() {
        addFrames()
        runToCompletion(addGrammar("Missing"))

        assertNull(generated("Parser.java"))
        assertTrue(messages.toString(), messages.first().contains("Missing"))
    }

    fun testErrorsInSemanticActions() {
        addFrames()
        runToCompletion(addGrammar("\"a\" (. int value = \"text\"; .)"))

        assertTrue(generated("Parser.java")!!.contains("int value = \"text\";"))
        assertTrue(messages.toString(), messages.first().contains("Incompatible types"))
    }

    fun testErrorsInPragmasAreShownInGrammar() {
        addFrames()
        val grammar = myFixture.addFileToProject(
            "demo/Demo.ATG",
            """
            COMPILER Demo
            CHARACTERS letter = "abc".
            PRAGMAS option = '$' letter. (. int value = "text"; .)
            PRODUCTIONS
              Demo = "a" .
            END Demo.
            """.trimIndent(),
        ).virtualFile
        runToCompletion(grammar)

        myFixture.openFileInEditor(grammar)
        val errors = myFixture.doHighlighting(HighlightSeverity.ERROR).map { it.description }
        assertEquals(errors.toString(), 1, errors.size)
        assertTrue(errors.toString(), errors.single().contains("Incompatible types"))
    }

    private inner class RecordingProblemsView : ProblemsView(project) {
        override fun addMessage(
            type: Int,
            text: Array<String>,
            groupName: String?,
            navigatable: Navigatable?,
            exportTextPrefix: String?,
            rendererTextPrefix: String?,
            sessionId: UUID,
        ) {
            messages.add(text.joinToString("\n"))
        }

        override fun clearOldMessages(scope: CompileScope?, currentSessionId: UUID) = Unit
        override fun setProgress(text: String, fraction: Float) = Unit
        override fun setProgress(text: String) = Unit
        override fun clearProgress() = Unit
    }

    private companion object {
        const val IGNORE_HEADLESS = "intellij.progress.task.ignoreHeadless"
    }
}
