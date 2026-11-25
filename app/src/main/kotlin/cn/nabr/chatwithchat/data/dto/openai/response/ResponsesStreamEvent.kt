package cn.nabr.chatwithchat.data.dto.openai.response

import cn.nabr.chatwithchat.data.dto.ProviderUsage
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Streaming events from OpenAI Responses API.
 * These events are used for reasoning models to stream both reasoning and text content.
 */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("type")
sealed class ResponsesStreamEvent

/**
 * Emitted when a delta is added to reasoning text.
 */
@Serializable
@SerialName("response.reasoning_text.delta")
data class ReasoningTextDeltaEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("content_index")
    val contentIndex: Int,

    @SerialName("delta")
    val delta: String
) : ResponsesStreamEvent()

/**
 * Emitted when a delta is added to reasoning summary text.
 */
@Serializable
@SerialName("response.reasoning_summary_text.delta")
data class ReasoningSummaryTextDeltaEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("summary_index")
    val summaryIndex: Int,

    @SerialName("delta")
    val delta: String
) : ResponsesStreamEvent()

/**
 * Emitted when reasoning summary text is complete.
 */
@Serializable
@SerialName("response.reasoning_summary_text.done")
data class ReasoningSummaryTextDoneEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("summary_index")
    val summaryIndex: Int,

    @SerialName("text")
    val text: String
) : ResponsesStreamEvent()

/**
 * Emitted when a reasoning summary part is added.
 */
@Serializable
@SerialName("response.reasoning_summary_part.added")
data class ReasoningSummaryPartAddedEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("summary_index")
    val summaryIndex: Int,

    @SerialName("part")
    val part: SummaryPart
) : ResponsesStreamEvent()

/**
 * Emitted when a reasoning summary part is done.
 */
@Serializable
@SerialName("response.reasoning_summary_part.done")
data class ReasoningSummaryPartDoneEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("summary_index")
    val summaryIndex: Int,

    @SerialName("part")
    val part: SummaryPart
) : ResponsesStreamEvent()

/**
 * Emitted when a delta is added to output text.
 */
@Serializable
@SerialName("response.output_text.delta")
data class OutputTextDeltaEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("content_index")
    val contentIndex: Int,

    @SerialName("delta")
    val delta: String
) : ResponsesStreamEvent()

/**
 * Emitted when output text is complete.
 */
@Serializable
@SerialName("response.output_text.done")
data class OutputTextDoneEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("content_index")
    val contentIndex: Int,

    @SerialName("text")
    val text: String
) : ResponsesStreamEvent()

/**
 * Emitted while a function call argument JSON string is streaming.
 */
@Serializable
@SerialName("response.function_call_arguments.delta")
data class FunctionCallArgumentsDeltaEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("delta")
    val delta: String
) : ResponsesStreamEvent()

/**
 * Emitted when a function call argument JSON string is complete.
 */
@Serializable
@SerialName("response.function_call_arguments.done")
data class FunctionCallArgumentsDoneEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("call_id")
    val callId: String,

    @SerialName("name")
    val name: String,

    @SerialName("arguments")
    val arguments: String
) : ResponsesStreamEvent()

/**
 * Emitted when the response is completed.
 */
@Serializable
@SerialName("response.completed")
data class ResponseCompletedEvent(
    @SerialName("response")
    val response: ResponseObject
) : ResponsesStreamEvent()

/**
 * Emitted when the response fails.
 */
@Serializable
@SerialName("response.failed")
data class ResponseFailedEvent(
    @SerialName("response")
    val response: ResponseObject
) : ResponsesStreamEvent()

/**
 * Emitted when generation stopped before the model finished, most commonly on the output token cap.
 * The already streamed text is cut mid-token, so this event is the only reliable way to tell a
 * truncated payload apart from one the model simply formatted badly.
 */
@Serializable
@SerialName("response.incomplete")
data class ResponseIncompleteEvent(
    @SerialName("response")
    val response: ResponseObject
) : ResponsesStreamEvent()

/**
 * Emitted when there's an error.
 */
@Serializable
@SerialName("error")
data class ResponseErrorEvent(
    @SerialName("code")
    val code: String? = null,

    @SerialName("message")
    val message: String,

    @SerialName("param")
    val param: String? = null
) : ResponsesStreamEvent()

/**
 * Response created event - emitted when response is first created
 */
@Serializable
@SerialName("response.created")
data class ResponseCreatedEvent(
    @SerialName("response")
    val response: ResponseObject
) : ResponsesStreamEvent()

/**
 * Response in progress event
 */
@Serializable
@SerialName("response.in_progress")
data class ResponseInProgressEvent(
    @SerialName("response")
    val response: ResponseObject
) : ResponsesStreamEvent()

/**
 * Content part added event
 */
@Serializable
@SerialName("response.content_part.added")
data class ContentPartAddedEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("content_index")
    val contentIndex: Int,

    @SerialName("part")
    val part: ContentPart
) : ResponsesStreamEvent()

/**
 * Content part done event
 */
@Serializable
@SerialName("response.content_part.done")
data class ContentPartDoneEvent(
    @SerialName("item_id")
    val itemId: String,

    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("content_index")
    val contentIndex: Int,

    @SerialName("part")
    val part: ContentPart
) : ResponsesStreamEvent()

/**
 * Output item added event
 */
@Serializable
@SerialName("response.output_item.added")
data class OutputItemAddedEvent(
    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("item")
    val item: OutputItem
) : ResponsesStreamEvent()

/**
 * Output item done event
 */
@Serializable
@SerialName("response.output_item.done")
data class OutputItemDoneEvent(
    @SerialName("output_index")
    val outputIndex: Int,

    @SerialName("item")
    val item: OutputItem
) : ResponsesStreamEvent()

/**
 * Catch-all for unrecognized events
 */
@Serializable
@SerialName("unknown")
data object UnknownEvent : ResponsesStreamEvent()

@Serializable
data class ResponseObject(
    @SerialName("id")
    val id: String,

    @SerialName("status")
    val status: String? = null,

    @SerialName("error")
    val error: ResponseError? = null,

    @SerialName("incomplete_details")
    val incompleteDetails: IncompleteDetails? = null,

    @SerialName("usage")
    val usage: ProviderUsage? = null
)

@Serializable
data class IncompleteDetails(
    @SerialName("reason")
    val reason: String? = null
)

@Serializable
data class ResponseError(
    @SerialName("code")
    val code: String? = null,

    @SerialName("message")
    val message: String
)

@Serializable
data class ContentPart(
    @SerialName("type")
    val type: String,

    @SerialName("text")
    val text: String? = null
)

@Serializable(with = OutputItemSerializer::class)
data class OutputItem(
    val raw: JsonObject
) {
    val type: String
        get() = raw["type"]?.jsonPrimitive?.contentOrNull.orEmpty()

    val id: String
        get() = raw["id"]?.jsonPrimitive?.contentOrNull.orEmpty()

    val callId: String?
        get() = raw["call_id"]?.jsonPrimitive?.contentOrNull

    val name: String?
        get() = raw["name"]?.jsonPrimitive?.contentOrNull

    val arguments: String?
        get() = raw["arguments"]?.jsonPrimitive?.contentOrNull
}

object OutputItemSerializer : KSerializer<OutputItem> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("OutputItem")

    override fun serialize(encoder: Encoder, value: OutputItem) {
        val jsonEncoder = encoder as JsonEncoder
        jsonEncoder.encodeJsonElement(value.raw)
    }

    override fun deserialize(decoder: Decoder): OutputItem {
        val jsonDecoder = decoder as JsonDecoder
        return OutputItem(jsonDecoder.decodeJsonElement().jsonObject)
    }
}

@Serializable
data class SummaryPart(
    @SerialName("type")
    val type: String,

    @SerialName("text")
    val text: String? = null
)
