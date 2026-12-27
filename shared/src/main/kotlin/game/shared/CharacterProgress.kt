package game.shared

enum class Attribute(val title: String, val description: String) {
    STRENGTH("Сила", "Ближний бой, стойка и тяжёлое снаряжение."),
    DEXTERITY("Ловкость", "Точность, огнестрельное оружие, уклонение и скрытность."),
    INTELLECT("Интеллект", "Устройства, ремесло, природные знания и уход за животными."),
    ARCANE_KNOWLEDGE("Тайные знания", "Вещества, трактаты и неоалхимические препараты."),
    ENLIGHTENMENT("Просветление", "Скрытые стороны мира, встречи и сюжетные решения."),
    CHARISMA("Харизма", "Общение, убеждение и условия сделок."),
}

enum class SkillStage(val title: String, val primary: Int, val secondary: Int, val cap: Int) {
    TRIAL("Проба", 1, 1, 25),
    TRAINED("Выучка", 3, 2, 50),
    ADEPT("Искус", 6, 3, 75),
    MASTERY("Совершенство", 9, 4, 100);

    companion object {
        fun forLevel(level: Int) = entries.first { level <= it.cap }
    }
}

enum class Skill(
    val primary: Attribute,
    val title: String,
    private val trial: String,
    private val trained: String,
    private val adept: String,
    private val mastery: String,
    val secondary: Attribute? = null,
) {
    ONE_HANDED(Attribute.STRENGTH, "Одноручное оружие",
        "Пока что мои успехи в фехтовании удобнее всего исчислять в шрамах. Надобно освоить защиту.",
        "Сталь держит удар куда лучше моих костей. Однако запястье по-прежнему недовольно.",
        "После удачного парирования неприятель удивительно открыт. Покуда я об этом размышляю, он успевает закрыться.",
        "На всякий выпад у меня теперь имеется ответ. Осталось научиться отвечать так, чтобы вопросов более не возникало."),
    TWO_HANDED(Attribute.STRENGTH, "Двуручное оружие",
        "Основные удары и защита.", "Размашистый удар по нескольким целям.",
        "Тяжёлый натиск нарушает стойку.", "Уверенный замах устойчив к лёгким попаданиям."),
    PISTOLS(Attribute.DEXTERITY, "Пистолеты",
        "Выстрел и обычная перезарядка.", "Быстрее достать оружие и подготовить выстрел.",
        "Меньше замедление при перезарядке на ходу.", "Быстрее восстановить прицел после движения."),
    LONG_GUNS(Attribute.DEXTERITY, "Длинноствольное оружие",
        "Выстрел, перезарядка и удар прикладом.", "Устойчивое прицеливание с упора.",
        "Защита и выпад с установленным штыком.", "Устойчивость прицела и быстрая подготовка выстрела.", Attribute.STRENGTH),
    STEALTH(Attribute.DEXTERITY, "Скрытность",
        "Движение в присяде. Шум и заметность зависят от окружения.", "Тихий шаг при осторожном движении.",
        "Быстрее движение в присяде.", "Легче оторваться от погони при смене укрытия."),
    LOCKPICKING(Attribute.DEXTERITY, "Взлом замков",
        "Простые замки. Отмычка может сломаться.", "Замки среднего качества и меньше риск слома.",
        "Сложные замки и распознавание ловушек.", "Особо сложные замки и опасные механизмы."),
    HARDINESS(Attribute.STRENGTH, "Закалка",
        "Переносимость ранений, болезней и препаратов.", "Легче переносить болезни и истощение.",
        "Слабее отдельные побочные эффекты.", "Тяжёлые состояния ухудшаются медленнее."),
    ELOQUENCE(Attribute.CHARISMA, "Красноречие",
        "Простые доводы и знакомства.", "Дополнительные доводы и расположение собеседника.",
        "Сложные переговоры и выбор тона.", "Особые способы убеждения в сюжетных разговорах."),
    TRADE(Attribute.CHARISMA, "Торговля",
        "Обычная купля и продажа.", "Торг у подходящих торговцев.",
        "Редкие сделки и обмен на услуги.", "Крупные контракты и особые условия."),
    BREWING(Attribute.ARCANE_KNOWLEDGE, "Зельеварение",
        "Простые настойки и лечебные составы.", "Сложнее рецепты и предсказуемее качество.",
        "Редкие ингредиенты и мягче побочные эффекты.", "Сложные рецепты и настройка свойств."),
    LIGHT_ARMOR(Attribute.DEXTERITY, "Лёгкая броня",
        "Ношение лёгкой защиты.", "Меньше помех движению и скрытности.",
        "Быстрее восстановление стойки после уклонения.", "Меньше расход выносливости на манёвры."),
    MEDIUM_ARMOR(Attribute.STRENGTH, "Средняя броня",
        "Ношение плотной защиты.", "Меньше расход выносливости при движении.",
        "Устойчивее стойка после удара.", "Надёжнее защитные действия под давлением."),
    ALCHEMICAL_PROTECTION(Attribute.ARCANE_KNOWLEDGE, "Неоалхимическая защита",
        "Простые обработанные вещи.", "Защита от определённого дыма или испарений.",
        "Сложные пропитки и знание их ограничений.", "Редкие изделия и более эффективный уход."),
    RIDING(Attribute.INTELLECT, "Верховая езда",
        "Управление спокойной лошадью.", "Уверенные повороты на скорости и базовый уход.",
        "Сложные манёвры, пугливые лошади и подбор амуниции.", "Тонкое управление и доверие сложной лошади."),
    BOMBS(Attribute.INTELLECT, "Бомбы",
        "Простые готовые устройства.", "Точнее бросок и новые виды устройств.",
        "Дымовые и отвлекающие устройства.", "Тонкая настройка и редкие конструкции."),
    GATHERING(Attribute.INTELLECT, "Сбор ресурсов",
        "Распространённые травы и материалы.", "Редкие растения и аккуратное извлечение трофеев.",
        "Опасные двойники и особые находки при достаточных Тайных знаниях.", "Редчайшие материалы с сохранением свойств."),
    ENGINEERING(Attribute.INTELLECT, "Инженерное дело",
        "Базовый ремонт и уход за снаряжением.", "Качественный ремонт и простые улучшения.",
        "Сложные модификации и восстановление повреждённых вещей.", "Индивидуальные улучшения и редкие устройства.");

    fun description(progress: CharacterProgress): String {
        if (this == ONE_HANDED && progress.skillLevel(this) == 100) {
            return "Клинок стал продолжением моей руки. Боюсь, дурные намерения теперь исполняются прежде, чем просыпается совесть."
        }
        return description(progress.skillStage(this))
    }

    fun description(stage: SkillStage) = when (stage) {
        SkillStage.TRIAL -> trial
        SkillStage.TRAINED -> trained
        SkillStage.ADEPT -> adept
        SkillStage.MASTERY -> mastery
    }

    fun relatedTo(attribute: Attribute) =
        primary == attribute || secondary == attribute || (this == GATHERING && attribute == Attribute.ARCANE_KNOWLEDGE)
}

data class SkillProgress(val level: Int, val partialXp: Int, val reserve: Int)

/** Неизменяемое состояние: сервер сохраняет результат действия до замены состояния игрока. */
@ConsistentCopyVisibility
data class CharacterProgress private constructor(
    private val attributes: List<Int>,
    private val experience: List<Int>,
    private val reserve: List<Int>,
    val readBooks: Int,
    val conscience: Int,
    val righteousness: Int,
) {
    internal fun isValidSnapshot(): Boolean =
        validValues(attributes, Attribute.entries.size, 1..MAX_ATTRIBUTE) &&
            validValues(experience, Skill.entries.size, 0..100 * XP_PER_SKILL_LEVEL) &&
            validValues(reserve, Skill.entries.size, 0..MAX_RESERVE)

    private fun validValues(values: List<*>?, size: Int, bounds: IntRange): Boolean =
        values?.size == size && values.all { it is Int && it in bounds }

    fun attribute(attribute: Attribute) = attributes[attribute.ordinal]
    fun skillLevel(skill: Skill) = experience[skill.ordinal] / XP_PER_SKILL_LEVEL
    fun partialExperience(skill: Skill) = experience[skill.ordinal] % XP_PER_SKILL_LEVEL
    fun bufferedExperience(skill: Skill) = reserve[skill.ordinal]
    fun skillStage(skill: Skill): SkillStage {
        val level = skillLevel(skill)
        // Sword techniques unlock at the cap itself, even before raising strength.
        if (skill != Skill.ONE_HANDED) return SkillStage.forLevel(level)
        return when {
            level >= 75 -> SkillStage.MASTERY
            level >= 50 -> SkillStage.ADEPT
            level >= 25 -> SkillStage.TRAINED
            else -> SkillStage.TRIAL
        }
    }
    fun skillCap(skill: Skill) = SkillStage.entries.last { stage ->
        attribute(skill.primary) >= stage.primary &&
            (skill.secondary?.let { attribute(it) >= stage.secondary } ?: true)
    }.cap

    fun nextRequirement(skill: Skill) = SkillStage.entries.firstOrNull { it.cap > skillCap(skill) }
    fun attributePoints(level: Int) = (level - attributes.sumOf { it - 1 }).coerceAtLeast(0)
    fun raise(attribute: Attribute, level: Int, target: Int): CharacterProgress? {
        if (target == attribute(attribute)) return this
        if (attributePoints(level) == 0 || target != attribute(attribute) + 1 || target > MAX_ATTRIBUTE) return null
        return CharacterProgress(attributes.replacing(attribute.ordinal, target), experience, reserve,
            readBooks, conscience, righteousness)
    }

    fun practice(skill: Skill, xp: Int): CharacterProgress {
        if (xp <= 0) return this
        val index = skill.ordinal
        val cap = skillCap(skill)
        val limit = cap * XP_PER_SKILL_LEVEL
        val total = experience[index] + reserve[index] + xp.toLong()
        val advanced = minOf(total, limit.toLong()).toInt()
        val saved = if (cap < 100) (total - advanced).coerceAtMost(MAX_RESERVE.toLong()).toInt() else 0
        if (advanced == experience[index] && saved == reserve[index]) return this
        return CharacterProgress(attributes, experience.replacing(index, advanced), reserve.replacing(index, saved),
            readBooks, conscience, righteousness)
    }

    fun read(book: SkillBook): CharacterProgress? {
        val bit = 1 shl book.ordinal
        if (readBooks and bit != 0) return null
        val trained = practice(book.skill, BOOK_XP)
        return CharacterProgress(attributes, trained.experience, trained.reserve, readBooks or bit, conscience, righteousness)
    }

    fun meleeDamageBonus() = (attribute(Attribute.STRENGTH) - 1) * 2 + skillLevel(Skill.ONE_HANDED) / 4
    fun detectionRange(base: Float) =
        base * (1f - 0.012f * (attribute(Attribute.DEXTERITY) - 1) - 0.002f * skillLevel(Skill.STEALTH))

    fun encode(includeRighteousness: Boolean = false): String = listOf(
        attributes.joinToString(","), experience.joinToString(","), reserve.joinToString(","),
        readBooks.toString(), conscience.toString(),
    ).joinToString(":") + if (includeRighteousness) ":$righteousness" else ""

    companion object {
        const val MAX_ATTRIBUTE = 12
        const val COMBAT_XP = 12
        const val TASK_XP = 16
        private const val XP_PER_SKILL_LEVEL = 4
        private const val MAX_RESERVE = 16
        private const val BOOK_XP = 40

        fun restore(attributes: List<Int>, skills: List<SkillProgress>, readBooks: Int,
                    conscience: Int, righteousness: Int): CharacterProgress {
            require(attributes.size == Attribute.entries.size && attributes.all { it in 1..MAX_ATTRIBUTE })
            require(skills.size == Skill.entries.size && skills.all {
                it.level in 0..100 && it.partialXp in 0 until XP_PER_SKILL_LEVEL && it.reserve in 0..MAX_RESERVE
            })
            return CharacterProgress(attributes.toList(), skills.map {
                it.level * XP_PER_SKILL_LEVEL + if (it.level == 100) 0 else it.partialXp
            }, skills.map { it.reserve }, readBooks, conscience, righteousness)
        }

        val START = CharacterProgress(List(Attribute.entries.size) { 1 }, List(Skill.entries.size) { 0 },
            List(Skill.entries.size) { 0 }, 0, 0, 0)

        fun decode(code: String): CharacterProgress {
            if (code == "-") return START
            val parts = code.split(':')
            require(parts.size in 5..6) { "Bad character progress" }
            fun values(index: Int, size: Int, range: IntRange): List<Int> =
                parts[index].split(',').map(String::toInt).also {
                    require(it.size == size && it.all { value -> value in range }) { "Bad character progress values" }
                }
            return CharacterProgress(
                values(0, Attribute.entries.size, 1..MAX_ATTRIBUTE),
                values(1, Skill.entries.size, 0..100 * XP_PER_SKILL_LEVEL),
                values(2, Skill.entries.size, 0..MAX_RESERVE),
                parts[3].toInt(), parts[4].toInt(), parts.getOrNull(5)?.toInt() ?: 0,
            )
        }
    }
}

private fun List<Int>.replacing(index: Int, value: Int) = toMutableList().also { it[index] = value }

enum class SkillBook(val itemType: String, val skill: Skill) {
    LOCKS("book_locks", Skill.LOCKPICKING),
    HORSES("book_horses", Skill.RIDING),
    INFUSIONS("book_infusions", Skill.BREWING);

    companion object {
        fun forItem(type: String) = entries.firstOrNull { it.itemType == type }
    }
}
