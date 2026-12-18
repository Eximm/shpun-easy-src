package online.shpyn.easy.core.split

/**
 * #62 split tunnelling: the list of apps the user can send straight to the network, without the VPN.
 * Pure logic for the screen; the chosen packages stay on the phone and are never sent anywhere.
 */
object SplitApps {
    data class App(val pkg: String, val label: String)

    /**
     * Apps to show for [query] (name or package, any case). Apps that went direct when the screen opened
     * ([pinned]) come first, then the rest by name: rows do not jump while the user switches them.
     */
    fun visible(apps: List<App>, query: String, pinned: Set<String>): List<App> {
        val q = query.trim().lowercase()
        return apps.asSequence()
            .filter { q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) }
            .sortedWith(compareBy<App>({ it.pkg !in pinned }, { it.label.lowercase() }, { it.pkg }))
            .toList()
    }

    /**
     * What the screen lists: launchable apps without ourselves, plus apps already sent direct that are
     * still installed (an app without an icon on the home screen must still be switchable back).
     */
    fun candidates(launchable: List<App>, installedDirect: List<App>, self: String): List<App> =
        (launchable + installedDirect).filter { it.pkg != self }.distinctBy { it.pkg }

    /** Direct apps that are no longer installed are dropped when the list is saved. */
    fun cleaned(direct: Set<String>, installed: Set<String>, self: String): Set<String> =
        direct.filter { it in installed && it != self }.toSet()
}
