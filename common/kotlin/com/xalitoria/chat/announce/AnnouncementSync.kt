package com.xalitoria.chat.announce

import com.xalitoria.chat.announce.AnnouncementStore.Pending
import com.xalitoria.chat.protocol.Entry
import com.xalitoria.util.redis.Assigned
import com.xalitoria.util.redis.RedisConfig
import com.xalitoria.util.redis.RedisLink
import com.xalitoria.util.redis.RedisLog
import com.xalitoria.util.redis.Versioned
import com.xalitoria.util.redis.VersionedHash

/**
 * Shares the announcements of an [AnnouncementStore] through Redis, which holds the set every server and the proxy
 * agree on, so nobody has to be online for it to be had.
 *
 * Redis keeps a [VersionedHash] from each key to its json (nothing is a removal) and a channel that is told the key
 * whenever one is taken: the newest save of a key wins, by Redis's own clock, and the decision is made inside Redis, so
 * two saves at once can't both win.
 *
 * On connecting (startup, a reload, and after a lost connection) the holder first sends the saves Redis
 * hasn't taken yet ([flush]), so every stamp is on Redis's clock before any is compared, then reads the whole hash and
 * applies what [server] should hold, then offers everything it has settled, which heals a hash that was emptied.
 *
 * [server] names whose announcements to take: null, for the proxy, takes all of them. [apply] is called with the
 * entries to apply, which may be none: a first start uses the answer to create its file. Everything here runs on
 * threads of its own, and a Redis that can't be reached is retried until [close] (that is [RedisLink]). A closed sync
 * stays quiet for good; a new one takes its place when the settings change.
 */
class AnnouncementSync(
    private val settings: RedisConfig,
    private val store: AnnouncementStore,
    private val server: () -> String?,
    private val apply: (List<Entry>) -> Unit,
    private val log: Log,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Called when a sync with Redis has finished, [apply] included: the pull that follows a start, a reload or a lost connection. */
    private val synced: () -> Unit = {},
) : AutoCloseable {
    /** Logging callback interface forwarded to [RedisLink] during announcement sync. */
    interface Log : RedisLog

    private val shared = VersionedHash("${settings.prefix}:announcements", "${settings.prefix}:announcements:changed")

    private val link: RedisLink = RedisLink(settings, listOf(shared.channel), log, "xalichat-redis", "announcements keep running from the files, and saves are sent when it is back", object : RedisLink.Listener {
        override fun connected() = sync()

        override fun message(channel: String, message: String) {
            try {
                log.debug("Redis says '$message' changed")
                val client = link.commands ?: return
                apply(store.relevant(server(), listOfNotNull(shared.read(client, message)?.let(::entry))))
            } catch (e: Exception) {
                log.warn("Could not read $message from Redis", e)
            }
        }
    })

    @Volatile
    private var running = true

    /** One flush at a time, so a save can't be sent twice or stamped with an older answer. */
    private val flushing = Any()

    fun start() {
        log.info("Sharing announcements through Redis at ${settings.address} (prefix '${settings.prefix}', ${if (settings.ssl) "TLS" else "no TLS"}, ${settings.login})")
        link.start()
    }

    /**
     * Sends the saves and removals the store has made that Redis hasn't taken, each stamped by Redis. One it already
     * holds a newer copy of is turned down, and that copy is applied in its place. While disconnected they wait, and
     * go with the connection's own sync. [quiet] leaves the result to the caller.
     */
    fun flush(quiet: Boolean = false) {
        synchronized(flushing) { send(quiet) }
    }

    private fun send(quiet: Boolean) {
        if (!running) return
        val pending = store.pending()
        if (pending.isEmpty()) return
        val client = link.commands
        if (client == null) {
            val message = "Not connected to Redis; ${describe(pending.map { it.key to (it.json != null) })} will be sent when it is back"
            if (link.attempted && !quiet) log.info(message) else log.debug(message)
            return
        }
        val sent = ArrayList<Pending>()
        val newer = ArrayList<Entry>()
        try {
            for (save in pending) {
                // How long ago it was saved by this clock; never from the future, which only a clock set back could say.
                val age = (clock() - save.saved).coerceAtLeast(0)
                when (val result = shared.assign(client, save.key, age, save.json)) {
                    is Assigned.Taken -> {
                        store.settle(save, result.modified)
                        sent += save
                    }
                    is Assigned.Newer -> {
                        store.settle(save, 0)
                        result.held?.let { newer += entry(it) }
                        log.warn("Redis already holds a newer '${save.key}' than the one saved here, so it replaces this one")
                    }
                }
            }
        } catch (e: Exception) {
            log.warn("Could not send announcements to Redis; they go with the next sync", e)
        }
        if (sent.isNotEmpty() && !quiet) log.info("Sent ${describe(sent.map { it.key to (it.json != null) })} to Redis")
        if (newer.isNotEmpty() && running) apply(store.relevant(server(), newer))
    }

    /**
     * Reads the shared set again and offers everything held; for a reload. While disconnected it only says so, as
     * the connection syncs by itself once it is there.
     */
    fun sync() {
        val client = link.commands
        if (client == null || !running) {
            if (running) log.info("Not connected to Redis, so there is nothing to sync yet; this happens by itself once it is back")
            return
        }
        try {
            // First, so that everything saved here is on Redis's clock before it is compared with what Redis holds.
            flush(quiet = true)
            val master = shared.readAll(client).map(::entry)
            val wanted = store.relevant(server(), master)
            apply(wanted)
            val restored = restore(store.settledEntries())
            val summary = "Redis holds ${master.count { it.json != null }} announcements, ${wanted.count { it.json != null }} of them for this server" +
                if (restored > 0) "; gave it $restored it lacked" else ""
            log.info("Synced with Redis: $summary")
            synced()
        } catch (e: Exception) {
            log.warn("Could not sync announcements with Redis", e)
        }
    }

    /** Gives Redis the [entries] it lacks or holds older, with the times they already have; returns how many it took. */
    private fun restore(entries: List<Entry>): Int {
        val client = link.commands ?: return 0
        return entries.count { shared.restore(client, Versioned(it.key, it.modified, it.json)) }
    }

    /** "2 changed announcements (a, -b)" for the log; a removal has a minus. */
    private fun describe(changed: List<Pair<String, Boolean>>): String {
        val keys = changed.take(5).joinToString(", ") { change -> if (change.second) change.first else "-${change.first}" }
        return "${changed.size} changed announcement${if (changed.size == 1) "" else "s"} ($keys${if (changed.size > 5) ", …" else ""})"
    }

    override fun close() {
        if (running && link.connected) log.info("Disconnecting from Redis")
        running = false
        link.close()
    }

    private fun entry(held: Versioned) = Entry(held.key, held.modified, held.value)

    companion object {
        /** "updated a, b; removed c" for the log: what [entries] did, a removal being one without json. */
        fun summarize(entries: List<Entry>): String {
            fun keys(of: List<Entry>) = of.take(5).joinToString(", ") { it.key } + if (of.size > 5) ", … (${of.size} in all)" else ""
            val removed = entries.filter { it.json == null }
            val updated = entries.filter { it.json != null }
            return listOfNotNull(
                updated.takeIf { it.isNotEmpty() }?.let { "updated ${keys(it)}" },
                removed.takeIf { it.isNotEmpty() }?.let { "removed ${keys(it)}" },
            ).joinToString("; ")
        }
    }
}
