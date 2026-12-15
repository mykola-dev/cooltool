package ds.cooltool.metrics

import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ProfileContent(
    val appearance: PanelAppearance = PanelAppearance(),
    val sampling: SamplingSettings = SamplingSettings(),
    val positions: PanelPositions = PanelPositions(),
) {
    init {
        require(sampling.overrides.keys.all { it in appearance.registry })
    }
}

data class PanelProfile(
    val id: String,
    val name: String,
    val revision: Long = 0,
    val content: ProfileContent = ProfileContent(),
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        require(name.isNotBlank() && name.length <= 80 && name.none { it.isISOControl() })
        require(revision >= 0)
    }
}

data class ProfileCollection(val activeId: String, val profiles: List<PanelProfile>) {
    init {
        require(profiles.isNotEmpty() && profiles.map { it.id }.distinct().size == profiles.size)
        require(profiles.any { it.id == activeId })
    }
    val active get() = profiles.first { it.id == activeId }

    fun replace(profile: PanelProfile) = copy(profiles = profiles.map { if (it.id == profile.id) profile else it })
    fun select(id: String): ProfileCollection {
        require(profiles.any { it.id == id })
        return copy(activeId = id)
    }
    fun add(name: String, content: ProfileContent, id: String = UUID.randomUUID().toString()): ProfileCollection {
        require(profiles.none { it.id == id })
        return copy(profiles = profiles + PanelProfile(id, name.trim(), content = content))
    }
    /** Moves profile [id] to list position [index]; profiles and the active one are otherwise unchanged. */
    fun move(id: String, index: Int): ProfileCollection {
        val moving = profiles.first { it.id == id }
        require(index in profiles.indices)
        return copy(profiles = (profiles - moving).toMutableList().apply { add(index, moving) })
    }

    fun rename(id: String, name: String): ProfileCollection {
        val old = profiles.first { it.id == id }
        return replace(old.copy(name = name.trim(), revision = old.revision + 1))
    }
    fun delete(id: String, successor: String?): ProfileCollection {
        require(profiles.size > 1 && profiles.any { it.id == id })
        val selected = if (activeId == id) {
            require(successor != null && successor != id && profiles.any { it.id == successor })
            successor
        } else activeId
        return ProfileCollection(selected, profiles.filterNot { it.id == id })
    }
    fun edit(id: String, revision: Long, change: (ProfileContent) -> ProfileContent): ProfileCollection {
        val old = profiles.firstOrNull { it.id == id }
        if (old == null || activeId != id || old.revision != revision) throw ProfileConflict()
        return replace(old.copy(revision = old.revision + 1, content = change(old.content)))
    }
}

class ProfileConflict : IOException("Profile changed. Cancel and reopen the editor before saving.")

interface ProfileStore {
    val profiles: Flow<ProfileCollection>
    suspend fun update(change: (ProfileCollection) -> ProfileCollection): ProfileCollection
    /**
     * Writes [collection] as the whole saved state (a backup restore): its library replaces this
     * device's instead of joining it. Stores that never merge libraries can rely on [update].
     */
    suspend fun replace(collection: ProfileCollection): ProfileCollection = update { collection }
}

/** Editors capture the identity/revision at Begin, not at the eventual Apply. */
interface EditSessionStore {
    fun beginEdit()
    /** The profile the latest emitted value belongs to; null when the store has no profiles. */
    val activeProfileId: String? get() = null
}

/**
 * Explicitly shared by ordinary live editors of disjoint profile sections.
 * Only our contiguous successful revisions may advance an already captured session.
 * External mutations still fail the store's identity/revision check; they are never rebased.
 */
class ProfileLiveEdits(private val store: ProfileStore) {
    private val mutex = Mutex()
    private var profileId: String? = null
    private var firstRevision = -1L
    private var lastRevision = -1L

    internal suspend fun save(
        source: ProfileStore, base: PanelProfile, change: (ProfileContent) -> ProfileContent,
    ): PanelProfile = mutex.withLock {
        require(source === store) { "Coordinated editors must share one profile store." }
        val ownLineage = base.id == profileId && base.revision in firstRevision..lastRevision
        val expected = if (ownLineage) lastRevision else base.revision
        val committed = store.update { it.edit(base.id, expected, change) }.active
        if (!ownLineage) firstRevision = base.revision
        profileId = committed.id
        lastRevision = committed.revision
        committed
    }
}

private class ProfileEditSession(private val store: ProfileStore, private val liveEdits: ProfileLiveEdits? = null) {
    var observed: PanelProfile? = null
    val observedId get() = observed?.id
    private var base: PanelProfile? = null
    fun begin() { base = observed }
    suspend fun save(change: (ProfileContent) -> ProfileContent) {
        val version = base ?: throw ProfileConflict()
        val committed = liveEdits?.save(store, version, change)
            ?: store.update { it.edit(version.id, version.revision, change) }.active
        // Serial live writes advance only from our own successful transaction,
        // never by silently rebasing a stale draft onto somebody else's edit.
        base = committed
        observed = committed
    }
}

class ProfileAppearanceStore(store: ProfileStore, liveEdits: ProfileLiveEdits? = null) : AppearanceStore, EditSessionStore {
    private val session = ProfileEditSession(store, liveEdits)
    override val appearance = store.profiles.map { session.observed = it.active; it.active.content.appearance }
    override fun beginEdit() = session.begin()
    override suspend fun save(appearance: PanelAppearance) = session.save { it.copy(appearance = appearance) }
}

class ProfileSamplingStore(store: ProfileStore, liveEdits: ProfileLiveEdits? = null) : SamplingStore, EditSessionStore {
    private val session = ProfileEditSession(store, liveEdits)
    override val settings = store.profiles.map { session.observed = it.active; it.active.content.sampling }
    override fun beginEdit() = session.begin()
    override suspend fun save(settings: SamplingSettings) = session.save { it.copy(sampling = settings) }
}

class ProfilePositionStore(store: ProfileStore, liveEdits: ProfileLiveEdits? = null) : PositionStore, EditSessionStore {
    private val session = ProfileEditSession(store, liveEdits)
    override val positions = store.profiles.map { session.observed = it.active; it.active.content.positions }
    override fun beginEdit() = session.begin()
    override val activeProfileId get() = session.observedId
    override suspend fun save(positions: PanelPositions) = session.save { it.copy(positions = positions) }
}
