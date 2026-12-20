package mc.xalitoria.chat.paper.external.protocol

import com.comphenix.protocol.reflect.StructureModifier
import com.comphenix.protocol.wrappers.WrappedChatComponent
import com.comphenix.protocol.wrappers.WrappedDataWatcher
import com.xalitoria.util.message.GCOMP
import com.xalitoria.util.message.MINI
import com.xalitoria.util.message.toComponent
import java.util.Optional

/** Re-colorizes a ProtocolLib [WrappedChatComponent] through Adventure and returns the updated wrapper. */
internal fun WrappedChatComponent.protocolor(): WrappedChatComponent {
    val rawJson = json
    if (rawJson.isNullOrBlank()) return this
    return GCOMP.deserialize(rawJson)
        .protocolor()
        .let(GCOMP::serialize)
        .let(WrappedChatComponent::fromJson)
}

/** Re-colorizes the [WrappedChatComponent] at [index] in this packet modifier if present. */
internal fun StructureModifier<WrappedChatComponent>.protocolor(index: Int = 0) {
    if (size() <= index) return
    readSafely(index)?.let { write(index, it.protocolor()) }
}

/** Re-colorizes all text-bearing entries inside this [WrappedDataWatcher] in place. Returns whether any entry changed. */
internal fun WrappedDataWatcher.protocolorInPlace(): Boolean {
    var changed = false
    for (item in watchableObjects) {
        item ?: continue
        val prev = item.value ?: continue
        val newValue = prev.protocolor()
        if (newValue !== prev && newValue != prev) {
            item.value = newValue
            changed = true
        }
    }
    return changed
}

/** Re-colorizes all text-bearing entries inside this [WrappedDataWatcher] in place. */
internal fun WrappedDataWatcher.protocolor(): WrappedDataWatcher {
    protocolorInPlace()
    return this
}

/** Recursively re-colorizes an entity metadata value (`Optional`, `WrappedChatComponent`, or `String`). */
internal fun Any.protocolor(): Any = when (this) {
    is Optional<*> -> {
        val present = orElse(null) ?: return this
        val processed = present.protocolor()
        if (processed !== present) Optional.ofNullable(processed) else this
    }

    is WrappedChatComponent -> {
        // Colorize it as a component, then hand back the raw NMS handle, which is what the packet field holds.
        val component: WrappedChatComponent = this
        val colorized = component.protocolor()
        if (colorized.json != component.json) colorized.handle else handle
    }

    is String -> protocolorPlainText(this)

    else -> this
}

internal fun protocolorPlainText(text: String): String =
    if (text.isBlank()) text
    else MINI.escapeTags(text.replace("\\n", "\n")).toComponent().let(MINI::serialize)
