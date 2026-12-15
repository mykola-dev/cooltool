package ds.cooltool.custom

import ds.cooltool.engine.AppearanceEditor
import ds.cooltool.engine.SamplingEditor
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.withCustomSensorAdded
import ds.cooltool.metrics.withCustomSensorDuplicated
import ds.cooltool.metrics.withoutCustomSensor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Custom sensors are added and removed through the same live editors as every other sensor
 * setting, so they share one revision lineage and never trip the external-change conflict check.
 */
internal object CustomSensorActions {
    /** Adds an unbound sensor (it reads nothing until a source is chosen); returns its ID. */
    fun create(appearance: AppearanceEditor): PanelMetric? {
        appearance.begin()
        val draft = appearance.state.value.draft ?: return null
        val taken = draft.registry.customSensors.map { it.title }.toSet()
        val title = CustomFields.defaultTitle(taken)
        val sensor = CustomFields.blank(title)
        appearance.change(draft.withCustomSensorAdded(sensor))
        return sensor.id.takeIf { appearance.state.value.draft?.registry?.contains(it) == true }
    }

    /**
     * A copy named "Title copy" right after [id], off and not on the panel. The appearance (with the
     * new definition) is saved first, because a profile may not keep an override for an unknown
     * sensor; then its refresh rate is copied.
     */
    fun duplicate(id: PanelMetric, copyWord: String, appearance: AppearanceEditor, sampling: SamplingEditor, scope: CoroutineScope) {
        appearance.begin()
        sampling.begin()
        val draft = appearance.state.value.draft ?: return
        if (id !in draft.registry) return
        val taken = draft.registry.customSensors.map { it.title }
        // A copy of an unnamed sensor is unnamed too: the next generated name, never "Custom sensor 1 copy".
        val title = if (CustomFields.isDefaultTitle(draft.registry[id].title)) CustomFields.defaultTitle(taken)
            else ds.cooltool.uniqueCopyName(draft.registry[id].title, taken, copyWord)
        val copyId = PanelMetric.newCustom()
        appearance.change(draft.withCustomSensorDuplicated(id, title, copyId))
        scope.launch {
            val done = appearance.state.first { !it.saving && (it.saved?.registry?.contains(copyId) == true || it.error != null) }
            if (done.saved?.registry?.contains(copyId) != true) return@launch
            val settings = sampling.state.value.draft ?: return@launch
            val rate = settings.overrides[id] ?: return@launch
            sampling.change(settings.copy(overrides = settings.overrides + (copyId to rate)))
        }
    }

    /**
     * Its refresh override is removed (and saved) first, because a profile may not keep an
     * override for an unknown sensor; then every appearance reference goes in one live write.
     */
    fun delete(id: PanelMetric, appearance: AppearanceEditor, sampling: SamplingEditor, scope: CoroutineScope) {
        appearance.begin()
        sampling.begin()
        scope.launch {
            val settings = sampling.state.value.draft
            if (settings != null && id in settings.overrides) {
                sampling.change(settings.copy(overrides = settings.overrides - id))
                val done = sampling.state.first { !it.saving && (it.saved?.overrides?.containsKey(id) != true || it.conflict || it.error != null) }
                if (done.saved?.overrides?.containsKey(id) == true) return@launch
            }
            val draft = appearance.state.value.draft ?: return@launch
            if (id in draft.registry) appearance.change(draft.withoutCustomSensor(id))
        }
    }
}

