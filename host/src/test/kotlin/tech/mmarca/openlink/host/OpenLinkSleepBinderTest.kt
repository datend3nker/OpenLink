package tech.mmarca.openlink.host

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.mmarca.openlink.IOpenLinkListener
import tech.mmarca.openlink.OpenLink
import tech.mmarca.openlink.OpenLinkHello
import tech.mmarca.openlink.OpenLinkSleepNight
import tech.mmarca.openlink.OpenLinkSleepNights
import tech.mmarca.openlink.OpenLinkSleepRatingPrompt
import tech.mmarca.openlink.OpenLinkState

/** The version 10 sleep calls through the host's binder, as a client's call lands in the host app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenLinkSleepBinderTest {

    private class MapStorage : OpenLinkTrustStorage {
        val map = mutableMapOf<String, String>()
        override fun read(): Map<String, String> = map.toMap()
        override fun write(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    private class Capabilities : OpenLinkHostCapabilities {
        override fun profile() = tech.mmarca.openlink.OpenLinkProfile.EMPTY
        override fun setProfile(caller: OpenLinkCaller, profile: tech.mmarca.openlink.OpenLinkProfile) = Unit
        override fun devices() = emptyList<tech.mmarca.openlink.OpenLinkDevice>()
        override fun requestSync(caller: OpenLinkCaller, deviceId: String) = Unit
        override fun startRecording(caller: OpenLinkCaller, request: tech.mmarca.openlink.OpenLinkRecordingRequest) = Unit
        override fun stopRecording(caller: OpenLinkCaller, sessionId: String) = Unit
        override fun subscribeLive(caller: OpenLinkCaller, subscription: tech.mmarca.openlink.OpenLinkLiveSubscription) = Unit
        override fun unsubscribeLive(caller: OpenLinkCaller, sessionId: String) = Unit
        val nights = mutableListOf<OpenLinkSleepNights>()
        val prompts = mutableListOf<OpenLinkSleepRatingPrompt>()
        override fun setSleepNights(caller: OpenLinkCaller, nights: OpenLinkSleepNights) { this.nights += nights }
        override fun requestSleepRating(caller: OpenLinkCaller, prompt: OpenLinkSleepRatingPrompt) { prompts += prompt }
    }

    private class Listener : IOpenLinkListener.Stub() {
        val ratings = mutableListOf<Pair<Long, Int>>()
        override fun onFastingEvent(event: tech.mmarca.openlink.OpenLinkFastingEvent?) = Unit
        override fun onSleepRating(epochDay: Long, rating: Int) { ratings += epochDay to rating }
        override fun onStateChanged(state: OpenLinkState?) = Unit
        override fun onProfileChanged(profile: tech.mmarca.openlink.OpenLinkProfile?) = Unit
        override fun onDevicesChanged(devices: MutableList<tech.mmarca.openlink.OpenLinkDevice>?) = Unit
        override fun onRecordingStateChanged(state: tech.mmarca.openlink.OpenLinkRecordingState?) = Unit
        override fun onLiveSamples(batch: tech.mmarca.openlink.OpenLinkLiveBatch?) = Unit
        override fun onDataWritten(written: tech.mmarca.openlink.OpenLinkDataWritten?) = Unit
        override fun onSettingsChanged(settings: tech.mmarca.openlink.OpenLinkSettings?) = Unit
        override fun onElevationTilesChanged(tiles: tech.mmarca.openlink.OpenLinkElevationTiles?) = Unit
        override fun onRecordingMetrics(sessionId: String?, metrics: tech.mmarca.openlink.OpenLinkLiveMetrics?) = Unit
    }

    private val client = OpenLinkCaller(10_001, "tech.mmarca.openvitals", "aabbccdd")
    private val capabilities = Capabilities()
    private val listener = Listener()

    private fun host(version: Int, grants: Set<String> = setOf(OpenLink.CAPABILITY_SLEEP)): OpenLinkHost {
        val context = RuntimeEnvironment.getApplication()
        val resolver = object : OpenLinkCallerResolver(context) {
            override fun resolve(uid: Int): OpenLinkCaller = client
        }
        val core = OpenLinkHostCore(OpenLinkTrustStore(MapStorage()), mapOf(client.packageName to setOf(client.signerSha256)))
        val host = OpenLinkHost(core, resolver, capabilities, { null })
        core.hello(client, OpenLinkHello(version, "1", grants))
        host.binder.setListener(listener)
        return host
    }

    private fun night(day: Long, asleep: Int? = 420) = OpenLinkSleepNight(day, asleepMinutes = asleep)

    @Test
    fun `nights arrive checked, newest 14 of them`() {
        val host = host(10)

        host.binder.setSleepNights(OpenLinkSleepNights((19_000L..19_020L).map { night(it) } + night(-5)))

        val got = capabilities.nights.single().nights
        assertThat(got.map { it.epochDay }).containsExactlyElementsIn((19_007L..19_020L).toList()).inOrder()
    }

    @Test
    fun `a client at version 9 cannot reach the sleep calls`() {
        val host = host(9)

        host.binder.setSleepNights(OpenLinkSleepNights(listOf(night(19_000))))
        host.binder.requestSleepRating(OpenLinkSleepRatingPrompt(19_000, 80, 420))

        assertThat(capabilities.nights).isEmpty()
        assertThat(capabilities.prompts).isEmpty()
    }

    @Test
    fun `a client without the grant reaches nothing`() {
        val host = host(10, grants = setOf(OpenLink.CAPABILITY_PLANS))

        host.binder.setSleepNights(OpenLinkSleepNights(listOf(night(19_000))))

        assertThat(capabilities.nights).isEmpty()
    }

    @Test
    fun `a prompt out of range is dropped, one in range reaches the app with its figures checked`() {
        val host = host(10)

        host.binder.requestSleepRating(OpenLinkSleepRatingPrompt(-1, 80, 420))
        host.binder.requestSleepRating(OpenLinkSleepRatingPrompt(19_000, 180, 420))

        assertThat(capabilities.prompts).containsExactly(OpenLinkSleepRatingPrompt(19_000, null, 420))
    }

    @Test
    fun `the first answer for a night wins, the second is dropped, a later prompt is answered at once`() {
        val host = host(10)

        assertThat(host.publishSleepRating(19_000, 4)).isTrue()
        assertThat(host.publishSleepRating(19_000, 2)).isFalse()
        assertThat(host.publishSleepRating(19_001, 6)).isFalse()
        host.binder.requestSleepRating(OpenLinkSleepRatingPrompt(19_000, 70, 400))

        assertThat(listener.ratings).containsExactly(19_000L to 4, 19_000L to 4).inOrder()
        assertThat(capabilities.prompts).isEmpty()
    }

    @Test
    fun `an answer reaches only a client at version 10 with the grant`() {
        val old = host(9, grants = setOf(OpenLink.CAPABILITY_SLEEP))

        old.publishSleepRating(19_000, 3)

        assertThat(listener.ratings).isEmpty()
    }

    @Test
    fun `answers keep the newest 32 nights whatever the order, and a restored answer holds`() {
        val host = host(10)
        host.restoreSleepRatings(mapOf(19_000L to 5))
        (19_001L..19_040L).forEach { host.publishSleepRating(it, 3) }

        assertThat(host.publishSleepRating(19_040, 1)).isFalse()
        assertThat(host.publishSleepRating(19_000, 1)).isTrue() // evicted as the oldest, so accepted again
        host.restoreSleepRatings(mapOf(19_039L to 2))
        host.binder.requestSleepRating(OpenLinkSleepRatingPrompt(19_039, 50, 400))
        assertThat(listener.ratings.last()).isEqualTo(19_039L to 3)
        assertThat(capabilities.prompts).isEmpty()
    }
}
