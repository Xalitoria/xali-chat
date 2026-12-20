package com.xalitoria.chat.logs

import com.xalitoria.util.redis.RedisConfig
import com.xalitoria.util.redis.RedisLink
import com.xalitoria.util.redis.RedisLog
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Tells the other servers and the proxy, through Redis, that logs were written to the shared database, and hears the
 * same from them, so a log page needn't read the database to find out whether anything is new.
 *
 * [written] is called once a batch has reached the database. It counts in [changes] at once, and sends one ping within
 * [window] milliseconds of the first write after the last one, so a busy chat sends a ping a second and never one per
 * message. A ping carries no log, only that there is something to read. The channel is `<prefix>:logs:changed`, with the
 * prefix of the announcements, so the same `redis` settings serve both.
 *
 * Connected, [LogChanges.trusted] is true and [changes] is also bumped every [HEARTBEAT_SECONDS], so a ping that got
 * lost makes viewers read the database again soon after instead of never. A Redis that can't be reached is retried until
 * [close] ([RedisLink]), and counts as unconnected meanwhile. Nothing is started when `redis.enable` or `log-pings` is off, and
 * [written] still counts for this process alone.
 */
class LogPings(
    private val settings: RedisConfig,
    /** Whether the pings are wanted at all: the `log-pings` setting. */
    private val pings: Boolean,
    /** Names this process in debug output; pings from this process are never taken as news. */
    private val origin: String,
    private val changes: LogChanges,
    private val log: RedisLog,
    private val window: Long = 1_000,
) : AutoCloseable {
    private val channel = "${settings.prefix}:logs:changed"
    private val id = UUID.randomUUID().toString()

    private val link = RedisLink(settings, [channel], log, "xalichat-log-pings-redis", "log changes are read from the database until it is back", object : RedisLink.Listener {
        override fun connected() {
            // Pings from before now were missed, so whatever is shown is worth checking.
            changes.trusted = true
            changes.bump()
        }

        override fun message(channel: String, message: String) {
            if (message.substringBefore('|') == id) return
            log.debug("Log ping from ${message.substringAfter('|')}")
            changes.bump()
        }

        override fun disconnected() {
            changes.trusted = false
        }
    })

    @Volatile
    private var running = true

    private val scheduled = AtomicBoolean()

    private val timer = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "xalichat-log-pings").apply { isDaemon = true }
    }

    val active: Boolean get() = settings.enable && pings

    fun start() {
        if (!active) return
        log.info("Sharing log changes through Redis at ${settings.address} (channel $channel)")
        link.start()
        timer.scheduleWithFixedDelay({ if (changes.trusted) changes.bump() }, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS)
    }

    /** A batch of log entries has been written to the database. */
    fun written() {
        changes.bump()
        if (!active || !running || !scheduled.compareAndSet(false, true)) return
        try {
            timer.schedule({
                scheduled.set(false)
                val client = link.commands ?: return@schedule log.debug("Not connected to Redis, so the log ping is not sent")
                try {
                    client.publish(channel, "$id|$origin")
                } catch (e: Exception) {
                    log.debug("Could not send a log ping: ${e.message}")
                }
            }, window, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            scheduled.set(false)
        }
    }

    override fun close() {
        running = false
        changes.trusted = false
        timer.shutdownNow()
        link.close()
    }

    private companion object {
        const val HEARTBEAT_SECONDS = 30L
    }
}
