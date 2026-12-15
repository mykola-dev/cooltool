package ds.cooltool.metrics

/**
 * The generated name of an unnamed custom sensor ("Custom sensor N"). It is stored in English, so it
 * stays recognizable in every language; screens and the panel show it in the app's language.
 */
object DefaultCustomTitle {
    private val pattern = Regex("""Custom sensor ([1-9]\d{0,8})""")

    /** N of a generated name, or null for a name the user gave. */
    fun number(title: String): Int? = pattern.matchEntire(title)?.groupValues?.get(1)?.toInt()
    fun of(number: Int) = "Custom sensor $number"

    /** The first generated name none of [taken] uses. */
    fun next(taken: Collection<String>): String = generateSequence(1) { it + 1 }.map(::of).first { it !in taken }
}

/** Profile metadata, versioned recipe and its source binding (exported too; imports keep it switched off). */
data class CustomSensor(
    val id: PanelMetric = PanelMetric.newCustom(),
    val title: String,
    val shortLabel: String,
    val unit: MetricUnit,
    val recipe: CustomRecipe? = null,
    val binding: CustomBinding? = null,
    /** The [CustomPreset.key] this sensor was created from; it can be reset to that preset. */
    val preset: String? = null,
) {
    init {
        require(id.isCustom)
        require(preset == null || preset.length in 1..64 && preset.all { it.isLetterOrDigit() || it == '-' })
        require(title.isNotBlank() && title.length <= 80 && title.none { it.isISOControl() })
        require(shortLabel.isNotBlank() && shortLabel.length in 1..2 &&
            shortLabel.none { it.isWhitespace() || it.isISOControl() })
        require(unit != MetricUnit.Clock && unit != MetricUnit.Satellites)
        require(recipe != null || binding == null)
        require(binding == null || binding.kind == recipe?.sourceKind)
        require(recipe == null || (unit == MetricUnit.Text) == (recipe.valueKind == CustomValueKind.Text))
    }

    fun descriptor() = MetricDescriptor(
        id, title, shortLabel, unit, when {
            recipe == null -> "Custom source not configured"
            recipe.source != null -> "Custom RE2/J extraction from ${MetricCatalog[recipe.source].title}"
            else -> "Custom RE2/J extraction"
        },
        "User-declared source/units; no calibration or inferred sign", when {
            homeAssistant || http -> 60_000
            else -> 5_000
        },
        when {
            homeAssistant -> 1_000
            http -> 10_000
            recipe?.sourceKind == CustomSourceKind.Document -> 5_000
            recipe?.sourceKind == CustomSourceKind.Derived -> 250
            recipe != null -> 1_000
            else -> 250
        },
        independent = http || homeAssistant,
        runsPrograms = recipe?.sourceKind == CustomSourceKind.Process,
    )

    private val http get() = recipe?.sourceKind == CustomSourceKind.Http
    private val homeAssistant get() = recipe?.sourceKind == CustomSourceKind.HomeAssistant

    /** The built-in sensor a derived sensor reads; null for every other kind. */
    val derivedSource: PanelMetric? get() = recipe?.source

    /** What the panel shows in place of the value when a read fails; every source kind has it. */
    val errorText: String? get() = recipe?.errorText

    /** Display-only edits do not read a source or invalidate an acquired numeric value. */
    fun readIdentity() = CustomReadIdentity(id, unit, recipe?.copy(instructions = "", decimals = 0, errorText = DefaultErrorText), binding)
}

data class CustomReadIdentity(
    val id: PanelMetric, val unit: MetricUnit, val recipe: CustomRecipe?, val binding: CustomBinding?,
)

/** Profile-local snapshot; indexed lookup and no product-level sensor count limit. */
class SensorRegistry(customSensors: List<CustomSensor> = emptyList()) {
    val customSensors: List<CustomSensor> = customSensors.toList()
    private val customById = this.customSensors.associateBy { it.id }
    fun customSensor(metric: PanelMetric): CustomSensor? = customById[metric]
    private val descriptors = (MetricCatalog.descriptors + this.customSensors.map { it.descriptor() })
        .associateBy { it.metric }
    val ids: List<PanelMetric> = descriptors.keys.toList()
    // Normalize recipes once per registry used for sampling, outside the frame loop.
    private val readingKeys by lazy { this.customSensors.associate { it.id to it.readIdentity() } }

    fun readIdentity(metric: PanelMetric): CustomReadIdentity? =
        if (metric.isCustom) readingKeys[metric] else null

    init {
        require(customById.size == this.customSensors.size) {
            "Duplicate custom sensor ID."
        }
    }

    /** The text a custom sensor shows in place of a failed reading; null for a built-in sensor. */
    fun errorText(metric: PanelMetric): String? = customSensor(metric)?.errorText

    operator fun contains(metric: PanelMetric) = metric in descriptors
    operator fun get(metric: PanelMetric): MetricDescriptor =
        requireNotNull(descriptors[metric]) { "Sensor is not registered in this profile." }

    override fun equals(other: Any?) = this === other || other is SensorRegistry && customSensors == other.customSensors
    override fun hashCode() = customSensors.hashCode()

    companion object {
        val BuiltIn = SensorRegistry()
    }
}
