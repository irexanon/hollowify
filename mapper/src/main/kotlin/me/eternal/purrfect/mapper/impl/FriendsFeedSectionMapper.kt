package me.eternal.purrfect.mapper.impl

import me.eternal.purrfect.mapper.AbstractClassMapper
import me.eternal.purrfect.mapper.ext.findConstString
import me.eternal.purrfect.mapper.ext.getClassName
import me.eternal.purrfect.mapper.ext.isAbstract
import me.eternal.purrfect.mapper.ext.isEnum
import me.eternal.purrfect.mapper.ext.isFinal
import me.eternal.purrfect.mapper.ext.isInterface
import me.eternal.purrfect.mapper.ext.searchNextFieldReference

class FriendsFeedSectionMapper : AbstractClassMapper("FriendsFeedSection") {
    val classReference = classReference("class")
    val feedObservableMethod = string("feedObservableMethod")
    val listWrapperClass = classReference("listWrapperClass")
    val listWrapperField = string("listWrapperField")
    val viewModelClass = classReference("viewModelClass")
    val viewModelInnerField = string("viewModelInnerField")
    val conversationIdField = string("conversationIdField")
    val interactionStateField = string("interactionStateField")
    val feedEntryHolderField = string("feedEntryHolderField")
    val feedEntryField = string("feedEntryField")

    init {
        mapper {
            // 1. Locate FriendsFeedSection (class with (ArrayList, boolean) -> void sorting "stories-chat-list-id" & "groups-chat-list-id")
            for (clazz in classes) {
                val hasBucketMethod = clazz.methods.any { method ->
                    method.returnType == "V" &&
                        method.parameterTypes == listOf("Ljava/util/ArrayList;", "Z") &&
                        method.implementation?.findConstString("stories-chat-list-id") == true &&
                        method.implementation?.findConstString("groups-chat-list-id") == true
                }
                if (!hasBucketMethod) continue

                val obsMethod = clazz.virtualMethods.firstOrNull { method ->
                    method.parameterTypes.isEmpty() &&
                        method.returnType == "Lio/reactivex/rxjava3/core/Observable;"
                } ?: continue

                classReference.set(clazz.getClassName())
                feedObservableMethod.set(obsMethod.name)
                break
            }

            // 2. Locate QQg (Iterable interface with get(I)Object and size()I) and its concrete List-backed wrapper (LLTa)
            val listInterfaceType = classes.firstOrNull { clazz ->
                clazz.isInterface() &&
                    clazz.interfaces.contains("Ljava/lang/Iterable;") &&
                    clazz.methods.any { it.name == "get" && it.parameterTypes == listOf("I") && it.returnType == "Ljava/lang/Object;" } &&
                    clazz.methods.any { it.name == "size" && it.parameterTypes.isEmpty() && it.returnType == "I" }
            }?.type

            if (listInterfaceType != null) {
                for (clazz in classes) {
                    if (clazz.isInterface() || clazz.isAbstract() || !clazz.isFinal()) continue
                    if (!clazz.interfaces.contains(listInterfaceType)) continue
                    val listField = clazz.instanceFields.singleOrNull { it.type == "Ljava/util/List;" } ?: continue
                    val hasListCtor = clazz.directMethods.any {
                        it.name == "<init>" && it.parameterTypes == listOf("Ljava/util/List;")
                    }
                    if (!hasListCtor) continue

                    listWrapperClass.set(clazz.getClassName())
                    listWrapperField.set(listField.name)
                    break
                }
            }

            // 3. Locate FriendFeedItemViewModel and its inner record (Lyz7 -> conversationId, interactionState, FeedEntry)
            for (clazz in classes) {
                val isFeedVm = clazz.methods.firstOrNull { it.name == "toString" }
                    ?.implementation?.findConstString("FriendFeedItemViewModel", contains = true) == true
                if (!isFeedVm) continue

                for (vmField in clazz.instanceFields) {
                    val innerClass = getClass(vmField.type) ?: continue
                    val innerToString = innerClass.methods.firstOrNull { it.name == "toString" }?.implementation ?: continue
                    if (!innerToString.findConstString(", displayInteractionType=")) continue

                    val convRef = innerToString.searchNextFieldReference(", key=") ?: continue
                    val stateRef = innerToString.searchNextFieldReference(", displayInteractionType=") ?: continue
                    if (getClass(stateRef.type)?.isEnum() != true) continue

                    var resolvedHolderField: String? = null
                    var resolvedFeedEntryField: String? = null
                    for (innerField in innerClass.instanceFields) {
                        val holderClass = getClass(innerField.type) ?: continue
                        val feField = holderClass.instanceFields.firstOrNull {
                            it.type == "Lcom/snapchat/client/messaging/FeedEntry;"
                        }
                        if (feField != null) {
                            resolvedHolderField = innerField.name
                            resolvedFeedEntryField = feField.name
                            break
                        }
                    }

                    viewModelClass.set(clazz.getClassName())
                    viewModelInnerField.set(vmField.name)
                    conversationIdField.set(convRef.name)
                    interactionStateField.set(stateRef.name)
                    resolvedHolderField?.let { feedEntryHolderField.set(it) }
                    resolvedFeedEntryField?.let { feedEntryField.set(it) }
                    break
                }

                if (viewModelClass.get() != null) break
            }
        }
    }
}
