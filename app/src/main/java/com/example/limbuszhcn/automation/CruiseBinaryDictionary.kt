package com.example.limbuszhcn.automation

import java.util.Base64

/** Frozen BYBUS3 wire vocabulary and DEFLATE dictionary.
 * Field values are always encoded in full. This dictionary affects compression only;
 * it must never be regenerated from changing application defaults for the same prefix.
 * Dictionary Adler32: 0fb621f8. Word-table order is part of the format.
 */
internal object CruiseBinaryDictionary {
    val words:List<String> = listOf(
        "name", "text", "team_code", "use_team_code", "format", "version", "team",
        "plan", "policy", "remark", "nameParts", "remark_name", "opening_bonus", "do_not_enhance",
        "max_normal_refresh", "max_keyword_refresh", "use_custom_theme_pack_weight", "observe_ego_gift", "_bybus_name_parts", "_bybus_plan", "_bybus_policy",
        "schema", "battleOptions", "daily", "exp", "thread", "expStage", "threadStage",
        "expContinuous", "threadContinuous", "expBatch", "threadBatch", "refill", "refillTarget", "lunacyLimit",
        "modules", "moduleCount", "mirror", "hard", "constraints", "mirrorRuns", "saveRewards",
        "missions", "pass", "mail", "battle", "maxModules", "automaticLunacy", "automaticModules",
        "fillModuleStock", "floorLimit", "endFloor", "weeklyBonus", "strategy", "existingMirror", "boxes",
        "boxCount", "mirrorSupply", "source", "dailyTarget", "maxLunacy", "targetStock", "stageNumber",
        "continuous", "batchCount", "repeatUntilNoReward", "useRemainingStock", "supply", "system", "route",
        "buy", "reserve", "spendLimit", "maxPurchases", "fusion", "maxFusions", "protectUpgraded",
        "protectedGifts", "preferredGifts", "themeWeights", "themeRules", "themeThreshold", "themeRefreshLimit", "floorThemes",
        "shop", "startBuffs", "useAvailableSubstitutes", "skipGiftObservation", "observedGifts", "observationBudget", "convertRemainingPoints",
        "manualStartBuffs", "gift", "level", "enhance", "maxEnhancements", "targetLevel", "sellSpare",
        "maxSales", "refreshLimit", "keywordRefreshLimit", "skillExchange", "skillSinnerCount", "maxExchanges", "heal",
        "enhancements", "onlySelectedEnhancements", "freeRefreshOnly", "firstRoundDefense", "soloDefenseTurns", "requireEvade", "boxLimit",
        "lunacy", "refillLimit", "boxesFirst", "themes", "group", "weight", "team_system",
        "team_number", "shop_strategy", "sinners_be_select", "chosen_sinners", "sinner_order", "system_burn", "system_bleed",
        "system_tremor", "system_rupture", "system_poise", "system_sinking", "system_charge", "system_slash", "system_pierce",
        "system_blunt", "do_not_heal", "do_not_buy", "do_not_fuse", "do_not_sell", "only_aggressive_fuse", "do_not_system_fuse",
        "only_system_fuse", "avoid_skill_3", "prioritize_skill_3", "re_formation_each_floor", "normal_to_hard_floor", "use_starlight", "aggressive_also_enhance",
        "aggressive_save_systems", "defense_first_round", "defense_for_solo", "defense_for_solo_turns", "fixed_team_use", "fixed_team_use_select", "reward_cards",
        "reward_cards_select", "after_level_IV", "after_level_IV_select", "shopping_strategy", "shopping_strategy_select", "opening_items", "opening_items_select",
        "opening_items_system", "second_system", "second_system_select", "second_system_setting", "second_system_action", "observe_ego_gift_selected", "skill_replacement",
        "skill_replacement_select", "skill_replacement_mode", "ignore_shop", "custom_theme_pack_weight", "bybus-cruise", "bybus-themes", "winrate",
        "damage", "Any", "Burn", "Bleed", "Tremor", "Rupture", "Sinking",
        "Poise", "Charge", "Slash", "Pierce", "Blunt", "Events", "Short",
        "Shop", "Battle", "Off", "Spare", "System", "Fixed", "Aggressive",
        "Continue", "Ask", "Claim", "Discard", "normal:1", "normal:2", "normal:3",
        "normal:4", "normal:5", "hard:1", "hard:2", "hard:3", "hard:4", "hard:5",
        "hard:6", "hard:7", "hard:8", "hard:9", "hard:10", "hard:11", "hard:12",
        "hard:13", "hard:14", "hard:15", "floorConstraints", "11", "12", "13",
        "14", "15", "MD6Limit101", "MD6Limit102", "MD6Limit103", "MD6Limit104", "MD6Limit105",
        "MD6Limit111", "MD6Limit112", "MD6Limit113", "MD6Limit114", "MD6Limit115", "MD6Limit121", "MD6Limit122",
        "MD6Limit123", "MD6Limit124", "MD6Limit125", "MD6Limit131", "MD6Limit132", "MD6Limit133", "MD6Limit134",
        "MD6Limit135", "MD6Limit141", "MD6Limit142", "MD6Limit143", "MD6Limit144", "MD6Limit145", "MD7Limit101",
        "MD7Limit111", "MD7Limit121", "MD7Limit131", "MD7Limit141"
    )
    val v3:ByteArray = Base64.getDecoder().decode(
        "CQYHBAesAQcFAwEHAAYABwYJAAcHCSUHFQMBByIDGgc5CQUHNwEHcgIHcQMBB28DAQdwAQclAQcsAQczAwUHGgMBBzYHxAEHIQMB" +
        "BzQDAAcnAwAHMgMABxYJAwdtAwAHbAEHbgEHJgIHGAMBBygDAQc3AQcuAwwHKQIHMQIHHAEHKwEHHwMABy8CBzACBxkDAQceAwAH" +
        "IwEHLQIHIAEHOAMBByoBBxcBBx0BByQDAQcbAwEHNQkYB00IAAdOCAAHVAkOB2EBB2UHvwEHZAMAB2YDAQdiAwYHYwMAB2cDAwdf" +
        "AwYHaQgAB2sBB2gBB2oBB2ADAgdeAQdYCAAHUwkAB0YBB1cBB1AIAAdbAQdIA+gHB0sDAwdaAQdZAwAHUgMAB0kDBgdKB78BB0QH" +
        "sAEHRQe7AQdWAQdHA2QHTwkAB1EDAAdVCAMDZANnA2gHTAIHCAeuAQ=="
    )
}
