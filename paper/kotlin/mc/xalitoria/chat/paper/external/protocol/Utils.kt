package mc.xalitoria.chat.paper.external.protocol

import com.comphenix.protocol.reflect.StructureModifier
import com.comphenix.protocol.wrappers.WrappedChatComponent
import com.comphenix.protocol.wrappers.WrappedDataWatcher
import com.xalitoria.util.message.*
import java.util.Optional

internal fun WrappedChatComponent.protocolor(): WrappedChatComponent {
    val rawJson = json
    if (rawJson.isNullOrBlank()) return this
    return GCOMP.deserialize(rawJson)
        .protocolor()
        .let(GCOMP::serialize)
        .let(WrappedChatComponent::fromJson)
}

internal fun StructureModifier<WrappedChatComponent>.protocolor(index: Int = 0) {
    if (size() <= index) return
    readSafely(index)?.let { write(index, it.protocolor()) }
}

internal fun WrappedDataWatcher.protocolor(): WrappedDataWatcher {
    for (item in watchableObjects) {
        item ?: continue
        val newValue = item.value?.protocolor()
        if (newValue != item.value) item.value = newValue
    }
    return this
}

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

    is String ->
        if (isBlank()) this
        else replace("\\n", "\n").toComponent().let(MINI::serialize)

    else -> this
}
