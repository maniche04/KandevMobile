package ca.mslab.forge.notify

/** Device-local presentation policy shared by the live connection and both push transports. */
internal enum class NotificationMode(val label: String, val detail: String) {
    Live("Live progress", "Progress, requests for input and finished turns"),
    Alerts("Alerts only", "Requests for input and finished turns"),
    Finished("Finished only", "Completed and failed turns. Check Forge for pending approvals and questions.");

    val showProgress: Boolean get() = this == Live
    fun allows(kind: AlertKind): Boolean = kind != AlertKind.NeedsYou || this != Finished

    companion object {
        fun of(saved: String?): NotificationMode = entries.firstOrNull { it.name == saved } ?: Live
    }
}
