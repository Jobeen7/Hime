// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

/**
 * Clean dynamic placeholder resolver for Cskin foreground text and toolbar chips.
 *
 * Keeps raw template strings separate from resolved display text so live updates
 * (schema switches, composing changes, return-key label changes, option toggles)
 * can refresh labels in place without logging user text values.
 */
object CskinDynamicTextResolver {

    sealed interface Token {
        data object SchemaName : Token
        data object ReturnKeyType : Token
        data object Preedit : Token
        data object FirstCandidate : Token
        data object CandidateComment : Token
        data class OptionLabel(val name: String, val abbreviated: Boolean) : Token
    }

    private const val VAR_SCHEMA = "\$rimeSchemaName"
    private const val VAR_RETURN = "\$returnKeyType"
    private const val VAR_PREEDIT = "\$rimePreedit"
    private const val VAR_CANDIDATE = "\$rimeCandidate"
    private const val VAR_COMMENT = "\$rimeCandidateComment"
    private const val PREFIX_OPTION = "optionLabel\$"
    private const val PREFIX_OPTION_ABBR = "optionLabelAbbreviated\$"

    private val KNOWN_VARIABLES = listOf(
        VAR_SCHEMA,
        VAR_RETURN,
        VAR_PREEDIT,
        VAR_CANDIDATE,
        VAR_COMMENT,
    )

    fun containsDynamicVariable(raw: String): Boolean =
        KNOWN_VARIABLES.any { raw.contains(it) } ||
            raw.contains(PREFIX_OPTION) ||
            raw.contains(PREFIX_OPTION_ABBR)

    fun parseToken(raw: String): Token? = when {
        raw == VAR_SCHEMA -> Token.SchemaName
        raw == VAR_RETURN -> Token.ReturnKeyType
        raw == VAR_PREEDIT -> Token.Preedit
        raw == VAR_CANDIDATE -> Token.FirstCandidate
        raw == VAR_COMMENT -> Token.CandidateComment
        raw.startsWith(PREFIX_OPTION_ABBR) ->
            Token.OptionLabel(raw.removePrefix(PREFIX_OPTION_ABBR), abbreviated = true)
        raw.startsWith(PREFIX_OPTION) ->
            Token.OptionLabel(raw.removePrefix(PREFIX_OPTION), abbreviated = false)
        else -> null
    }

    fun resolve(
        template: String,
        state: CskinInputState,
        schemeName: String,
        preeditText: String = "",
        firstCandidate: String = "",
        candidateComment: String = "",
        optionLabelProvider: (name: String, abbreviated: Boolean) -> String? = { _, _ -> null },
    ): String {
        if (!template.contains('$')) return template
        val exact = parseToken(template)
        if (exact != null) {
            return resolveToken(
                token = exact,
                state = state,
                schemeName = schemeName,
                preeditText = preeditText,
                firstCandidate = firstCandidate,
                candidateComment = candidateComment,
                optionLabelProvider = optionLabelProvider,
            )
        }
        var out = template
        if (out.contains(VAR_SCHEMA)) {
            out = out.replace(VAR_SCHEMA, schemeName.ifBlank { state.rimeSchema.orEmpty() })
        }
        if (out.contains(VAR_RETURN)) {
            out = out.replace(VAR_RETURN, state.returnKeyLabel.ifBlank { "换行" })
        }
        if (out.contains(VAR_PREEDIT)) {
            out = out.replace(VAR_PREEDIT, preeditText)
        }
        if (out.contains(VAR_CANDIDATE)) {
            out = out.replace(VAR_CANDIDATE, firstCandidate)
        }
        if (out.contains(VAR_COMMENT)) {
            out = out.replace(VAR_COMMENT, candidateComment)
        }
        return out
    }

    private fun resolveToken(
        token: Token,
        state: CskinInputState,
        schemeName: String,
        preeditText: String,
        firstCandidate: String,
        candidateComment: String,
        optionLabelProvider: (name: String, abbreviated: Boolean) -> String?,
    ): String = when (token) {
        Token.SchemaName -> schemeName.ifBlank { state.rimeSchema.orEmpty() }
        Token.ReturnKeyType -> state.returnKeyLabel.ifBlank { "换行" }
        Token.Preedit -> preeditText
        Token.FirstCandidate -> firstCandidate
        Token.CandidateComment -> candidateComment
        is Token.OptionLabel -> optionLabelProvider(token.name, token.abbreviated).orEmpty()
    }
}
