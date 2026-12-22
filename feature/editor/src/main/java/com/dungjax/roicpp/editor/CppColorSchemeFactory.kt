package com.dungjax.roicpp.editor

import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

enum class CppEditorTheme {
    ONE_DARK,
    DRACULA,
    MONOKAI,
    LIGHT
}

object CppColorSchemeFactory {
    fun create(theme: CppEditorTheme): EditorColorScheme {
        return when (theme) {
            CppEditorTheme.ONE_DARK -> OneDarkScheme()
            CppEditorTheme.DRACULA -> DraculaScheme()
            CppEditorTheme.MONOKAI -> MonokaiScheme()
            CppEditorTheme.LIGHT -> GitHubLightScheme()
        }
    }

    private class OneDarkScheme : EditorColorScheme(true) {
        override fun applyDefault() {
            super.applyDefault()
            setColor(WHOLE_BACKGROUND, 0xFF1E222A.toInt())
            setColor(TEXT_NORMAL, 0xFFABB2BF.toInt())
            setColor(LINE_NUMBER_BACKGROUND, 0xFF1E222A.toInt())
            setColor(LINE_NUMBER, 0xFF5C6370.toInt())
            setColor(LINE_NUMBER_CURRENT, 0xFFABB2BF.toInt())
            setColor(LINE_DIVIDER, 0xFF2C313C.toInt())
            setColor(CURRENT_LINE, 0xFF282C34.toInt())
            setColor(SELECTION_INSERT, 0xFF61AFEF.toInt())
            setColor(SELECTION_HANDLE, 0xFF61AFEF.toInt())
            setColor(SELECTED_TEXT_BACKGROUND, 0xFF3E4451.toInt())
            setColor(KEYWORD, 0xFFC678DD.toInt())
            setColor(OPERATOR, 0xFF56B6C2.toInt())
            setColor(LITERAL, 0xFF98C379.toInt())
            setColor(COMMENT, 0xFF5C6370.toInt())
            setColor(ANNOTATION, 0xFFE5C07B.toInt())
            setColor(FUNCTION_NAME, 0xFF61AFEF.toInt())
            setColor(IDENTIFIER_NAME, 0xFFE06C75.toInt())
            setColor(IDENTIFIER_VAR, 0xFFD19A66.toInt())
        }
    }

    private class DraculaScheme : EditorColorScheme(true) {
        override fun applyDefault() {
            super.applyDefault()
            setColor(WHOLE_BACKGROUND, 0xFF282A36.toInt())
            setColor(TEXT_NORMAL, 0xFFF8F8F2.toInt())
            setColor(LINE_NUMBER_BACKGROUND, 0xFF282A36.toInt())
            setColor(LINE_NUMBER, 0xFF6272A4.toInt())
            setColor(LINE_NUMBER_CURRENT, 0xFFF8F8F2.toInt())
            setColor(LINE_DIVIDER, 0xFF44475A.toInt())
            setColor(CURRENT_LINE, 0xFF343746.toInt())
            setColor(SELECTION_INSERT, 0xFFBD93F9.toInt())
            setColor(SELECTION_HANDLE, 0xFFBD93F9.toInt())
            setColor(SELECTED_TEXT_BACKGROUND, 0xFF44475A.toInt())
            setColor(KEYWORD, 0xFFFF79C6.toInt())
            setColor(OPERATOR, 0xFFFF79C6.toInt())
            setColor(LITERAL, 0xFFF1FA8C.toInt())
            setColor(COMMENT, 0xFF6272A4.toInt())
            setColor(ANNOTATION, 0xFF8BE9FD.toInt())
            setColor(FUNCTION_NAME, 0xFF50FA7B.toInt())
            setColor(IDENTIFIER_NAME, 0xFF8BE9FD.toInt())
            setColor(IDENTIFIER_VAR, 0xFFFFB86C.toInt())
        }
    }

    private class MonokaiScheme : EditorColorScheme(true) {
        override fun applyDefault() {
            super.applyDefault()
            setColor(WHOLE_BACKGROUND, 0xFF272822.toInt())
            setColor(TEXT_NORMAL, 0xFFF8F8F2.toInt())
            setColor(LINE_NUMBER_BACKGROUND, 0xFF272822.toInt())
            setColor(LINE_NUMBER, 0xFF75715E.toInt())
            setColor(LINE_NUMBER_CURRENT, 0xFFF8F8F2.toInt())
            setColor(LINE_DIVIDER, 0xFF3E3D32.toInt())
            setColor(CURRENT_LINE, 0xFF3E3D32.toInt())
            setColor(SELECTION_INSERT, 0xFF66D9EF.toInt())
            setColor(SELECTION_HANDLE, 0xFF66D9EF.toInt())
            setColor(SELECTED_TEXT_BACKGROUND, 0xFF49483E.toInt())
            setColor(KEYWORD, 0xFFF92672.toInt())
            setColor(OPERATOR, 0xFFF92672.toInt())
            setColor(LITERAL, 0xFFE6DB74.toInt())
            setColor(COMMENT, 0xFF75715E.toInt())
            setColor(ANNOTATION, 0xFFA6E22E.toInt())
            setColor(FUNCTION_NAME, 0xFFA6E22E.toInt())
            setColor(IDENTIFIER_NAME, 0xFF66D9EF.toInt())
            setColor(IDENTIFIER_VAR, 0xFFAE81FF.toInt())
        }
    }

    private class GitHubLightScheme : EditorColorScheme(false) {
        override fun applyDefault() {
            super.applyDefault()
            setColor(WHOLE_BACKGROUND, 0xFFFFFFFF.toInt())
            setColor(TEXT_NORMAL, 0xFF24292F.toInt())
            setColor(LINE_NUMBER_BACKGROUND, 0xFFF6F8FA.toInt())
            setColor(LINE_NUMBER, 0xFF8C959F.toInt())
            setColor(LINE_NUMBER_CURRENT, 0xFF24292F.toInt())
            setColor(LINE_DIVIDER, 0xFFD0D7DE.toInt())
            setColor(CURRENT_LINE, 0xFFF6F8FA.toInt())
            setColor(SELECTION_INSERT, 0xFF0969DA.toInt())
            setColor(SELECTION_HANDLE, 0xFF0969DA.toInt())
            setColor(SELECTED_TEXT_BACKGROUND, 0xFFDDF4FF.toInt())
            setColor(KEYWORD, 0xFFCF222E.toInt())
            setColor(OPERATOR, 0xFF0550AE.toInt())
            setColor(LITERAL, 0xFF0A3069.toInt())
            setColor(COMMENT, 0xFF6E7781.toInt())
            setColor(ANNOTATION, 0xFF953800.toInt())
            setColor(FUNCTION_NAME, 0xFF8250DF.toInt())
            setColor(IDENTIFIER_NAME, 0xFF0550AE.toInt())
            setColor(IDENTIFIER_VAR, 0xFF0550AE.toInt())
        }
    }
}
