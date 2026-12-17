package app.fotobunker.api

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.modules.SerializersModule
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.UUID

// The generated models mark UUID and OffsetDateTime as @Contextual; these read and write them as strings.
private object UuidSerializer : KSerializer<UUID> {
    override val descriptor = PrimitiveSerialDescriptor("UUID", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): UUID {
        val text = decoder.decodeString()
        return try {
            UUID.fromString(text)
        } catch (error: IllegalArgumentException) {
            throw SerializationException("Invalid UUID: $text", error)
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: UUID,
    ) = encoder.encodeString(value.toString())
}

private object OffsetDateTimeSerializer : KSerializer<OffsetDateTime> {
    override val descriptor = PrimitiveSerialDescriptor("OffsetDateTime", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): OffsetDateTime {
        val text = decoder.decodeString()
        return try {
            OffsetDateTime.parse(text)
        } catch (error: DateTimeParseException) {
            throw SerializationException("Invalid date-time: $text", error)
        }
    }

    override fun serialize(
        encoder: Encoder,
        value: OffsetDateTime,
    ) = encoder.encodeString(value.toString())
}

val contextualSerializersModule =
    SerializersModule {
        contextual(UUID::class, UuidSerializer)
        contextual(OffsetDateTime::class, OffsetDateTimeSerializer)
    }
