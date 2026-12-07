package wtf.raz.noctu.kosync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class KoSyncPushPayload(
    val document: String,
    val progress: String,
    val percentage: Float,
    val device: String,
    @SerialName("device_id") val deviceId: String,
)

@Serializable
data class KoSyncRemoteProgress(
    val document: String? = null,
    val progress: String? = null,
    val percentage: Float? = null,
    val device: String? = null,
    @SerialName("device_id") val deviceId: String? = null,
    val timestamp: Long? = null,
)

data class SyncConflictPrompt(
    val deviceName: String,
    val remotePercent: Float,
    val remoteEstimatedPage: Int,
    val remoteXPointer: String?,
    val timestampLabel: String,
    val destination: String,
    val documentHash: String,
)
