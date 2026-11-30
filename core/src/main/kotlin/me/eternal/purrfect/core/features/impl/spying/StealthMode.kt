package me.eternal.purrfect.core.features.impl.spying

import me.eternal.purrfect.common.data.MessagingRuleType
import me.eternal.purrfect.common.data.RuleState
import me.eternal.purrfect.core.event.events.impl.OnSnapInteractionEvent
import me.eternal.purrfect.core.features.MessagingRuleFeature
import me.eternal.purrfect.core.util.hook.HookStage
import me.eternal.purrfect.core.util.hook.hook
import me.eternal.purrfect.core.wrapper.impl.SnapUUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet

class StealthMode : MessagingRuleFeature("StealthMode", MessagingRuleType.STEALTH) {
    private val displayedMessageQueue = CopyOnWriteArraySet<Long>()
    private val snapInteractionQueue = CopyOnWriteArraySet<Long>()
    private val ruleSnapshotCache = ConcurrentHashMap<String, Pair<Long, Set<MessagingRuleType>>>()
    private val ruleIdsCache = ConcurrentHashMap<MessagingRuleType, Pair<Long, Set<String>>>()

    private fun getTargetId(conversationId: String): String {
        return context.database.getDMOtherParticipant(conversationId) ?: conversationId
    }

    private fun getRuleIdsSnapshot(ruleType: MessagingRuleType): Set<String> {
        val now = System.currentTimeMillis()
        ruleIdsCache[ruleType]?.takeIf { now - it.first < 2_000L }?.let { return it.second }
        return context.bridgeClient.getRuleIds(ruleType).toSet().also { ids ->
            ruleIdsCache[ruleType] = now to ids
        }
    }

    private fun getRuleSnapshot(conversationId: String): Set<MessagingRuleType> {
        val targetId = getTargetId(conversationId)
        val now = System.currentTimeMillis()
        ruleSnapshotCache[targetId]?.takeIf { now - it.first < 2_000L }?.let { return it.second }
        return context.bridgeClient.getRules(targetId).toSet().also { rules ->
            ruleSnapshotCache[targetId] = now to rules
        }
    }

    override fun setState(conversationId: String, state: Boolean) {
        ruleSnapshotCache.clear()
        ruleIdsCache.clear()
        super.setState(conversationId, state)
    }

    fun hasAnyConfiguredStealthRules(): Boolean {
        return arrayOf(
            MessagingRuleType.STEALTH,
            MessagingRuleType.CHAT_STEALTH,
            MessagingRuleType.SNAP_STEALTH
        ).any { type ->
            val state = context.config.rules.getRuleState(type) ?: return@any false
            state == RuleState.BLACKLIST || getRuleIdsSnapshot(type).isNotEmpty()
        }
    }

    private fun isRuleActive(
        conversationId: String,
        ruleType: MessagingRuleType
    ): Boolean {
        val ruleState = context.config.rules.getRuleState(ruleType) ?: return false
        val ruleIds = getRuleIdsSnapshot(ruleType)
        val legacyStealthIds = if (ruleType == MessagingRuleType.STEALTH) ruleIds else getRuleIdsSnapshot(MessagingRuleType.STEALTH)
        if (ruleIds.isEmpty() && legacyStealthIds.isEmpty()) {
            return ruleState == RuleState.BLACKLIST
        }
        val targetId = getTargetId(conversationId)
        val enabled = targetId in ruleIds || targetId in legacyStealthIds || ruleType in getRuleSnapshot(conversationId)
        return if (ruleState == RuleState.BLACKLIST) !enabled else enabled
    }

    fun canUseChatStealth(conversationId: String): Boolean {
        return isRuleActive(conversationId, MessagingRuleType.STEALTH) ||
            isRuleActive(conversationId, MessagingRuleType.CHAT_STEALTH)
    }

    fun canUseSnapStealth(conversationId: String): Boolean {
        return isRuleActive(conversationId, MessagingRuleType.STEALTH) ||
            isRuleActive(conversationId, MessagingRuleType.SNAP_STEALTH)
    }

    fun isAnyStealthEnabled(conversationId: String): Boolean {
        return canUseChatStealth(conversationId) || canUseSnapStealth(conversationId)
    }

    fun addDisplayedMessageException(clientMessageId: Long) {
        displayedMessageQueue.add(clientMessageId)
    }

    fun addSnapInteractionException(messageId: Long) {
        snapInteractionQueue.add(messageId)
    }

    override fun init() {
        arrayOf("mediaMessagesDisplayed", "displayedMessages").forEach { methodName: String ->
            context.classCache.conversationManager.hook(methodName, HookStage.BEFORE) { param ->
                if (displayedMessageQueue.removeIf { param.arg<Long>(1) == it }) return@hook
                if (canUseChatStealth(SnapUUID(param.arg(0)).toString())) {
                    param.setResult(null)
                }
            }
        }

        context.event.subscribe(OnSnapInteractionEvent::class) { event ->
            if (snapInteractionQueue.removeIf { event.messageId == it }) return@subscribe
            if (canUseSnapStealth(event.conversationId.toString())) {
                event.canceled = true
            }
        }
    }
}
