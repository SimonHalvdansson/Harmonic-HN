package com.simon.harmonichackernews.network

import com.simon.harmonichackernews.data.Comment
import com.simon.harmonichackernews.data.PreparedCommentThread
import com.simon.harmonichackernews.data.PreparedCommentRecord
import com.simon.harmonichackernews.data.PreparedCommentStory
import com.simon.harmonichackernews.data.expandShortenedAnchorText
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.utils.HackerNewsLinks
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.Contextual
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.KSerializer
import kotlinx.serialization.modules.overwriteWith
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.SerialName

/** Platform-neutral result of parsing an Algolia item and its comment tree. */
data class AlgoliaCommentsResponse(
    val comments: MutableList<Comment> = mutableListOf(),
    val title: String = "",
    val points: Int = 0,
    val createdAtEpochSeconds: Int = 0,
    val type: String = "",
    val author: String = "",
    val storyId: Int = 0,
    val parentId: Int = 0,
    val storyTitle: String = "",
    val url: String = "",
    val text: String = "",
    val id: Int = 0,
    val cacheSummary: AlgoliaStorySummary? = null,
) {
    val pollOptionIds: List<Int> get() = cacheSummary?.pollOptionIds.orEmpty()

    internal fun applyPollMetadata(story: Story) {
        if (story.isComment || type == "comment") return
        if (type == "poll") story.isPoll = true
        if (story.pollOptionIds == null && pollOptionIds.isNotEmpty()) {
            story.pollOptionIds = pollOptionIds.toIntArray()
        }
    }

    fun updateStoryInformation(story: Story, oldCommentCount: Int): Boolean {
        cacheSummary?.topLevelCommentIds?.takeIf { it.isNotEmpty() }?.let {
            story.kids = it.toIntArray()
        }
        val changed = story.title.isNullOrEmpty() ||
            title != story.title ||
            points != story.score ||
            oldCommentCount != comments.size + 1

        story.createdAtEpochSeconds = createdAtEpochSeconds
        if (type == "comment") {
            story.title = "Comment by $author"
            story.isLink = false
            story.url = HackerNewsLinks.itemUrl(storyId)
            story.isComment = true
            story.parentId = parentId
            story.rootStoryId = storyId
            story.rootStoryTitle = storyTitle
        } else {
            applyPollMetadata(story)
            story.title = title
            story.isLink = url.isNotEmpty() && url != JSON_NULL_LITERAL
            story.url = if (story.isLink) url else HackerNewsLinks.itemUrl(story.id)
            StoryTextProcessor.applyTitleBadges(story)
        }

        if (text.isNotEmpty() && text != JSON_NULL_LITERAL) {
            story.text = StoryTextProcessor.preprocessHtml(text)
        }
        story.descendants = comments.size
        story.id = id
        story.score = points
        story.by = author
        story.loaded = true
        return changed
    }

    private companion object {
        const val JSON_NULL_LITERAL = "null"
    }
}

/**
 * A display already owned by this load's comments screen. Reuse is deliberately scoped to the
 * same neutral content, ranking and filters; never share these mutable comments across screens.
 */
class AlgoliaCommentsDisplayReuse(
    private val parsed: AlgoliaCommentsResponse,
    topLevelCommentIds: List<Int>,
    filteredUsers: Set<String>,
) {
    private val prepared = parsed.cacheSummary?.preparedThread
    private val ranking = topLevelCommentIds.toList()
    private val filters = filteredUsers.toSet()

    internal fun matching(
        content: PreparedCommentThread,
        topLevelCommentIds: List<Int>,
        filteredUsers: Set<String>,
    ): AlgoliaCommentsResponse? = parsed.takeIf {
        content === prepared && ranking == topLevelCommentIds && filters == filteredUsers
    }
}

/**
 * Parses and prepares Algolia's nested comment response without Android types.
 * The returned shared comments are flattened in display order for direct screen consumption.
 */
class AlgoliaCommentsParser(
    private val json: Json = Json {
        ignoreUnknownKeys = true
        // These payloads use no @JsonNames aliases; avoid an extra lookup for each ignored field.
        useAlternativeNames = false
    },
    private val parsingDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val sourceDigest: (String) -> String = StableHash::sha256Hex,
) {
    /** First display needs prepared text, but only an existing cache needs a hash comparison. */
    suspend fun parseForDisplay(
        response: String,
        topLevelCommentIds: List<Int> = emptyList(),
        filteredUsers: Set<String> = emptySet(),
        cachedThread: PreparedCommentThread? = null,
        reuseDisplay: AlgoliaCommentsDisplayReuse? = null,
    ): AlgoliaCommentsResponse = withContext(parsingDispatcher) {
        if (cachedThread?.isCompatible() == true) {
            parsePrepared(response, topLevelCommentIds, filteredUsers, cachedThread, reuseDisplay)
        } else {
            prepareDecoded(response, "", topLevelCommentIds, coroutineContext)
                .restoreContent(topLevelCommentIds, filteredUsers)
        }
    }

    suspend fun parsePrepared(
        response: String,
        topLevelCommentIds: List<Int> = emptyList(),
        filteredUsers: Set<String> = emptySet(),
        cachedThread: PreparedCommentThread? = null,
        reuseDisplay: AlgoliaCommentsDisplayReuse? = null,
    ): AlgoliaCommentsResponse = withContext(parsingDispatcher) {
        val prepared = prepare(response, topLevelCommentIds, cachedThread)
        // prepare() returns the same object only after checking schema, source hash and ranking.
        // An unchanged screen load can then skip allocating a second mutable comment forest.
        reuseDisplay?.matching(prepared, topLevelCommentIds, filteredUsers)
            ?: prepared.restore(topLevelCommentIds, filteredUsers)
    }

    /** Prepare neutral content once; user filters are applied only when restoring presentation. */
    suspend fun prepare(
        response: String,
        topLevelCommentIds: List<Int> = emptyList(),
        cachedThread: PreparedCommentThread? = null,
    ): PreparedCommentThread = withContext(parsingDispatcher) {
        // Hash on the parsing worker before decoding JSON or preparing HTML. Reuse only neutral
        // content: restore still applies today's ranking/filters and creates fresh mutable models.
        val sourceDigest = sourceDigest(response)
        if (cachedThread != null && cachedThread.sourceDigest == sourceDigest && cachedThread.isCompatible()) {
            return@withContext if (cachedThread.rankedIds == topLevelCommentIds) cachedThread
            else cachedThread.copy(rankedIds = topLevelCommentIds.toList())
        }
        // Keep canonical Algolia root order, allowing later live rankings to reorder whole subtrees.
        prepareDecoded(response, sourceDigest, topLevelCommentIds, coroutineContext)
    }

    /** Decode neutral records directly; mutable comments are allocated only for display. */
    private fun prepareDecoded(
        response: String,
        digest: String,
        rankedIds: List<Int>,
        context: CoroutineContext,
    ): PreparedCommentThread {
        val (item, payload) = decode(response)
        val descendants = item.children.sumOf { 1 + it.descendants }
        val records = ArrayList<PreparedCommentRecord?>(descendants)
        for (node in item.children) appendPreparedComment(node, 0, context, records)
        return PreparedCommentThread(
            schemaVersion = PreparedCommentThread.SCHEMA_VERSION,
            textPreparationVersion = PreparedCommentThread.TEXT_PREPARATION_VERSION,
            sourceDigest = digest,
            story = PreparedCommentStory(
                payload.id, payload.title, payload.points, payload.createdAt, payload.type,
                payload.author, payload.storyId, payload.parentId, payload.storyTitle,
                payload.url, payload.text,
            ),
            comments = records.requireNoNulls(),
            summaryJson = AlgoliaStorySummary(item.metadata, descendants).encode(payload.id),
            rankedIds = rankedIds.toList(),
        )
    }

    private fun appendPreparedComment(
        payload: AlgoliaCommentPayload,
        depth: Int,
        context: CoroutineContext,
        records: MutableList<PreparedCommentRecord?>,
    ) {
        context.ensureActive()
        val rawText = payload.text.trim()
        if (rawText.isEmpty() || rawText.equals(JSON_NULL_LITERAL, ignoreCase = true)) return
        val index = records.size
        // Reserve preorder position, then construct the immutable record once its subtree ends.
        records.add(null)
        val children = payload.orderedChildren()
        for (child in children) appendPreparedComment(child, depth + 1, context, records)
        val html = StoryTextProcessor.preprocessHtml(rawText).orEmpty()
        records[index] = PreparedCommentRecord(
            id = payload.id,
            parentId = payload.parentId,
            author = payload.author.trim(),
            createdAtEpochSeconds = payload.createdAt,
            html = html,
            expandedHtml = expandShortenedAnchorText(html)?.takeUnless { it == html },
            depth = depth,
            childCount = payload.children.size,
            subtreeEndExclusive = records.size,
        )
    }

    // Algolia emits integer IDs/timestamps. Decode them directly, defaulting null to zero.
    // Only string fields use the flexible fallback. Comment integers use the same directly
    // bound serializer in both decoders; unsupported numeric forms follow decodeInt semantics.
    private val fastJson = Json(json) {
        isLenient = false
        serializersModule = json.serializersModule.overwriteWith(SerializersModule {
            contextual(String::class, NullableDefaultStringSerializer)
        })
    }
    private val flexibleJson = Json(json) {
        serializersModule = json.serializersModule.overwriteWith(SerializersModule {
            contextual(String::class, FlexibleStringSerializer)
        })
    }

    suspend fun parse(
        response: String?,
        topLevelCommentIds: List<Int> = emptyList(),
        filteredUsers: Set<String> = emptySet(),
    ): AlgoliaCommentsResponse = withContext(parsingDispatcher) {
        val (item, payload) = decode(response)

        val normalizedFilteredUsers = buildSet(filteredUsers.size) {
            for (user in filteredUsers) {
                val trimmed = user.trim()
                if (trimmed.isNotEmpty()) add(trimmed)
            }
        }
        val topLevelComments = if (topLevelCommentIds.isNotEmpty() && item.children.size > 1) {
            val priorityById = mutableMapOf<Int, Int>()
            topLevelCommentIds.forEachIndexed { index, id ->
                if (id !in priorityById) priorityById[id] = index
            }
            item.children.sortedBy { node ->
                priorityById[node.id] ?: topLevelCommentIds.size
            }
        } else item.children

        val descendants = item.children.sumOf { 1 + it.descendants }
        val flattenedComments = ArrayList<Comment>(descendants)
        for (node in topLevelComments) {
            appendComment(node, 0, normalizedFilteredUsers, coroutineContext, flattenedComments)
        }
        AlgoliaCommentsResponse(
            comments = flattenedComments,
            title = payload.title,
            points = payload.points,
            createdAtEpochSeconds = payload.createdAt,
            type = payload.type,
            author = payload.author,
            storyId = payload.storyId,
            parentId = payload.parentId,
            storyTitle = payload.storyTitle,
            url = payload.url,
            text = payload.text,
            id = payload.id,
            cacheSummary = AlgoliaStorySummary(item.metadata, descendants, topLevelCommentIds.toList()),
        )
    }

    private fun decode(response: String?): Pair<AlgoliaItem<List<AlgoliaCommentPayload>>, AlgoliaCommentsPayload> = try {
        val item = try {
            fastJson.decodeFromString(itemSerializer, response.orEmpty())
        } catch (_: IllegalArgumentException) {
            flexibleJson.decodeFromString(itemSerializer, response.orEmpty())
        }
        item to json.decodeFromJsonElement<AlgoliaCommentsPayload>(item.metadata.toJsonElement())
    } catch (error: SerializationException) {
        throw ApiDecodingException("Invalid Algolia comments JSON", error)
    } catch (error: IllegalArgumentException) {
        throw ApiDecodingException("Invalid Algolia comments JSON", error)
    }

    private fun appendComment(
        payload: AlgoliaCommentPayload,
        depth: Int,
        filteredUsers: Set<String>,
        context: CoroutineContext,
        destination: MutableList<Comment>,
    ) {
        context.ensureActive()
        val rawText = payload.text.trim()
        val author = payload.author.trim()
        if (rawText.isEmpty() || rawText.equals(JSON_NULL_LITERAL, ignoreCase = true)) return
        if (filteredUsers.isNotEmpty() && author in filteredUsers) return

        destination.add(Comment().also { comment ->
            comment.id = payload.id
            comment.parent = payload.parentId
            comment.by = author
            comment.text = StoryTextProcessor.preprocessHtml(rawText)
            comment.time = payload.createdAt
            comment.expanded = true
            comment.depth = depth
            comment.children = payload.children.size
        })
        val children = payload.orderedChildren()
        for (child in children) appendComment(child, depth + 1, filteredUsers, context, destination)
    }

    private companion object {
        const val JSON_NULL_LITERAL = "null"
        val itemSerializer = AlgoliaItemSerializer(ListSerializer(AlgoliaCommentPayload.serializer()), emptyList())
    }
}

@Serializable
private data class AlgoliaCommentsPayload(
    @Serializable(with = FlexibleStringSerializer::class)
    val title: String = "",
    @Serializable(with = FlexibleIntSerializer::class)
    val points: Int = 0,
    @SerialName("created_at_i")
    @Serializable(with = FlexibleIntSerializer::class)
    val createdAt: Int = 0,
    @Serializable(with = FlexibleStringSerializer::class)
    val type: String = "",
    @Serializable(with = FlexibleStringSerializer::class)
    val author: String = "",
    @SerialName("story_id")
    @Serializable(with = FlexibleIntSerializer::class)
    val storyId: Int = 0,
    @SerialName("parent_id")
    @Serializable(with = FlexibleIntSerializer::class)
    val parentId: Int = 0,
    @SerialName("story_title")
    @Serializable(with = FlexibleStringSerializer::class)
    val storyTitle: String = "",
    @Serializable(with = FlexibleStringSerializer::class)
    val url: String = "",
    @Serializable(with = FlexibleStringSerializer::class)
    val text: String = "",
    @Serializable(with = FlexibleIntSerializer::class)
    val id: Int = 0,
)

@Serializable
private data class AlgoliaCommentPayload(
    @Contextual
    val text: String = "",
    @Contextual
    val author: String = "",
    @SerialName("parent_id")
    @Serializable(with = NullableDefaultIntSerializer::class)
    val parentId: Int = 0,
    @SerialName("created_at_i")
    @Serializable(with = NullableDefaultIntSerializer::class)
    val createdAt: Int = 0,
    @Serializable(with = NullableDefaultIntSerializer::class)
    val id: Int = 0,
    val children: List<AlgoliaCommentPayload> = emptyList(),
) {
    val descendants: Int = children.sumOf { 1 + it.descendants }

    fun orderedChildren(): List<AlgoliaCommentPayload> {
        // Leaf siblings (and already-ranked replies) need no copied list or stable sort.
        for (index in 1 until children.size) {
            if (children[index - 1].children.size < children[index].children.size) {
                return children.sortedByDescending { it.children.size }
            }
        }
        return children
    }
}

@OptIn(ExperimentalSerializationApi::class)
private object NullableDefaultIntSerializer : KSerializer<Int> {
    override val descriptor = Int.serializer().nullable.descriptor
    override fun deserialize(decoder: Decoder): Int {
        if (decoder.decodeNotNullMark()) return decoder.decodeInt()
        decoder.decodeNull()
        return 0
    }
    override fun serialize(encoder: Encoder, value: Int) = encoder.encodeInt(value)
}

private object NullableDefaultStringSerializer : KSerializer<String> {
    private val nullableSerializer = String.serializer().nullable
    override val descriptor = nullableSerializer.descriptor
    override fun deserialize(decoder: Decoder): String =
        decoder.decodeSerializableValue(nullableSerializer).orEmpty()
    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

private object FlexibleStringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        val primitive = jsonDecoder.decodeJsonElement() as? JsonPrimitive ?: return ""
        return if (primitive.isString || primitive.doubleOrNull != null) primitive.content else ""
    }

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)
}

private object FlexibleIntSerializer : KSerializer<Int> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleInt", PrimitiveKind.INT)

    override fun deserialize(decoder: Decoder): Int {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeInt()
        val primitive = jsonDecoder.decodeJsonElement() as? JsonPrimitive ?: return 0
        // Ordinary integers need no second JSON lexer. Preserve the existing exponent/decimal
        // handling below, and the stricter conversion of quoted numeric strings.
        val integer = primitive.content.toIntOrNull()
        if (primitive.isString) return integer ?: 0
        if (integer != null) return integer
        primitive.intOrNull?.let { return it }
        val doubleValue = primitive.doubleOrNull ?: return 0
        val intValue = doubleValue.toInt()
        return if (intValue.toDouble() == doubleValue) intValue else 0
    }

    override fun serialize(encoder: Encoder, value: Int) = encoder.encodeInt(value)
}
