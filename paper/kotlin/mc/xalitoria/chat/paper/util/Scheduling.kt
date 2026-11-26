package mc.xalitoria.chat.paper.util

import com.xalitoria.util.bukkit.onGlobalThread
import com.xalitoria.util.bukkit.runTask
import com.xalitoria.util.bukkit.runTaskTimer
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.completeWith
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin

/*
 * Where code runs, on Paper and on Folia: util's scheduler helpers (`Entity.runTask`, `Plugin.runTask`, `runOwned` and
 * the rest), with the shapes this plugin's callers like added.
 */

/** Runs [block] on the global region (the main thread on Paper): console commands, and anything that isn't about one player or place. */
fun Plugin.runGlobal(block: () -> Unit) {
    runTask { block() }
}

/** Runs [block] on the global region every [period] ticks, after one, until it cancels the task it is handed. */
fun Plugin.runGlobalRepeating(period: Long, block: (ScheduledTask) -> Unit): ScheduledTask =
    runTaskTimer(1, period) { block(task) }

/**
 * Runs [block] on the thread that owns [player] when online, otherwise on the global region, returning its result or
 * rethrowing what it threw. Falls back to the global region if [player] leaves before the task runs.
 */
suspend fun <T> Plugin.onTargetThread(player: Player?, block: () -> T): T {
    if (player == null) return onGlobalThread(block)
    val result = CompletableDeferred<T>()
    val scheduled = player.scheduler.run(
        this,
        { result.completeWith(runCatching(block)) },
        { runTask { result.completeWith(runCatching(block)) } },
    )
    if (scheduled == null) runTask { result.completeWith(runCatching(block)) }
    return result.await()
}
