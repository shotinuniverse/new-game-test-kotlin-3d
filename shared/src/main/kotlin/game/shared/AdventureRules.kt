package game.shared

/**
 * Награды и продвижение заданий. Сервер и одиночный клиент вызывают одни и те же шаги,
 * чтобы смена золота, опыта или условия убийства не расходилась между режимами.
 */
object AdventureRules {
    data class MerchantTalkResult(
        val completed: Boolean,
        val accepted: Boolean,
        val gold: Int,
        val xp: Int,
        val progress: CharacterProgress,
    )

    data class KillResult(
        val progress: CharacterProgress,
        val laboratory: Int,
        val gold: Int,
        val xp: Int,
        val unlockedCabinet: Boolean,
    )

    fun talkToMerchant(adventure: AdventureState, progress: CharacterProgress): MerchantTalkResult {
        val before = adventure.questStep
        val completed = adventure.progress(QuestType.TALK, QuestTarget.MERCHANT)
        return if (completed) {
            MerchantTalkResult(
                completed = true,
                accepted = false,
                gold = FirstQuest.GOLD,
                xp = FirstQuest.XP,
                progress = progress.practice(Skill.ELOQUENCE, CharacterProgress.TASK_XP),
            )
        } else {
            MerchantTalkResult(
                completed = false,
                accepted = adventure.questStep != before,
                gold = 0,
                xp = 0,
                progress = progress,
            )
        }
    }

    fun afterCreepKill(
        adventure: AdventureState,
        progress: CharacterProgress,
        laboratory: Int,
        bandit: Boolean,
        guardian: Boolean,
        skill: Skill,
    ): KillResult {
        if (!bandit) adventure.progress(QuestType.KILL, QuestTarget.CREEP)
        val unlocked = guardian && laboratory in Laboratory.UNSTARTED..Laboratory.BRIEFED
        return KillResult(
            progress = progress.practice(skill, CharacterProgress.COMBAT_XP),
            laboratory = if (unlocked) Laboratory.CABINET_UNLOCKED else laboratory,
            gold = CombatRules.CREEP_GOLD_REWARD,
            xp = CombatRules.CREEP_XP_REWARD,
            unlockedCabinet = unlocked,
        )
    }
}
