package dev.skiff.ssh

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import java.util.UUID

/** Snapshot state, so composables reading [tr] recompose when the language changes. */
var useChinese by mutableStateOf(true)
fun tr(zh: String, en: String) = if (useChinese) zh else en

fun newId(): String = UUID.randomUUID().toString()

@Serializable
data class AlertCfg(
    val enabled: Boolean = false,
    val cpu: Int = 90,
    val mem: Int = 90,
    val disk: Int = 90,
    val offline: Boolean = true,
)

@Serializable
data class Server(
    val id: String = newId(),
    val name: String = "",
    val host: String = "",
    val port: Int = 22,
    val user: String = "root",
    val password: String = "",
    val privateKey: String = "",
    val passphrase: String = "",
    val keyId: String? = null,
    /** Sent to the shell right after a terminal opens. */
    val startup: String = "",
    val group: String = "",
    val bastionId: String? = null,
    val alert: AlertCfg = AlertCfg(),
) {
    val title get() = name.ifBlank { host }
    val hostAlias get() = "[$host]:$port"
}

@Serializable
data class SshKey(
    val id: String = newId(),
    val name: String = "",
    val type: String = "",
    val fingerprint: String = "",
    val publicKey: String = "",
    val privateKey: String = "",
    val passphrase: String = "",
)

@Serializable
data class Tunnel(
    val id: String = newId(),
    val name: String = "",
    val serverId: String = "",
    val remote: Boolean = false,
    val bindPort: Int = 0,
    val destHost: String = "127.0.0.1",
    val destPort: Int = 0,
)

val ALL_BADGES = listOf("region", "os", "arch", "kernel", "org", "unlock", "docker", "conns", "updates", "uptime", "latency")

@Serializable
data class Settings(
    val theme: String = "system",
    /** "dynamic" (Material You) or an ARGB seed as hex. */
    val palette: String = "dynamic",
    val amoled: Boolean = false,
    val privacy: Boolean = false,
    val background: Boolean = false,
    val interval: Int = 3,
    val lang: String = "system",
    val termFont: Int = 12,
    val badges: Set<String> = ALL_BADGES.toSet(),
    /** Ask third-party sites from the server about its exit IP. Off until the user opts in. */
    val probes: Boolean = false,
)

@Serializable
data class AppData(
    val version: Int = 1,
    val servers: List<Server> = emptyList(),
    val tunnels: List<Tunnel> = emptyList(),
    val keys: List<SshKey> = emptyList(),
    /** host alias -> base64 of the pinned public host key */
    val hostKeys: Map<String, String> = emptyMap(),
    val settings: Settings = Settings(),
)
