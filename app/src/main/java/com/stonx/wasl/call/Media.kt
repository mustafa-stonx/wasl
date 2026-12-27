/*
 * The WebRTC set-up follows Meshenger (github.com/meshenger-app/meshenger-android, GPL-3.0-or-later),
 * rewritten to send everything through the Tunnel instead of the phone's own addresses.
 */
package com.stonx.wasl.call

import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsReport
import org.webrtc.RtpParameters
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Microphone, camera and the encrypted media of one call. [onState] may come on any thread. */
class Media(private val ctx: Context, private val onState: (PeerConnection.PeerConnectionState) -> Unit) {

    /** The screen comes and goes during a call; the video keeps flowing. */
    class Screen : VideoSink {
        @Volatile var target: VideoSink? = null
        override fun onFrame(frame: VideoFrame) { target?.onFrame(frame) }
    }

    val remote = Screen()
    val local = Screen()

    private val audioDevice = JavaAudioDeviceModule.builder(ctx)
        .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
        .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
        .createAudioDeviceModule()

    private val factory = PeerConnectionFactory.builder()
        .setOptions(PeerConnectionFactory.Options().apply {
            networkIgnoreMask = 0 // loopback is ignored by default, and it is the only one the tunnel uses
            disableNetworkMonitor = true
        })
        .setAudioDeviceModule(audioDevice)
        .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
        .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
        .createPeerConnectionFactory()

    private val audioSource = factory.createAudioSource(MediaConstraints())
    private val audioTrack: AudioTrack = factory.createAudioTrack("voice", audioSource)
    private val videoSource = factory.createVideoSource(false)
    private val videoTrack: VideoTrack = factory.createVideoTrack("camera", videoSource).apply {
        setEnabled(false)
        addSink(local)
    }

    private val peer: PeerConnection = factory.createPeerConnection(
        PeerConnection.RTCConfiguration(emptyList()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.DISABLED
        },
        object : PeerConnection.Observer {
            override fun onConnectionChange(state: PeerConnection.PeerConnectionState) = onState(state)
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
                (receiver.track() as? VideoTrack)?.addSink(remote)
            }
            override fun onSignalingChange(state: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {}
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {}
            override fun onIceCandidate(candidate: IceCandidate) {} // our addresses stay here: the tunnel is the only way in
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
            override fun onDataChannel(channel: DataChannel) {}
            override fun onRenegotiationNeeded() {}
        },
    )!!

    init {
        // Both tracks from the start, so turning the camera on needs no new agreement.
        peer.addTrack(audioTrack, listOf("wasl"))
        peer.addTrack(videoTrack, listOf("wasl"))
    }

    // ---- agreement ----

    suspend fun offer(restart: Boolean = false): String {
        val wish = MediaConstraints()
        if (restart) wish.mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
        val mine = create { peer.createOffer(it, wish) }
        settle { peer.setLocalDescription(it, mine) }
        return mine.description
    }

    suspend fun answer(offer: String, port: Int): String {
        settle { peer.setRemoteDescription(it, SessionDescription(SessionDescription.Type.OFFER, offer)) }
        val mine = create { peer.createAnswer(it, MediaConstraints()) }
        settle { peer.setLocalDescription(it, mine) }
        pointAt(port)
        return mine.description
    }

    suspend fun answered(answer: String, port: Int) {
        settle { peer.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, answer)) }
        pointAt(port)
    }

    private fun pointAt(port: Int) {
        peer.addIceCandidate(IceCandidate("0", 0, "candidate:1 1 udp 2130706431 127.0.0.1 $port typ host generation 0"))
    }

    private suspend fun create(start: (SdpObserver) -> Unit): SessionDescription = suspendCancellableCoroutine { c ->
        start(object : Sdp({ c.resumeWithException(IllegalStateException(it)) }) {
            override fun onCreateSuccess(sdp: SessionDescription) = c.resume(sdp)
        })
    }

    private suspend fun settle(start: (SdpObserver) -> Unit): Unit = suspendCancellableCoroutine { c ->
        start(object : Sdp({ c.resumeWithException(IllegalStateException(it)) }) {
            override fun onSetSuccess() = c.resume(Unit)
        })
    }

    private open class Sdp(private val fail: (String) -> Unit) : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) = fail(error ?: "create")
        override fun onSetFailure(error: String?) = fail(error ?: "set")
    }

    // ---- controls ----

    fun microphone(on: Boolean) { audioTrack.setEnabled(on) }

    private val cameraThread = Executors.newSingleThreadExecutor() // opening and closing a camera blocks
    private var capturer: CameraVideoCapturer? = null
    private var surface: SurfaceTextureHelper? = null

    fun camera(on: Boolean) {
        videoTrack.setEnabled(on)
        cameraThread.execute {
            if (on) {
                val camera = capturer ?: openCamera() ?: return@execute
                camera.startCapture(1280, 720, 24)
            } else capturer?.stopCapture()
        }
    }

    private fun openCamera(): CameraVideoCapturer? {
        val cameras = Camera2Enumerator(ctx)
        val name = cameras.deviceNames.find(cameras::isFrontFacing) ?: cameras.deviceNames.firstOrNull() ?: return null
        surface = SurfaceTextureHelper.create("camera", egl.eglBaseContext)
        return cameras.createCapturer(name, null).also {
            it.initialize(surface, ctx, videoSource.capturerObserver)
            capturer = it
        }
    }

    fun switchCamera(done: (front: Boolean) -> Unit) = cameraThread.execute {
        capturer?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(front: Boolean) = done(front)
            override fun onCameraSwitchError(error: String?) {}
        })
    }

    /** A relayed path belongs to volunteers and is slower: voice first, small video. */
    fun fitTo(direct: Boolean) {
        val sender = peer.senders.find { it.track()?.kind() == "video" } ?: return
        val wanted = sender.parameters
        wanted.degradationPreference = RtpParameters.DegradationPreference.BALANCED
        wanted.encodings.forEach { it.maxBitrateBps = if (direct) 1_800_000 else 350_000 }
        sender.parameters = wanted
    }

    fun stats(done: (RTCStatsReport) -> Unit) = peer.getStats { done(it) }

    fun close() {
        remote.target = null
        local.target = null
        cameraThread.execute {
            runCatching { capturer?.stopCapture() }
            capturer?.dispose()
            peer.dispose()
            videoTrack.dispose()
            audioTrack.dispose()
            videoSource.dispose()
            audioSource.dispose()
            surface?.dispose()
            factory.dispose()
            audioDevice.release()
        }
        cameraThread.shutdown()
    }

    companion object {
        val egl: EglBase by lazy { EglBase.create() }

        fun prepare(ctx: Context) = PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(ctx.applicationContext).createInitializationOptions()
        )
    }
}
