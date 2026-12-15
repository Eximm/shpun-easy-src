package online.shpyn.easy.core.slots

/**
 * Addresses of one slot (#25): the panel's primary URL and its backup on another HTTPS host. Both carry
 * the same token; the backup is tried once when the primary is temporarily unavailable. The roles never swap.
 */
data class SlotUrls(val primary: String, val fallback: String? = null) {
    init {
        require(fallback == null || fallback != primary) { "backup equals primary" }
    }
}

/**
 * Storage operations a slot needs for a verified replacement. Implemented on top of v2rayNG storage in the app.
 * "Staged" data lives apart from the slot until [commitStaged]; the slot itself is never modified before that.
 */
interface SlotStorage {
    /** Primary URL currently stored for the slot, or null when the slot is empty. */
    fun currentUrl(slot: SlotId): String?

    /** Stores the addresses in an empty slot (no servers yet). */
    fun writeNew(slot: SlotId, urls: SlotUrls, title: String?)

    /** Same primary URL: updates the title and the backup address, each only when given (absent never clears). */
    fun updateMeta(slot: SlotId, title: String?, fallback: String?)

    /** Downloads and parses [urls] into staging (backup on temporary failure). True only when usable. May throw. */
    fun fetchStaged(slot: SlotId, urls: SlotUrls, title: String?): Boolean

    /** Makes the staged addresses, servers and metadata the slot's; drops the slot's previous servers and statistics. */
    fun commitStaged(slot: SlotId, title: String?)

    /** Removes staging data; the slot stays as it was. */
    fun discardStaged(slot: SlotId)
}

enum class SlotChange { CREATED, UNCHANGED, REPLACED, REPLACEMENT_FAILED }

/**
 * Assigns subscription addresses to a slot without ever losing a working slot (#10): a different primary URL
 * replaces the current one only after the new subscription was downloaded and verified in staging.
 */
class SlotReplacer(private val storage: SlotStorage) {
    fun assign(slot: SlotId, url: String, title: String?): SlotChange = assign(slot, SlotUrls(url), title)

    fun assign(slot: SlotId, urls: SlotUrls, title: String?): SlotChange {
        val current = storage.currentUrl(slot)
        return when {
            current.isNullOrBlank() -> {
                storage.writeNew(slot, urls, title)
                SlotChange.CREATED
            }
            current == urls.primary -> {
                storage.updateMeta(slot, title, urls.fallback)
                SlotChange.UNCHANGED
            }
            else -> {
                val ok = try {
                    storage.fetchStaged(slot, urls, title)
                } catch (e: Exception) {
                    false
                }
                if (ok) {
                    storage.commitStaged(slot, title)
                    SlotChange.REPLACED
                } else {
                    storage.discardStaged(slot)
                    SlotChange.REPLACEMENT_FAILED
                }
            }
        }
    }
}
