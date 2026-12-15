package ds.cooltool.engine

import ds.cooltool.metrics.*

/**
 * Derived custom sensors: each runs its recipe on its built-in source's reading as text
 * ([derivedInput]) whenever that reading changes. A source without a value passes its state on;
 * a source that is switched off leaves the derived sensor unavailable. Recipes compile once each.
 */
internal class DerivedReadings {
    private val compiled = mutableMapOf<CustomRecipe, Result<CompiledRecipe>>()
    private val last = mutableMapOf<PanelMetric, Pair<Pair<CustomReadIdentity, MetricSample>, MetricSample>>()

    fun update(style: PanelAppearance, readings: Map<PanelMetric, MetricSample>): Map<PanelMetric, MetricSample> {
        val derived = style.registry.customSensors.filter { it.derivedSource != null }
        if (derived.isEmpty()) {
            compiled.clear(); last.clear()
            return readings
        }
        val result = readings.toMutableMap()
        val ids = derived.map { it.id }.toSet()
        last.keys.retainAll(ids)
        compiled.keys.retainAll(derived.mapNotNull { it.recipe }.toSet())
        derived.forEach { sensor ->
            val source = sensor.derivedSource!!
            val sample = when {
                source in style.disabledMetrics -> MetricSample.unavailable(ProblemKind.SourceSensorOff(), Brief.Disabled)
                else -> {
                    val input = readings[source] ?: return@forEach
                    val key = sensor.readIdentity() to input
                    last[sensor.id]?.takeIf { it.first == key }?.second ?: derive(sensor, input).also {
                        last[sensor.id] = key to it
                    }
                }
            }
            result[sensor.id] = sample.copy(customDefinition = sensor.readIdentity())
        }
        return result
    }

    private fun derive(sensor: CustomSensor, input: MetricSample): MetricSample {
        val recipe = sensor.recipe!!
        val text = input.derivedInput() ?: return MetricSample(input.state, reason = input.reason, problem = input.problem,
            sampledAtMillis = input.sampledAtMillis, brief = input.brief, missingAccess = input.missingAccess)
        val program = compiled.getOrPut(recipe) { runCatching { CompiledRecipe(recipe) } }.getOrElse {
            return MetricSample.unavailable(it.problem, Brief.Invalid)
        }
        val evaluated = try {
            when (val value = program.evaluate(text.toByteArray(Charsets.UTF_8), DerivedInputLimit).value) {
                is MetricValue.Number -> MetricSample.number(value.value, input.sampledAtMillis ?: 0)
                is MetricValue.Label -> MetricSample.label(value.text, input.sampledAtMillis ?: 0)
                else -> MetricSample.unavailable(ProblemKind.UnsupportedResult(), Brief.Unsupported)
            }
        } catch (failure: RecipeFailure) {
            MetricSample.unavailable(failure.problem, failure.brief)
        } catch (failure: IllegalArgumentException) {
            MetricSample.unavailable(failure.problem, Brief.BadText)
        }
        // A late source makes a late derived reading.
        return if (input.state == SampleState.Stale && evaluated.state == SampleState.Ready)
            evaluated.copy(state = SampleState.Stale, reason = input.reason) else evaluated
    }
}
