package com.dungjax.roicpp.editor

import android.os.Bundle
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.completion.CompletionItemKind
import io.github.rosemoe.sora.lang.completion.CompletionPublisher
import io.github.rosemoe.sora.lang.completion.SimpleCompletionItem
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.SymbolPairMatch
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

data class EditorCompletionCandidate(
    val label: String,
    val detail: String,
    val insertText: String,
    val lspKind: Int = 1
)

/**
 * Lightweight C++20/23 Language provider for Sora Editor with fast lexical highlighting,
 * bracket pairing, smart indentation, keyword/STL completion, and optional real-time
 * clangd LSP completion hook.
 */
class CppLanguage(
    private val lspCompletionProvider: ((line0Based: Int, col0Based: Int) -> List<EditorCompletionCandidate>)? = null
) : EmptyLanguage() {

    private val analyzer = CppAnalyzeManager()

    override fun getAnalyzeManager(): AnalyzeManager = analyzer

    override fun getInterruptionLevel(): Int = Language.INTERRUPTION_LEVEL_SLIGHT

    override fun getSymbolPairs(): SymbolPairMatch {
        return SymbolPairMatch.DefaultSymbolPairs()
    }

    override fun getIndentAdvance(content: ContentReference, line: Int, column: Int): Int {
        if (line < 0 || line >= content.lineCount) return 0
        val text = content.getLine(line).subSequence(0, column.coerceAtMost(content.getColumnCount(line))).toString()
        val trimmed = text.trimEnd()
        return if (trimmed.endsWith("{") || trimmed.endsWith(":")) 4 else 0
    }

    override fun useTab(): Boolean = false

    override fun requireAutoComplete(
        content: ContentReference,
        position: CharPosition,
        publisher: CompletionPublisher,
        extraArguments: Bundle
    ) {
        val lineStr = content.getLine(position.line).toString()
        val end = position.column.coerceAtMost(lineStr.length)
        var start = end
        while (start > 0 && (lineStr[start - 1].isLetterOrDigit() || lineStr[start - 1] == '_' || lineStr[start - 1] == '#')) {
            start--
        }
        val prefix = lineStr.substring(start, end)

        // 1. Live clangd LSP completions (runs on Sora's background completion worker thread)
        val lspItems = runCatching {
            lspCompletionProvider?.invoke(position.line, position.column).orEmpty()
        }.getOrDefault(emptyList())

        val seenLabels = HashSet<String>()
        for (item in lspItems.take(40)) {
            if (seenLabels.add(item.label)) {
                publisher.addItem(
                    SimpleCompletionItem(
                        item.label,
                        item.detail.ifBlank { "clangd" },
                        prefix.length,
                        item.insertText
                    ).kind(mapLspKind(item.lspKind))
                )
            }
        }

        // 2. Built-in C++20 keyword & STL fallback
        if (prefix.length < 2) return
        val matches = (CPP_KEYWORDS + CPP_STL_SNIPPETS)
            .filter { it.startsWith(prefix, ignoreCase = false) && it != prefix && it !in seenLabels }
            .take(25)

        for (candidate in matches) {
            val kind = if (candidate in CPP_KEYWORDS) {
                CompletionItemKind.Keyword
            } else {
                CompletionItemKind.Snippet
            }
            publisher.addItem(
                SimpleCompletionItem(
                    candidate,
                    if (kind == CompletionItemKind.Keyword) "C++ keyword" else "C++ STL",
                    prefix.length,
                    candidate
                ).kind(kind)
            )
        }
    }

    private fun mapLspKind(lspKind: Int): CompletionItemKind = when (lspKind) {
        2, 3 -> CompletionItemKind.Method
        4 -> CompletionItemKind.Constructor
        5 -> CompletionItemKind.Field
        6 -> CompletionItemKind.Variable
        7 -> CompletionItemKind.Class
        8 -> CompletionItemKind.Interface
        9 -> CompletionItemKind.Module
        10 -> CompletionItemKind.Property
        14 -> CompletionItemKind.Keyword
        15 -> CompletionItemKind.Snippet
        21 -> CompletionItemKind.Constant
        22 -> CompletionItemKind.Struct
        else -> CompletionItemKind.Identifier
    }

    private class CppAnalyzeManager : SimpleAnalyzeManager<Unit>() {
        override fun analyze(text: StringBuilder, delegate: Delegate<Unit>): Styles {
            val styles = Styles()
            val spans = MappedSpans.Builder()
            val lines = text.toString().split('\n')

            var inBlockComment = false
            for (lineIndex in lines.indices) {
                if (delegate.isCancelled) break
                val line = lines[lineIndex]
                val len = line.length
                var col = 0

                if (len == 0) {
                    spans.addNormalIfNull()
                    continue
                }

                // Preprocessor directive line (#include, #define, #pragma, etc.)
                val trimmedStart = line.trimStart()
                if (!inBlockComment && trimmedStart.startsWith("#")) {
                    spans.addIfNeeded(lineIndex, 0, TextStyle.makeStyle(EditorColorScheme.ANNOTATION))
                    continue
                }

                while (col < len) {
                    if (inBlockComment) {
                        spans.addIfNeeded(lineIndex, col, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                        val closeIdx = line.indexOf("*/", col)
                        if (closeIdx >= 0) {
                            col = closeIdx + 2
                            inBlockComment = false
                        } else {
                            col = len
                        }
                        continue
                    }

                    val ch = line[col]
                    when {
                        ch == '/' && col + 1 < len && line[col + 1] == '/' -> {
                            spans.addIfNeeded(lineIndex, col, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                            col = len
                        }

                        ch == '/' && col + 1 < len && line[col + 1] == '*' -> {
                            spans.addIfNeeded(lineIndex, col, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                            inBlockComment = true
                            col += 2
                        }

                        ch == '"' || ch == '\'' -> {
                            spans.addIfNeeded(lineIndex, col, TextStyle.makeStyle(EditorColorScheme.LITERAL))
                            val quote = ch
                            col++
                            while (col < len) {
                                if (line[col] == '\\' && col + 1 < len) {
                                    col += 2
                                } else if (line[col] == quote) {
                                    col++
                                    break
                                } else {
                                    col++
                                }
                            }
                        }

                        ch.isDigit() -> {
                            spans.addIfNeeded(lineIndex, col, TextStyle.makeStyle(EditorColorScheme.IDENTIFIER_VAR))
                            while (col < len && (line[col].isLetterOrDigit() || line[col] == '.' || line[col] == '\'')) {
                                col++
                            }
                        }

                        ch.isLetter() || ch == '_' -> {
                            val start = col
                            while (col < len && (line[col].isLetterOrDigit() || line[col] == '_')) {
                                col++
                            }
                            val word = line.substring(start, col)
                            val colorId = when {
                                word in CPP_KEYWORDS -> EditorColorScheme.KEYWORD
                                word in CPP_TYPES -> EditorColorScheme.IDENTIFIER_NAME
                                col < len && line[col] == '(' -> EditorColorScheme.FUNCTION_NAME
                                else -> EditorColorScheme.TEXT_NORMAL
                            }
                            spans.addIfNeeded(lineIndex, start, TextStyle.makeStyle(colorId))
                        }

                        ch in "{}()[]+-*/%=<>!&|^~?:;.," -> {
                            spans.addIfNeeded(lineIndex, col, TextStyle.makeStyle(EditorColorScheme.OPERATOR))
                            col++
                        }

                        else -> {
                            spans.addIfNeeded(lineIndex, col, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                            col++
                        }
                    }
                }
            }

            spans.determine(lines.size)
            styles.spans = spans.build()
            return styles
        }
    }

    companion object {
        val CPP_KEYWORDS = setOf(
            "alignas", "alignof", "auto", "bool", "break", "case", "catch", "char", "char8_t",
            "char16_t", "char32_t", "class", "co_await", "co_return", "co_yield", "concept",
            "const", "consteval", "constexpr", "constinit", "const_cast", "continue", "decltype",
            "default", "delete", "do", "double", "dynamic_cast", "else", "enum", "explicit",
            "export", "extern", "false", "float", "for", "friend", "goto", "if", "inline", "int",
            "long", "mutable", "namespace", "new", "noexcept", "nullptr", "operator", "private",
            "protected", "public", "register", "reinterpret_cast", "requires", "return", "short",
            "signed", "sizeof", "static", "static_assert", "static_cast", "struct", "switch",
            "template", "this", "thread_local", "throw", "true", "try", "typedef", "typeid",
            "typename", "union", "unsigned", "using", "virtual", "void", "volatile", "wchar_t",
            "while"
        )

        val CPP_TYPES = setOf(
            "std", "string", "string_view", "vector", "map", "unordered_map", "set",
            "unordered_set", "pair", "tuple", "array", "deque", "queue", "stack", "list",
            "unique_ptr", "shared_ptr", "weak_ptr", "optional", "variant", "span",
            "size_t", "int8_t", "int16_t", "int32_t", "int64_t",
            "uint8_t", "uint16_t", "uint32_t", "uint64_t"
        )

        val CPP_STL_SNIPPETS = listOf(
            "#include <iostream>",
            "#include <vector>",
            "#include <string>",
            "#include <algorithm>",
            "#include <unordered_map>",
            "std::cout << ",
            "std::cin >> ",
            "std::endl",
            "std::vector<",
            "std::string",
            "std::unique_ptr<",
            "std::shared_ptr<",
            "std::sort("
        )
    }
}
