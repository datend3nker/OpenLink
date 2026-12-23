package tech.mmarca.openlink.host

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tech.mmarca.openlink.IOpenLinkListener
import tech.mmarca.openlink.OpenLink
import tech.mmarca.openlink.OpenLinkFastingAction
import tech.mmarca.openlink.OpenLinkFastingEvent
import tech.mmarca.openlink.OpenLinkFastingPlan
import tech.mmarca.openlink.OpenLinkFastingWindow
import tech.mmarca.openlink.OpenLinkHello
import tech.mmarca.openlink.OpenLinkState

/** The version 11 fasting calls through the host's binder, as a client's call lands in the host app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenLinkFastingBinderTest {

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
        val plans = mutableListOf<OpenLinkFastingPlan>()
        val acks = mutableListOf<List<String>>()
        override fun setFastingPlan(caller: OpenLinkCaller, plan: OpenLinkFastingPlan) { plans += plan }
        val dropped = mutableListOf<String>()
        override fun fastingEventsDropped(ids: List<String>) { dropped += ids }
        var failAcks = false
        override fun fastingEventsAcknowledged(caller: OpenLinkCaller, ids: List<String>) {
            check(!failAcks)
            acks += ids
        }
    }

    private class Listener : IOpenLinkListener.Stub() {
        val events = mutableListOf<String>()
        override fun onFastingEvent(event: OpenLinkFastingEvent?) { events += event!!.id }
        override fun onSleepRating(epochDay: Long, rating: Int) = Unit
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

    private lateinit var core: OpenLinkHostCore

    private fun host(version: Int = 11, grants: Set<String> = setOf(OpenLink.CAPABILITY_FASTING), listen: Boolean = true): OpenLinkHost {
        val context = RuntimeEnvironment.getApplication()
        val resolver = object : OpenLinkCallerResolver(context) {
            override fun resolve(uid: Int): OpenLinkCaller = client
        }
        core = OpenLinkHostCore(OpenLinkTrustStore(MapStorage()), mapOf(client.packageName to setOf(client.signerSha256)))
        val host = OpenLinkHost(core, resolver, capabilities, { null })
        core.hello(client, OpenLinkHello(version, "1", grants))
        if (listen) host.binder.setListener(listener)
        return host
    }

    private fun event(id: String, at: Long = 1_000) = OpenLinkFastingEvent(id, OpenLinkFastingAction.BREAK, at)

    @Test
    fun `a plan arrives checked, and only from a client at version 11 with the grant`() {
        val host = host()
        host.binder.setFastingPlan(OpenLinkFastingPlan(listOf(OpenLinkFastingWindow(5, 5)), "16:8"))
        assertThat(capabilities.plans).containsExactly(OpenLinkFastingPlan.EMPTY)

        capabilities.plans.clear()
        host(version = 10).binder.setFastingPlan(OpenLinkFastingPlan.EMPTY)
        host(grants = setOf(OpenLink.CAPABILITY_SLEEP)).binder.setFastingPlan(OpenLinkFastingPlan.EMPTY)

        assertThat(capabilities.plans).isEmpty()
    }

    @Test
    fun `events are held for a client that connects later, oldest first, until acknowledged`() {
        val host = host(listen = false)
        assertThat(host.publishFastingEvent(event("late", 2_000))).isTrue()
        host.restoreFastingEvents(listOf(event("early", 1_000)))
        assertThat(host.publishFastingEvent(event("late"))).isFalse()

        host.binder.setListener(listener)
        assertThat(listener.events).containsExactly("early", "late").inOrder()

        // Sent again until acknowledged. (A grant given anew stands for a new listener here:
        // Robolectric's RemoteCallbackList cannot take a second one.)
        fun regrant() {
            core.revoke(client.packageName, OpenLink.CAPABILITY_FASTING)
            core.grant(client.packageName, OpenLink.CAPABILITY_FASTING)
        }
        listener.events.clear()
        regrant()
        assertThat(listener.events).containsExactly("early", "late").inOrder()

        host.binder.ackFastingEvents(mutableListOf("early", "not an id"))
        listener.events.clear()
        regrant()

        assertThat(listener.events).containsExactly("late")
        assertThat(capabilities.acks).containsExactly(listOf("early"))
        assertThat(host.publishFastingEvent(event("early"))).isFalse()
    }

    @Test
    fun `a client without the grant or at version 10 hears nothing and acknowledges nothing`() {
        for (host in listOf(host(version = 10), host(grants = setOf(OpenLink.CAPABILITY_SLEEP)))) {
            host.publishFastingEvent(event("a"))
            host.binder.ackFastingEvents(mutableListOf("a"))
        }

        assertThat(listener.events).isEmpty()
        assertThat(capabilities.acks).isEmpty()
    }

    @Test
    fun `a grant given later delivers what waits`() {
        val host = host()
        core.revoke(client.packageName, OpenLink.CAPABILITY_FASTING)
        host.publishFastingEvent(event("a"))
        assertThat(listener.events).isEmpty()

        core.grant(client.packageName, OpenLink.CAPABILITY_FASTING)

        assertThat(listener.events).containsExactly("a")
    }

    @Test
    fun `at most 32 events are held, the oldest go`() {
        val host = host(listen = false)
        (1L..40L).forEach { host.publishFastingEvent(event("e$it", it)) }

        host.binder.setListener(listener)

        assertThat(listener.events).isEqualTo((9L..40L).map { "e$it" })
        assertThat(capabilities.dropped).isEqualTo((1L..8L).map { "e$it" })
        assertThat(host.publishFastingEvent(event("old", 1))).isFalse()
        assertThat(capabilities.dropped.last()).isEqualTo("old")
    }

    @Test
    fun `an acknowledgement the host app fails on keeps the event, an unknown id blocks nothing`() {
        val host = host(listen = false)
        host.binder.ackFastingEvents(mutableListOf("a"))
        assertThat(host.publishFastingEvent(event("a"))).isTrue()

        capabilities.failAcks = true
        host.binder.ackFastingEvents(mutableListOf("a"))
        assertThat(host.publishFastingEvent(event("a"))).isFalse()
        capabilities.failAcks = false
        host.binder.ackFastingEvents(mutableListOf("a"))

        assertThat(capabilities.acks).containsExactly(listOf("a"))
        host.binder.setListener(listener)
        assertThat(listener.events).isEmpty()
    }

    @Test
    fun `an unacknowledged stop keeps an older plan out, an empty one passes`() {
        val host = host(listen = false)
        val plan = OpenLinkFastingPlan(listOf(OpenLinkFastingWindow(1, 2)))
        host.publishFastingEvent(OpenLinkFastingEvent("s", OpenLinkFastingAction.STOP, 1_000))

        host.binder.setFastingPlan(plan)
        host.binder.setFastingPlan(OpenLinkFastingPlan.EMPTY)
        host.binder.ackFastingEvents(mutableListOf("s"))
        host.binder.setFastingPlan(plan)

        assertThat(capabilities.plans).containsExactly(OpenLinkFastingPlan.EMPTY, plan).inOrder()
    }
}
