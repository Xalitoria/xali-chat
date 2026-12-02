package mc.xalitoria.chat.paper.util

/**
 * The keys of the proxy's master announcements, as the proxy last said them. A server holds only the announcements that
 * name it, so this is what lets `/xgannounce` complete a key it doesn't hold itself.
 */
object ProxyAnnouncements {
    @Volatile
    var keys: List<String> = []
        private set

    fun update(keys: List<String>) {
        this.keys = keys
    }
}
