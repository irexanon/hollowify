package me.eternal.purrfect.core.event

import me.eternal.purrfect.core.ModContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass

abstract class Event {
    lateinit var context: ModContext
    var canceled = false
}

interface IListener<T> {
    fun handle(event: T)
}

class EventBus(
    val context: ModContext
) {
    private val subscribers = ConcurrentHashMap<KClass<out Event>, MutableMap<Int, IListener<out Event>>>()
    private val subscriberSnapshots = ConcurrentHashMap<KClass<out Event>, Array<IListener<out Event>>>()

    private fun rebuildSnapshot(event: KClass<out Event>) {
        val map = subscribers[event]
        if (map.isNullOrEmpty()) {
            subscriberSnapshots.remove(event)
            return
        }
        val sorted = map.toSortedMap().values.toTypedArray()
        subscriberSnapshots[event] = sorted
    }

    fun <T : Event> subscribe(event: KClass<T>, listener: IListener<T>, priority: Int? = null) {
        synchronized(subscribers) {
            val map = subscribers.getOrPut(event) { sortedMapOf() }
            val lastSubscriber = map.keys.lastOrNull() ?: 0
            map[priority ?: (lastSubscriber + 1)] = listener
            rebuildSnapshot(event)
        }
    }

    fun <T : Event> subscribe(event: KClass<T>, priority: Int? = null, listener: (T) -> Unit) =
        subscribe(event, { true }, priority, listener)

    fun <T : Event> subscribe(
        event: KClass<T>,
        filter: (T) -> Boolean,
        priority: Int? = null,
        listener: (T) -> Unit
    ): () -> Unit {
        val obj = object : IListener<T> {
            override fun handle(event: T) {
                if (!filter(event)) return
                runCatching {
                    listener(event)
                }.onFailure {
                    context.log.error("Error while handling event ${event::class.simpleName}", it)
                }
            }
        }
        subscribe(event, obj, priority)
        return { unsubscribe(event, obj) }
    }

    fun <T : Event> unsubscribe(event: KClass<T>, listener: IListener<T>) {
        synchronized(subscribers) {
            subscribers[event]?.values?.remove(listener)
            rebuildSnapshot(event)
        }
    }

    fun hasSubscribers(event: KClass<out Event>): Boolean = subscriberSnapshots.containsKey(event)

    fun <T : Event> post(event: T, afterBlock: T.() -> Unit = {}): T? {
        val listeners = subscriberSnapshots[event::class] ?: return null
        event.context = context
        for (listener in listeners) {
            @Suppress("UNCHECKED_CAST")
            runCatching {
                (listener as IListener<T>).handle(event)
            }.onFailure { t ->
                context.log.error("Error while handling event ${event::class.simpleName} by ${listener::class.simpleName}", t)
            }
        }
        afterBlock(event)
        return event
    }

    fun clear() {
        synchronized(subscribers) {
            subscribers.clear()
            subscriberSnapshots.clear()
        }
    }
}
