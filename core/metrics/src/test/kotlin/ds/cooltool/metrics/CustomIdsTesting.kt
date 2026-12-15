package ds.cooltool.metrics

/** Tests' copy with every custom sensor under a new ID: checks that each reference follows a remap. */
internal fun ProfileContent.withFreshCustomIds(): ProfileContent =
    withCustomIds(appearance.registry.customSensors.associate { it.id to PanelMetric.newCustom() })
