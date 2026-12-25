package dev.pocketcode.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "providers")
data class ProviderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val model: String,
    val contextWindow: Int,
    val maxOutputTokens: Int?,
    val temperature: Double?,
    val parallelToolCalls: Boolean,
    val echoReasoning: Boolean,
    val extraBodyJson: String?,
    /** base64(iv + шифртекст), AES-GCM, ключ в Android Keystore. */
    val apiKeyEncrypted: String?,
    @ColumnInfo(defaultValue = "0") val vision: Boolean = false,
)

@Entity(tableName = "sessions", indices = [Index("updatedAt")])
data class SessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val workspacePath: String,
    val providerId: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val promptTokens: Long = 0,
    val completionTokens: Long = 0,
    val cachedTokens: Long = 0,
)

@Entity(tableName = "mcp_servers")
data class McpServerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val url: String,
    val transport: String,
    val authHeader: String?,
    /** base64(iv + шифртекст), AES-GCM, ключ в Android Keystore. */
    val tokenEncrypted: String?,
    val enabled: Boolean,
    val timeoutSeconds: Int,
    /** ToolRisk.name */
    val risk: String,
    /** Для STDIO: команда запуска сервера в Termux. */
    val command: String? = null,
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["sessionId", "seq"], unique = true)],
)
data class MessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val seq: Int,
    /** Role.name */
    val role: String,
    val content: String,
    val reasoning: String?,
    /** JSON-массив ToolCall, "[]" если пусто. */
    val toolCallsJson: String,
    val toolCallId: String?,
    val toolName: String?,
    val isError: Boolean,
    val promptTokens: Int?,
    val completionTokens: Int?,
    val cachedTokens: Int?,
    val createdAt: Long,
    /** JSON-массив Attachment, "[]" если пусто. */
    @ColumnInfo(defaultValue = "'[]'") val attachmentsJson: String = "[]",
)
