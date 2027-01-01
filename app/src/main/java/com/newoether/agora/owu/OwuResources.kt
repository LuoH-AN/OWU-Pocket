package com.newoether.agora.owu

import kotlinx.serialization.json.*

/** Workspace resources always remain owned and validated by OWU. */
enum class OwuResourceKind(val route: String) { TOOLS("tools"), FUNCTIONS("functions"), SKILLS("skills") }

data class OwuResource(val kind: OwuResourceKind, val raw: JsonObject) {
    val id get() = raw.string("id")
    val name get() = raw.string("name").ifBlank { id }
    val description get() = raw.string("description").ifBlank { raw.obj("meta").string("description") }
    val content get() = raw.string("content")
    val active get() = (raw["is_active"] as? JsonPrimitive)?.booleanOrNull ?: true
    fun writable(account: OwuAccount?) = account != null && ((account.role == "admin" && raw["write_access"] != JsonPrimitive(false)) ||
        kind != OwuResourceKind.FUNCTIONS && (raw.flag("write_access") || raw.string("user_id") == account.id))
}

internal fun OwuAccount.canCreate(kind: OwuResourceKind): Boolean = role == "admin" ||
    kind != OwuResourceKind.FUNCTIONS && permissions.obj("workspace").let {
        it.flag(kind.route) || it.flag("${kind.route}_import")
    }

internal suspend fun OwuApi.resources(kind: OwuResourceKind, admin: Boolean): List<OwuResource> {
    val suffix = if (kind == OwuResourceKind.FUNCTIONS && !admin) "" else "list"
    // Tools returns an array; Skills uses pages. Do not truncate a workspace to its first page.
    val rows = linkedMapOf<String, OwuResource>()
    var page = 1
    while (true) {
        val value = json("api/v1/${kind.route}/$suffix" + if (kind == OwuResourceKind.SKILLS) "?page=$page" else "")
        val next = OwuApi.choices(value).map { OwuResource(kind, it.raw) }
        val fresh = next.filter { it.id !in rows }
        fresh.forEach { rows[it.id] = it }
        if (kind != OwuResourceKind.SKILLS || fresh.isEmpty() || value is JsonArray) break
        page++
    }
    return rows.values.toList()
}

internal fun owuResourceId(value: String): String {
    require(value.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid OWU resource identifier" }
    return value
}

internal suspend fun OwuApi.resource(item: OwuResource): OwuResource =
    OwuResource(item.kind, json("api/v1/${item.kind.route}/id/${owuResourceId(item.id)}").jsonObject)

internal fun resourceForm(kind: OwuResourceKind, original: JsonObject?, id: String, name: String, description: String, content: String) = JsonObject(buildMap {
    put("id", id.j()); put("name", name.j()); put("content", content.j())
    put("meta", JsonObject(original?.obj("meta").orEmpty() + ("description" to description.j())))
    original?.get("access_grants")?.let { if (kind != OwuResourceKind.FUNCTIONS) put("access_grants", it) }
    if (kind == OwuResourceKind.SKILLS) put("description", description.j())
})

internal suspend fun OwuApi.saveResource(kind: OwuResourceKind, original: OwuResource?, id: String, name: String, description: String, content: String): OwuResource {
    require(name.isNotBlank() && content.isNotBlank()) { "Name and content are required" }
    if (original == null) require(id.matches(Regex("[a-z_][a-z0-9_]*"))) { "ID must start with a letter or underscore and contain lowercase letters, digits or underscores" }
    val route = original?.let { "id/${owuResourceId(it.id)}/update" } ?: "create"
    val saved = json("api/v1/${kind.route}/$route", resourceForm(kind, original?.raw, original?.id ?: id, name, description, content))
    check(saved is JsonObject && saved.string("id").isNotBlank()) { "OWU did not confirm the saved resource" }
    return OwuResource(kind, saved)
}

internal suspend fun OwuApi.toggleResource(item: OwuResource): OwuResource =
    OwuResource(item.kind, json("api/v1/${item.kind.route}/id/${owuResourceId(item.id)}/toggle", JsonObject(emptyMap())).jsonObject)
internal suspend fun OwuApi.deleteResource(item: OwuResource) {
    val result = json("api/v1/${item.kind.route}/id/${owuResourceId(item.id)}/delete", method = "DELETE")
    check(result == JsonPrimitive(true)) { "OWU did not confirm deletion" }
}
