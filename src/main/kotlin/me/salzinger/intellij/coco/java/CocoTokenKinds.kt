package me.salzinger.intellij.coco.java

import Coco.IntellijCocoTokenKinds
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import com.intellij.psi.util.CachedValueProvider
import com.intellij.psi.util.CachedValuesManager
import com.intellij.psi.util.PsiTreeUtil
import me.salzinger.intellij.coco.findPragmaDecls
import me.salzinger.intellij.coco.findProductions
import me.salzinger.intellij.coco.findScannerSpecification
import me.salzinger.intellij.coco.findTokenDecls
import me.salzinger.intellij.coco.psi.CocoFactor
import me.salzinger.intellij.coco.psi.CocoTokenDecl
import me.salzinger.intellij.coco.psi.CocoTypes

private val SINGLE_LITERAL = Regex(""""([^"\\]|\\.)+"|'([^'\\]|\\.[^']*)'""")

/** The declaration of the enum that Coco/R generates for the tokens of a grammar. */
internal fun getTokenKindDeclaration(file: PsiFile): String {
    return CachedValuesManager.getCachedValue(file) {
        val names = findTokenKinds(file)
        CachedValueProvider.Result.create("\tenum TokenKind { ${names.joinToString()} }\n", file)
    }
}

private fun findTokenKinds(file: PsiFile): List<String> {
    val ignoreCase = findScannerSpecification(file)?.node?.findChildByType(CocoTypes.KEYWORD_IGNORECASE) != null

    fun symbolName(ident: PsiElement?, string: PsiElement?, char: PsiElement?): String? {
        return ident?.text ?: (string ?: char)?.text?.let { normalizeLiteral(it, ignoreCase) }
    }

    fun CocoTokenDecl.symbolName() = symbolName(ident, string, char)

    val tokenDecls = findTokenDecls(file)
    val terminals = tokenDecls.mapNotNullTo(LinkedHashSet()) { it.symbolName() }

    // literals in productions that are declared as a token use the kind of that token
    val declaredLiterals = tokenDecls.mapNotNullTo(HashSet()) { decl ->
        decl.tokenExpr?.text?.trim()?.takeIf { SINGLE_LITERAL.matches(it) }?.let { normalizeLiteral(it, ignoreCase) }
    }
    findProductions(file)
        .flatMap { PsiTreeUtil.findChildrenOfType(it, CocoFactor::class.java) }
        .mapNotNull { symbolName(null, it.string, it.char) }
        .filterTo(terminals) { it !in declaredLiterals }

    return IntellijCocoTokenKinds.getNames(terminals, findPragmaDecls(file).mapNotNull { it.tokenDecl.symbolName() })
}

/** Coco/R treats characters like strings, and does not allow empty ones. */
private fun normalizeLiteral(literal: String, ignoreCase: Boolean): String? {
    val content = literal.substring(1, literal.length - 1)
    if (content.isEmpty()) return null
    return "\"${if (ignoreCase) content.lowercase() else content}\""
}
