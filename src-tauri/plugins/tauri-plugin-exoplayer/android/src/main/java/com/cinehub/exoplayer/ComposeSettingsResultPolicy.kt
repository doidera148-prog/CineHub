package com.cinehub.exoplayer

internal data class ComposeSettingsResult(val action: String, val payload: String?)

/** Keeps Activity Result navigation separate from preference persistence. */
internal object ComposeSettingsResultPolicy {
    const val MAX_PAYLOAD_CHARS = 2_000

    fun normalize(
        resultOk: Boolean,
        rawAction: String?,
        rawPayload: String?
    ): ComposeSettingsResult? {
        if (!resultOk) return null

        return when (rawAction) {
            "advanced" -> ComposeSettingsResult(action = "advanced", payload = null)
            "library" -> ComposeSettingsResult(action = "library", payload = null)
            "export_diagnostics" -> ComposeSettingsResult(
                action = "export_diagnostics",
                payload = null
            )
            "save" -> {
                val payload = rawPayload?.takeIf {
                    it.isNotBlank() && it.length <= MAX_PAYLOAD_CHARS
                } ?: return null
                ComposeSettingsResult(action = "save", payload = payload)
            }
            else -> null
        }
    }
}
