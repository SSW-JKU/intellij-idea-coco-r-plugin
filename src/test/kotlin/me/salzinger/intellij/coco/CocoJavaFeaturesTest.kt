package me.salzinger.intellij.coco

import com.intellij.codeInsight.InferredAnnotationsManager
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.lang.java.JavaLanguage
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.psi.PsiParameter
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase
import me.salzinger.intellij.coco.settings.CocoConfiguration
import me.salzinger.intellij.coco.settings.CocoInjectionMode
import java.io.File

class CocoJavaFeaturesTest : LightJavaCodeInsightFixtureTestCase() {

    override fun tearDown() {
        try {
            CocoConfiguration.saveSettings(project, CocoConfiguration.State())
        } finally {
            super.tearDown()
        }
    }

    private fun injectedLanguage(mode: CocoInjectionMode): Any? {
        CocoConfiguration.saveSettings(project, CocoConfiguration.State(mode))
        myFixture.configureByText(
            "Demo$mode.ATG",
            """
            COMPILER Demo$mode
            PRODUCTIONS
              Demo$mode = "a" (. int val<caret>ue = 1; .) .
            END Demo$mode.
            """.trimIndent(),
        )
        return myFixture.file.language
    }

    fun testSimpleInjection() {
        assertEquals(JavaLanguage.INSTANCE, injectedLanguage(CocoInjectionMode.SIMPLE))
    }

    fun testAdvancedInjection() {
        assertEquals(JavaLanguage.INSTANCE, injectedLanguage(CocoInjectionMode.ADVANCED))
    }

    fun testCompletesTokenKinds() {
        for (mode in listOf(CocoInjectionMode.SIMPLE, CocoInjectionMode.ADVANCED)) {
            CocoConfiguration.saveSettings(project, CocoConfiguration.State(mode))
            myFixture.configureByText(
                "Demo$mode.ATG",
                """
                COMPILER Demo$mode
                CHARACTERS letter = "abc".
                TOKENS
                  myIdent = letter { letter }.
                  arrow = "->".
                PRAGMAS option = '$' letter.
                PRODUCTIONS
                  Demo$mode = myIdent "while" "->" '<' (. Object kind = TokenKind.<caret>; .) .
                END Demo$mode.
                """.trimIndent(),
            )
            myFixture.completeBasic()
            val constants = myFixture.lookupElementStrings.orEmpty().filter { it.uppercase() == it }
            assertSameElements(constants, "EOF", "MY_IDENT", "ARROW", "WHILE", "LESS", "NO_SYM", "OPTION")
        }
    }

    /** Gutter icons for generated code cause errors, because it does not exist in the editor. */
    fun testGeneratedCodeHasNoGutterIcons() {
        CocoConfiguration.saveSettings(project, CocoConfiguration.State(CocoInjectionMode.ADVANCED))
        myFixture.configureByText(
            "Demo.ATG",
            """
            COMPILER Demo
            PRODUCTIONS
              Demo = Recursive<out int n> NotNull<"a">.
              Recursive<out int n> = "a" (. n = 1; .) [ Recursive<out n> ].
              NotNull<String s> (. int n = 1; .) = "b" (. s.tr<caret>im(); .) [ NotNull<s> ].
            END Demo.
            """.trimIndent(),
        )
        val parameters = PsiTreeUtil.findChildrenOfType(myFixture.file, PsiParameter::class.java)
        assertEquals(listOf("s"), parameters.map { it.name })
        val annotations = InferredAnnotationsManager.getInstance(project)
        assertEmpty(parameters.flatMap { annotations.findInferredAnnotations(it).toList() })

        myFixture.editor.caretModel.moveToOffset(0)
        myFixture.checkHighlighting(false, false, false)
    }

    fun testHighlightsGrammarOfCoco() {
        for (mode in CocoInjectionMode.entries) {
            CocoConfiguration.saveSettings(project, CocoConfiguration.State(mode))
            myFixture.configureByText("Coco$mode.ATG", File("CocoR-Java/src/main/coco/Coco.atg").readText())
            assertEmpty(myFixture.doHighlighting(HighlightSeverity.ERROR))
        }
    }

    fun testInjectedCodeHasNoBackground() {
        for (mode in listOf(CocoInjectionMode.SIMPLE, CocoInjectionMode.ADVANCED)) {
            injectedLanguage(mode)
            // move out of the Java code, to highlight the whole grammar
            myFixture.editor.caretModel.moveToOffset(0)
            assertContainsElements(myFixture.doHighlighting().map { it.text }, "int")

            val scheme = myFixture.editor.colorsScheme
            val highlighters = DocumentMarkupModel.forDocument(myFixture.editor.document, project, true).allHighlighters
            assertNotEmpty(highlighters.toList())
            assertEmpty(highlighters.mapNotNull { it.getTextAttributes(scheme)?.backgroundColor })
        }
    }

    fun testDisabledInjection() {
        assertEquals(CocoLanguage.INSTANCE, injectedLanguage(CocoInjectionMode.DISABLED))
    }
}
