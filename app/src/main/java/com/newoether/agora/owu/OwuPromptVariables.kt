package com.newoether.agora.owu

import kotlinx.serialization.json.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val owuPromptBuiltins = listOf("CURRENT_DATE", "CURRENT_TIME", "CURRENT_DATETIME", "CURRENT_WEEKDAY", "CURRENT_TIMEZONE",
    "USER_NAME", "USER_EMAIL", "USER_ROLE", "USER_BIO", "USER_GENDER", "USER_BIRTH_DATE", "USER_AGE", "USER_LOCATION", "USER_GROUPS", "USER_LANGUAGE")
internal val owuVariablePattern = Regex("""\{\{([^}]+)\}\}""")
internal fun owuPromptInputs(content: String) = owuVariablePattern.findAll(content).map { it.groupValues[1].trim() }
    .filter { it !in owuPromptBuiltins && it !in com.newoether.agora.data.PredefinedVariables.ALL && it != "prompt" }.distinct().toList()

internal fun renderOwuPrompt(content: String, account: OwuAccount?, values: JsonObject): String {
    val zone = runCatching { ZoneId.of(account?.timezone ?: "UTC") }.getOrDefault(ZoneId.of("UTC"))
    val now = ZonedDateTime.now(zone)
    val profile = account?.profile ?: JsonObject(emptyMap())
    val birth = profile.string("date_of_birth")
    val builtins = mapOf("CURRENT_DATE" to now.toLocalDate().toString(), "CURRENT_TIME" to now.format(DateTimeFormatter.ofPattern("HH:mm:ss")),
        "CURRENT_DATETIME" to now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")), "CURRENT_WEEKDAY" to now.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()),
        "CURRENT_TIMEZONE" to zone.id, "USER_NAME" to account?.name.orEmpty(), "USER_EMAIL" to account?.email.orEmpty(), "USER_ROLE" to account?.role.orEmpty(),
        "USER_BIO" to account?.bio.orEmpty(), "USER_GENDER" to profile.string("gender"), "USER_BIRTH_DATE" to birth,
        "USER_AGE" to runCatching { Period.between(LocalDate.parse(birth), now.toLocalDate()).years.toString() }.getOrDefault(""),
        "USER_LOCATION" to profile.obj("info").string("location"), "USER_GROUPS" to profile.array("groups").mapNotNull { (it as? JsonObject)?.string("name") }.joinToString(", "),
        "USER_LANGUAGE" to Locale.getDefault().toLanguageTag())
    return owuVariablePattern.replace(content) { match ->
        val key = match.groupValues[1].trim()
        builtins[key] ?: (values[key] as? JsonPrimitive)?.content ?: match.value
    }
}
