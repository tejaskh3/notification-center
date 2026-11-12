package com.distractionmanager.manager.capture

import com.distractionmanager.domain.capture.CapturePolicyInput
import com.distractionmanager.domain.capture.PhoneNumberTrayRule
import com.distractionmanager.domain.capture.VerifiedChatEvidence
import com.distractionmanager.domain.capture.matchVerifiedChatRules
import com.distractionmanager.domain.capture.verifiedGroupKey
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.rules.AppSource
import com.distractionmanager.manager.storage.GroupRuleStore
import com.distractionmanager.manager.storage.VipRuleStore

/** Apply saved settings only to evidence from a fixture-validated source adapter. */
internal class SavedChatRuleResolver(
    private val appRules: AppRuleStore,
    private val vipRules: VipRuleStore,
    private val groupRules: GroupRuleStore,
) {
    suspend fun resolve(
        input: CapturePolicyInput,
        evidence: VerifiedChatEvidence,
        supportedPhoneTray: PhoneNumberTrayRule? = null,
    ): CapturePolicyInput {
        val source = AppSource(evidence.source.packageName, Math.toIntExact(evidence.source.profileId))
        val people = vipRules.rules(source.packageName, source.profileId).map { it.captureRule() }
        val group = evidence.verifiedGroupKey()?.let { groupRules.ruleFor(it)?.captureRule() }
        val phoneTray =
            supportedPhoneTray?.takeIf {
                it.source == evidence.source && appRules.get(source).phoneNumberSendersEnabled
            }
        val matches = matchVerifiedChatRules(evidence, people, listOfNotNull(group), phoneTray)
        return input.copy(
            allow = input.allow ?: matches.allow,
            verifiedChat = matches.chat,
            strangersRuleId = matches.strangersRuleId,
        )
    }
}
