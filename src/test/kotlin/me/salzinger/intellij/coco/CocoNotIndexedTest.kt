package me.salzinger.intellij.coco

import com.intellij.psi.PsiManager
import com.intellij.psi.PsiNameIdentifierOwner
import com.intellij.psi.search.searches.ReferencesSearch
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.JavaCodeInsightFixtureTestCase

class CocoNotIndexedTest : JavaCodeInsightFixtureTestCase() {

    fun testFindsUsagesWithoutIndex() {
        val virtualFile = myFixture.tempDirFixture.createFile(
            "excluded/Demo.ATG",
            """
            COMPILER Demo
            CHARACTERS digit = "0123456789".
            TOKENS number = digit {digit}.
            PRODUCTIONS
              Demo = Item { Item }.
              Item = number.
              Unused = number.
            END Demo.
            """.trimIndent(),
        )
        PsiTestUtil.addExcludedRoot(module, virtualFile.parent)

        val file = PsiManager.getInstance(project).findFile(virtualFile)!!
        val declarations: List<PsiNameIdentifierOwner> =
            findCharacterDeclarations(file) + findTokenDecls(file) + findProductions(file)
        val used = declarations.filter { ReferencesSearch.search(it, it.useScope).findFirst() != null }
        assertEquals(listOf("digit", "number", "Item"), used.map { it.name })
    }
}
