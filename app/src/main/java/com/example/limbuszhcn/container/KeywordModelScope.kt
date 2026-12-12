package com.example.limbuszhcn.container

/** Whole-field scope only. A summary is a coin description leaf, never a
 * skill root, skill level, label, or another summary with the same text. */
internal object KeywordModelScope {
    const val MAX_FRESH_BYTES = 2048
    private val coinLeaf = Regex("@skill:[0-9]{5,12}/level:[0-9]{1,18}/coin:[0-9]{1,3}/text:[0-9]{1,3}")
    private val passive = Regex("@passive:[0-9]{1,18}")
    private val passiveTable = Regex("(?:Passives?|Passive_Ego)(?:[-_][A-Za-z0-9_-]+)?\\.json")
    fun isPassiveTable(file: String): Boolean = passiveTable.matches(file)
    private val gift = Regex("@ego-gift:[0-9]{1,18}(?:/ability:[0-9]{1,18})?")

    fun isSkillCoinSummary(scope: String?, field: String): Boolean =
        field == "summary" && scope != null && coinLeaf.matches(scope)

    fun isPairedStatusField(scope: String?, field: String): Boolean =
        scope != null && (field == "desc" && (scope.startsWith("@skill:") || passive.matches(scope)) ||
            field == "summary" && (passive.matches(scope) || isSkillCoinSummary(scope, field)) ||
            isGiftStatus(scope, field))

    /** Only the table that owns a field can witness its live keyword markup.
     * Both passive and coin records have a summary, even for identical text. */
    fun ownsStatusField(row: TranslationIndexRecord): Boolean {
        val scope = row.stableId ?: return false
        if (!isPairedStatusField(scope, row.field)) return false
        val table = sourceTableName(row.path)
        return when {
            scope.startsWith("@passive:") -> isPassiveTable(table)
            scope.startsWith("@skill:") -> table == "Skills.json" || table.startsWith("Skills_")
            scope.startsWith("@ego-gift:") -> table == "EGOgift.json" ||
                table.startsWith("EGOgift_") || table.startsWith("EGOgift-")
            else -> false
        }
    }

    fun isGiftStatus(scope: String?, field: String): Boolean =
        scope != null && (field == "desc" || field == "simpleDesc") && gift.matches(scope)
}
