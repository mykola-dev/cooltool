package ds.cooltool.homeassistant

import ds.cooltool.custom.HttpSource
import ds.cooltool.metrics.Brief
import ds.cooltool.metrics.ProblemKind
import ds.cooltool.metrics.problem
import ds.cooltool.metrics.HomeAssistantEntity
import ds.cooltool.metrics.HomeAssistantFailure
import ds.cooltool.metrics.HomeAssistantServer
import ds.cooltool.metrics.HomeAssistantStates
import ds.cooltool.metrics.HttpFailure
import ds.cooltool.metrics.HttpTarget
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Home Assistant's REST API over [HttpSource]: plain GETs with `Authorization: Bearer <token>`, the
 * token sent only to the configured host (redirects elsewhere drop it). Every failure is a
 * [HomeAssistantFailure] whose text names neither the address nor the token.
 */
internal class HomeAssistantClient(private val http: HttpSource, private val settings: () -> HomeAssistantSettings) {

    /** Checks [candidate] (by default the saved settings) against `/api/`. */
    suspend fun check(candidate: HomeAssistantSettings = settings()) {
        get(candidate, HomeAssistantServer.apiUrl(candidate.address), 64 * 1024)
    }

    /** Every entity, for the chooser. */
    suspend fun states(): List<HomeAssistantEntity> {
        val current = settings()
        val text = get(current, HomeAssistantServer.statesUrl(current.address), HomeAssistantServer.MaxStatesBytes)
        return withContext(Dispatchers.Default) { HomeAssistantStates.parseList(text) }
    }

    /** One entity with its state and attributes. */
    suspend fun entity(entityId: String): HomeAssistantEntity {
        val current = settings()
        val text = get(current, HomeAssistantServer.entityUrl(current.address, entityId), HomeAssistantServer.MaxEntityBytes)
        return withContext(Dispatchers.Default) { HomeAssistantStates.parseEntity(text) }
    }

    private suspend fun get(current: HomeAssistantSettings, url: String, limit: Int): String {
        if (!current.configured) throw HomeAssistantFailure(ProblemKind.HomeAssistantNotSetUp(), Brief.NotSetUp)
        val bytes = try {
            http.get(HttpTarget(url, HomeAssistantServer.authorization(current.token)), limit)
        } catch (error: HttpFailure) {
            throw when (error.brief) {
                Brief.http(401), Brief.http(403) -> HomeAssistantFailure(ProblemKind.TokenRejected(), Brief.Rejected)
                Brief.http(404) -> HomeAssistantFailure(ProblemKind.NotFoundOnServer(), Brief.NoSensor)
                else -> HomeAssistantFailure(error.problem, error.brief)
            }
        }
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            throw HomeAssistantFailure(ProblemKind.NotUtf8(), Brief.BadText)
        }
    }
}
