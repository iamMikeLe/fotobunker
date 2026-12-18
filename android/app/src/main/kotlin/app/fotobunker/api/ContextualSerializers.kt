package app.fotobunker.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.modules.SerializersModule
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.UUID

// The generated models mark UUID, OffsetDateTime and BigDecimal as @Contextual; UUID and OffsetDateTime are strings, BigDecimal a JSON number.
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

// OpenAPI `type: number` becomes BigDecimal; it is read from and written as a JSON number, never a string.
private object BigDecimalSerializer : KSerializer<BigDecimal> {
    override val descriptor = PrimitiveSerialDescriptor("BigDecimal", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): BigDecimal {
        if (decoder !is JsonDecoder) return BigDecimal(decoder.decodeString())
        val primitive = decoder.decodeJsonElement().jsonPrimitive
        if (primitive.isString) throw SerializationException("Expected a number but got a string: ${primitive.content}")
        return try {
            BigDecimal(primitive.content)
        } catch (error: NumberFormatException) {
            throw SerializationException("Invalid number: ${primitive.content}", error)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    override fun serialize(
        encoder: Encoder,
        value: BigDecimal,
    ) {
        if (encoder is JsonEncoder) {
            encoder.encodeJsonElement(JsonUnquotedLiteral(value.toPlainString()))
        } else {
            encoder.encodeString(value.toPlainString())
        }
    }
}

val contextualSerializersModule =
    SerializersModule {
        contextual(UUID::class, UuidSerializer)
        contextual(OffsetDateTime::class, OffsetDateTimeSerializer)
        contextual(BigDecimal::class, BigDecimalSerializer)
    }
