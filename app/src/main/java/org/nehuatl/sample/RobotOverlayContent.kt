package org.nehuatl.sample

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.graphicsLayer

@Composable
fun RobotOverlayContent(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val cloudState by viewModel.cloudState.collectAsStateWithLifecycle()
    val isModelLoaded by viewModel.isModelLoaded.collectAsStateWithLifecycle()
    val waveSignal by viewModel.overlayWaveSignal.collectAsStateWithLifecycle(initialValue = false)
    val waveCounter by viewModel.overlayWaveCounter.collectAsStateWithLifecycle(initialValue = 0)
    val isSmartMode by viewModel.isSmartMode.collectAsStateWithLifecycle(initialValue = false)
    val robotSkin by viewModel.robotSkin.collectAsStateWithLifecycle(initialValue = 1)
    // robotGreetingSignal — SharedFlow<Unit>, собирается через LaunchedEffect(Unit) { collect { ... } } ниже
    val overlayListening by viewModel.overlayListening.collectAsStateWithLifecycle(initialValue = false)
    val overlayHeadTilt by viewModel.overlayHeadTilt.collectAsStateWithLifecycle(initialValue = 0f)
    val overlayHeadNod by viewModel.overlayHeadNod.collectAsStateWithLifecycle(initialValue = 0f)
    val overlayTapWaveDirection by viewModel.overlayTapWaveDirection.collectAsStateWithLifecycle(initialValue = 0f)
    val robotAutoAnimation by viewModel.robotAutoAnimation.collectAsStateWithLifecycle(initialValue = 0)
    val isCompressing by viewModel.isCompressing.collectAsStateWithLifecycle(initialValue = false)
    val visionPhase by viewModel.visionPhase.collectAsStateWithLifecycle(initialValue = VisionPhase.IDLE)
    val isPreparingSpeech by viewModel.isPreparingSpeech.collectAsStateWithLifecycle(initialValue = false)
    val organizerEntries by viewModel.organizerEntries.collectAsStateWithLifecycle(initialValue = emptyList())
    val hasActiveAlarm = organizerEntries.isNotEmpty()
    val robotJumpSignal by viewModel.robotJumpSignal.collectAsStateWithLifecycle(initialValue = false)
    val overlayRobotScale by viewModel.overlayRobotScale.collectAsStateWithLifecycle(initialValue = 1.0f)
    val overlayGravityRotation by viewModel.overlayGravityRotation.collectAsStateWithLifecycle(initialValue = 0f)
    val hasUnreadMessages by viewModel.hasUnreadMessages.collectAsStateWithLifecycle(initialValue = false)

    val isThinking = state is GenerationState.Generating ||
                     cloudState is CloudAIState.Generating
    // isIdle как в чате: только «не говорит и не думает».
    // overlayListening НЕ влияет — мимика покоя работает и во время прослушивания,
    // как и в чате (там isListening = false всегда).
    val isIdle = !isSpeaking && !isThinking

    // Мерцание включается только если робот свободен и не слушает микрофон
    val isNotificationGlow = hasUnreadMessages && isIdle && !isCompressing && 
                             visionPhase == VisionPhase.IDLE && !isPreparingSpeech && 
                             !overlayListening

    var localWave by remember { mutableStateOf(false) }
    LaunchedEffect(waveCounter) {
        if (waveCounter > 0) {
            localWave = true
            delay(2500)
            localWave = false
        }
    }

    // Сигнал «привет» — SharedFlow<Unit>. Собираем через collect,
    // чтобы робот 2 махал двумя руками при [махни рукой] от модели.
    var robotGreetingWave by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        viewModel.robotGreetingSignal.collect {
            robotGreetingWave = true
            delay(2500)
            robotGreetingWave = false
        }
    }
                   Box(
        modifier = Modifier
            .width(290.dp * overlayRobotScale * 0.85f)
            .height(290.dp * overlayRobotScale)
            .graphicsLayer {
                rotationZ = overlayGravityRotation
            },
        contentAlignment = Alignment.Center
    ) {
            ThinkingRobotAnimation(
            height = (290 * overlayRobotScale).dp,
            skin = robotSkin,
            isActive = true,
            isSpeaking = isSpeaking,
            isThinking = isThinking,
            isIdle = isIdle,
            isListening = overlayListening,
            isNotificationGlow = isNotificationGlow,
            shouldWave = localWave || robotGreetingWave,
            isAiReady = isModelLoaded || (cloudState is CloudAIState.Ready),
            isSmartMode = isSmartMode,
            headTilt = overlayHeadTilt,
            headNod = overlayHeadNod,
            uDivisor = 285f,
            yOffsetUnits = 10f,
            tapWaveDirection = overlayTapWaveDirection,
            autoAnimation = robotAutoAnimation,
                       isCompressing = isCompressing,
            isLoadingModel = state is GenerationState.LoadingModel,
            visionPhase = visionPhase,
            isPreparingSpeech = isPreparingSpeech,
            hasActiveAlarm = hasActiveAlarm,
            isJumping = robotJumpSignal,
            bobAmplitude = 0f,
            externalBobbing = true,
            modifier = Modifier
        )
    }
}
