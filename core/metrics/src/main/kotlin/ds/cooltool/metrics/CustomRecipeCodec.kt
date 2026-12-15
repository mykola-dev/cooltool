package ds.cooltool.metrics

import kotlinx.serialization.json.*

/** Shared by profile storage and the app-private bounded worker protocol. Flags are RE2 inline flags in the pattern. */
object CustomRecipeCodec {
    fun encode(value: CustomRecipe): JsonObject = buildJsonObject {
        put("version", value.version); put("engine", value.engine)
        put("sourceKind", value.sourceKind.name); put("instructions", value.instructions)
        put("pattern", value.pattern)
        value.replacement?.let { put("replacement", it) }
        put("valueKind", value.valueKind.name); put("formula", value.formula)
        put("suffix", value.suffix); put("decimals", value.decimals)
        if (value.errorText != DefaultErrorText) put("errorText", value.errorText)
        value.source?.let { put("source", it.storageKey) }
        value.onText?.let { put("onText", it) }
        value.offText?.let { put("offText", it) }
        if (value.steps.isNotEmpty()) putJsonArray("steps") {
            value.steps.forEach { step -> add(buildJsonObject { put("pattern", step.pattern); put("with", step.with) }) }
        }
    }

    fun decode(value: JsonObject): CustomRecipe {
        require(value.keys.all { it in setOf("version", "engine", "sourceKind", "instructions", "pattern",
            "replacement", "valueKind", "formula", "suffix", "decimals", "steps", "errorText", "source", "onText", "offText") })
        fun text(key: String) = value.getValue(key).jsonPrimitive.also { require(it.isString) }.content
        fun int(key: String) = value.getValue(key).jsonPrimitive.also { require(!it.isString) }.int
        return CustomRecipe(CustomSourceKind.valueOf(text("sourceKind")), text("instructions"), text("pattern"),
            if ("replacement" in value) text("replacement") else null, CustomValueKind.valueOf(text("valueKind")), text("formula"), text("suffix"),
            int("decimals"), int("version"), text("engine"),
            value["steps"]?.jsonArray?.map { element ->
                val step = element.jsonObject
                require(step.keys == setOf("pattern", "with"))
                fun field(key: String) = step.getValue(key).jsonPrimitive.also { require(it.isString) }.content
                RecipeStep(field("pattern"), field("with"))
            }.orEmpty(), if ("errorText" in value) text("errorText") else DefaultErrorText,
            if ("source" in value) PanelMetric.fromStorageKey(text("source")) else null,
            if ("onText" in value) text("onText") else null, if ("offText" in value) text("offText") else null)
    }
}
