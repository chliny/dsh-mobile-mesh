package dev.dsh.mobile.mesh.core.session

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Folds raw [SessionEventEnvelope]s into a [ConversationSnapshot].
 * Mirrors the harness web client's conversation assembly at the level a
 * mobile renderer needs:
 *
 *  - assistant streaming: `assistant/chunk` deltas merge per block index;
 *    `block-end` carries the assembled block; `assistant/message` is the
 *    commit point (and authoritative when no chunks were seen). Since harness
 *    0.1.3 those deltas are not durable events at all — they are the transient
 *    rows of the open attempt (`AssistantLiveState`), handed to [fold] beside the
 *    durable window and rendered as one provisional, `streaming` message until
 *    the settlement lands.
 *  - `assistant/attempt` is a model attempt that committed no surface message
 *    (failed, retried, cancelled before any text); it is log-only here.
 *  - interruption: harness 0.1.0-rc.8 marks a cancelled turn's finalized prefix
 *    on the `assistant/message` itself, and that wins; a `turn/end` whose reason
 *    kind is `interrupted`/`aborted`/`error` marks the turn's assistant node
 *    otherwise, which is all an rc.7 host gives.
 *  - unknown event types become [OtherNode] (merge-extensible contract).
 *
 * The fold is pure: same events → same snapshot.
 */
private fun JsonObject.primitiveText(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject.primitiveInt(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull
private fun JsonObject.primitiveBoolean(key: String): Boolean? = (get(key) as? JsonPrimitive)?.booleanOrNull
private fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun jsonObject(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

private fun replyQuestions(value: JsonObject?): List<QuestionReplyQuestion>? {
    val array = value?.get("questions") as? JsonArray ?: return null
    if (array.isEmpty()) return null
    val questions = array.map { item ->
        val obj = item as? JsonObject ?: return null
        if ((obj["intent"] as? JsonObject)?.string("kind") == "plan-review") return null
        QuestionReplyQuestion(obj.string("id") ?: return null, obj.string("question") ?: return null, obj.string("header"))
    }
    return questions.takeIf { list -> list.map { it.id }.toSet().size == list.size }
}

private fun replyAnswers(value: JsonObject?, questions: List<QuestionReplyQuestion>): List<QuestionReplyAnswer>? {
    val array = value?.get("answers") as? JsonArray ?: return null
    if (array.size != questions.size) return null
    val ids = questions.map { it.id }.toMutableSet()
    return array.map { item ->
        val obj = item as? JsonObject ?: return null
        val id = obj.string("id") ?: return null
        if (!ids.remove(id)) return null
        val selected = obj["selected"] as? JsonArray ?: return null
        val choices = selected.map { (it as? JsonPrimitive)?.takeIf { choice -> choice.isString }?.content ?: return null }
        if (obj.containsKey("custom") && obj.string("custom") == null) return null
        QuestionReplyAnswer(id, choices, obj.string("custom"))
    }
}

/** Late replies use the same question filtering as immediate tool results. */
private fun lateReplyPairs(text: String): Pair<List<QuestionReplyQuestion>, List<QuestionReplyAnswer>>? {
    val value = jsonObject(text) ?: return null
    // Reuse the immediate path's schema/plan-review filtering. An unparseable answered payload must
    // not fall through to a generic context row that exposes its serialized JSON to the user.
    val questions = replyQuestions(value) ?: return null
    val questionIds = questions.mapTo(mutableSetOf()) { it.id }
    val answers = (value["answers"] as? JsonArray).orEmpty().mapNotNull { item ->
        val obj = item as? JsonObject ?: return@mapNotNull null
        val id = obj.string("id") ?: return@mapNotNull null
        if (id !in questionIds) return@mapNotNull null
        val selected = obj["selected"] as? JsonArray ?: return@mapNotNull null
        QuestionReplyAnswer(
            id,
            selected.mapNotNull { (it as? JsonPrimitive)?.takeIf { choice -> choice.isString }?.content },
            obj.string("custom"),
        )
    }
    return questions to answers
}

private fun retryFailureText(data: JsonObject?): String? = data?.let { obj ->
    val failure = obj["failure"]
    if (failure is JsonObject) {
        val status = failure.primitiveText("status")
        val raw = JsonObject(failure.filterKeys { it != "status" }).toString()
        return@let if (status.isNullOrBlank()) raw else "$status: $raw"
    }
    sequenceOf("message", "error", "reason", "detail")
        .mapNotNull { key -> obj.primitiveText(key) }
        .firstOrNull { it.isNotBlank() }
}

private fun compactionId(data: JsonElement): String? =
    (data as? JsonObject)?.primitiveText("compactionId")

private fun mergeCompactionData(previous: JsonElement, current: JsonElement): JsonElement {
    val old = previous as? JsonObject ?: return current
    val now = current as? JsonObject ?: return current
    val summary = now["summary"] ?: old["summary"]
    return kotlinx.serialization.json.buildJsonObject {
        old.forEach { (key, value) -> put(key, value) }
        now.forEach { (key, value) -> put(key, value) }
        if (summary != null) put("summary", summary)
    }
}

private fun retryMaxAttempts(data: JsonObject): Int = sequenceOf("maxAttempts", "maxRetries", "limit")
    .mapNotNull { key -> (data[key] as? JsonPrimitive)?.intOrNull }
    .firstOrNull { it > 0 }
    ?: 20

private fun sameRetryChain(previous: RetryNode, current: JsonObject?): Boolean {
    val previousId = (previous.data as? JsonObject)?.primitiveText("retryId")
    val currentId = current?.primitiveText("retryId")
    return previousId != null && currentId != null && previousId == currentId
}

class EventFold(private val sessionId: String) {

    /**
     * Fold the durable [events] and then the [transient] chunks of the attempt being written.
     *
     * Transient rows come last regardless of their own `seq`, which is only a position within
     * the attempt: they never advance the snapshot's cursor and never count as a gap.
     */
    fun fold(events: List<SessionEventEnvelope>, transient: List<SessionEventEnvelope> = emptyList()): ConversationSnapshot {
        val state = FoldState(sessionId)
        events.forEach { state.apply(it) }
        transient.forEach { state.applyTransient(it) }
        return state.snapshot()
    }

    /**
     * Incremental folding with the snapshot as the accumulator.
     * Streaming callers keep the previous snapshot and re-render on change.
     */
    class Incremental(initial: ConversationSnapshot, private val sessionId: String) {
        private val state = FoldState(sessionId)
        private var folded: Long = initial.lastSeq.coerceAtLeast(-1)

        init {
            // Seed the fold from the snapshot's nodes (rebuild buffers from scratch). A provisional
            // streaming node is not durable and would otherwise be re-added as though it were.
            state.blank = initial.blank
            initial.nodes.filterNot { it is AssistantMessageNode && it.streaming }.forEach { node ->
                val index = state.nodes.size
                state.nodes.add(node)
                if (node is ToolCallNode && node.name == "ask_user_question") {
                    replyQuestions(jsonObject(node.arguments))?.let { state.questionCalls[node.callId] = it }
                }
                if (node is OtherNode && node.type == "tool/ptc-dispatch-start") {
                    val data = node.data as? JsonObject
                    if (data?.string("name") == "ask_user_question") {
                        val callId = data.string("subCallId")
                        val questions = replyQuestions(data["arguments"] as? JsonObject)
                        if (callId != null && questions != null) state.questionCalls[callId] = questions
                    }
                }
                if (node is QuestionReplyNode) state.completedQuestionReplyCalls.add(node.callId)
                if (node is AssistantMessageNode) {
                    node.turn?.let { turn ->
                        state.assistantSeqs.add(node.seq)
                        state.assistantIndexByTurn[turn] = index
                        if (node.interrupted) state.interruptedTurns.add(turn)
                    }
                }
                // A projected checkpoint repeats the compaction ID but is a separate transcript
                // marker, not the lifecycle row that later compaction events should update.
                if (node is CompactionNode && node.kind != "checkpoint") {
                    compactionId(node.data)?.let { state.compactionNodeById[it] = index }
                }
            }
            state.running = initial.running
            state.hasMore = initial.hasMore
            state.lastSeq = initial.lastSeq
        }

        fun apply(event: SessionEventEnvelope): ConversationSnapshot? {
            if (event.seq <= folded) return null // duplicate or already-folded
            state.apply(event)
            folded = event.seq
            return state.snapshot()
        }

        fun snapshot(): ConversationSnapshot = state.snapshot()
    }
}

private class FoldState(private val sessionId: String) {
    val nodes = mutableListOf<ChatNode>()
    var blank = true
    var running = false
    var hasMore = false
    var lastSeq = -1L

    /** Open assistant per (turn, step), built from chunk deltas. */
    private data class OpenAssistant(
        val turn: Int,
        val step: Int,
        val blocks: MutableList<MutableChatBlockAccumulator> = mutableListOf(),
    )

    private class MutableChatBlockAccumulator {
        var kind: String = "unknown"
        var text = StringBuilder()
        var toolCallId: String? = null
        var toolName: String? = null
        var arguments = StringBuilder()
        var raw: JsonElement? = null
    }

    private val openByKey = linkedMapOf<String, OpenAssistant>()
    val questionCalls = mutableMapOf<String, List<QuestionReplyQuestion>>()
    val completedQuestionReplyCalls = mutableSetOf<String>()

    private fun addQuestionReply(
        event: SessionEventEnvelope,
        callId: String,
        questions: List<QuestionReplyQuestion>,
        answers: List<QuestionReplyAnswer>,
        text: String,
    ) {
        if (completedQuestionReplyCalls.add(callId)) {
            nodes.add(QuestionReplyNode(event.seq, callId, questions, answers, text))
        }
    }

    private fun addQuestionResult(event: SessionEventEnvelope, callId: String?, content: JsonElement?, isError: Boolean): Boolean {
        val questions = callId?.let(questionCalls::get) ?: return false
        if (callId in completedQuestionReplyCalls) {
            questionCalls.remove(callId)
            return true
        }
        if (isError) {
            // An errored result is terminal for this call. A pending result is not: the same call id
            // may later receive the user's final answer in another result event.
            questionCalls.remove(callId)
            return false
        }
        val blocks = content as? JsonArray ?: return false
        if (blocks.size != 1) return false
        val text = (blocks.single() as? JsonObject)?.takeIf { it.string("type") == "text" }?.string("text") ?: return false
        val value = jsonObject(text) ?: return false
        if (value.primitiveBoolean("pending") == true) return false
        val answers = replyAnswers(value, questions) ?: return false
        questionCalls.remove(callId)
        addQuestionReply(event, callId, questions, answers, text)
        return true
    }
    val compactionNodeById = mutableMapOf<String, Int>()
    /** Constant-time duplicate settlement guard and last assistant index per turn. */
    val assistantSeqs = HashSet<Long>()
    val assistantIndexByTurn = HashMap<Int, Int>()
    val interruptedTurns = HashSet<Int>()

    fun snapshot(): ConversationSnapshot = ConversationSnapshot(
        sessionId = sessionId,
        nodes = nodes + provisionalNodes(),
        running = running,
        blank = blank,
        hasMore = hasMore,
        lastSeq = lastSeq,
        gap = false,
    )

    /**
     * One provisional message per open attempt with something to show, after every durable node.
     *
     * Sequence numbers are minted past the durable cursor so the transcript keeps its order and
     * a renderer can tell the node is the newest thing on screen. They are not stable across
     * folds and nothing may key on them.
     */
    private fun provisionalNodes(): List<ChatNode> {
        var next = lastSeq + 1
        return openByKey.values.mapNotNull { open ->
            val blocks = commit(open).filter { it.hasContent() }
            if (blocks.isEmpty()) return@mapNotNull null
            AssistantMessageNode(
                seq = next++,
                messageId = null,
                turn = open.turn,
                step = open.step,
                blocks = blocks,
                streaming = true,
            )
        }
    }

    private fun ChatBlock.hasContent(): Boolean = when (kind) {
        "text", "reasoning" -> !text.isNullOrEmpty()
        "tool-call" -> !argumentsJson.isNullOrEmpty() || !toolName.isNullOrEmpty()
        else -> raw != null
    }

    /** Apply one transient chunk of the attempt being written. Never moves the cursor. */
    fun applyTransient(event: SessionEventEnvelope) {
        if (event.type != "assistant/chunk") return
        val data = event.data as? JsonObject ?: return
        val turn = if ("turn" in data) (data["turn"] as? JsonPrimitive)?.intOrNull ?: return else 0
        val step = if ("step" in data) (data["step"] as? JsonPrimitive)?.intOrNull ?: return else 0
        val chunk = data["chunk"] as? JsonObject ?: return
        mergeChunk(turn, step, chunk)
    }

    fun apply(event: SessionEventEnvelope) {
        lastSeq = maxOf(lastSeq, event.seq)
        val data = event.data
        // Format-compatible unknown events remain visible, but known events that require named
        // fields cannot be folded from a primitive or array. Skip only that malformed row.
        if (event.type in OBJECT_DATA_EVENTS && data !is JsonObject) return
        when (event.type) {
            "turn/start" -> {
                val turn = data.jsonObject.primitiveInt("turn") ?: 0
                nodes.add(TurnStartNode(event.seq, turn))
                running = true
            }

            "turn/end" -> {
                val turn = data.jsonObject.primitiveInt("turn") ?: 0
                val reason = data.jsonObject["reason"] as? JsonObject
                val kind = reason?.primitiveText("kind") ?: "completed"
                nodes.add(TurnEndNode(event.seq, turn, kind, reason?.get("reason")))
                if (kind == "interrupted" || kind == "aborted" || kind == "error") {
                    markInterrupted(turn)
                }
                running = false
            }

            "user/message" -> {
                blank = false
                val messageId = data.jsonObject.primitiveText("id")
                val source = data.jsonObject["source"] as? JsonObject
                val sourceKind = source?.primitiveText("kind")
                val blocks = parseBlocks(data.jsonObject["content"])
                val compactionCheckpointId = if (sourceKind == "compact-checkpoint") {
                    source?.primitiveText("compactionId")
                } else null
                if (sourceKind == "user-question-reply" && source?.string("outcome") == "answered") {
                    val callId = source.string("callId")
                    if (callId != null) {
                        val text = blocks.firstOrNull { it.kind == "text" }?.text.orEmpty()
                        // A late user/message is an alternate representation of the same answer,
                        // not an additional one. If a final tool result already created the bubble,
                        // keep just that node. Also consume the registration before returning so a
                        // later duplicate tool result cannot re-add it.
                        val reply = lateReplyPairs(text)
                        questionCalls.remove(callId)
                        if (reply != null) {
                            addQuestionReply(event, callId, reply.first, reply.second, text)
                        }
                        return
                    }
                    // Never expose an answered question's serialized transport payload as generic
                    // model context merely because its correlation id was malformed or absent.
                    return
                }
                if (compactionCheckpointId != null) {
                    val lifecycle = compactionNodeById[compactionCheckpointId]
                        ?.let { nodes.getOrNull(it) as? CompactionNode }
                    val lifecycleData = lifecycle?.data as? JsonObject
                    val checkpointSummary = lifecycleData?.get("summary") ?: data.jsonObject["content"]
                    val checkpointData = kotlinx.serialization.json.buildJsonObject {
                        lifecycleData?.forEach { (key, value) -> put(key, value) }
                        put("summary", checkpointSummary ?: kotlinx.serialization.json.JsonArray(emptyList()))
                        put("checkpoint", data)
                    }
                    nodes.add(CompactionNode(event.seq, "checkpoint", checkpointData))
                }
                // Checkpoint messages are logged as ordinary surface rows in the journal, but the
                // transcript renders their summary through the correlated CompactionNode above.
                if (compactionCheckpointId == null) {
                    // The harness gives injected model context the `user/message` event type and the
                    // model-facing `user` role, but its source preserves who authored it. Keep source
                    // `user` messages on the user-bubble path; absent provenance remains backward-
                    // compatible with older host logs.
                    nodes.add(
                        if (sourceKind == null || sourceKind == "user") {
                            UserMessageNode(event.seq, messageId, blocks, sourceKind)
                        } else {
                            ContextMessageNode(event.seq, messageId, blocks, sourceKind)
                        },
                    )
                }
            }

            // Durable agent-session changes are developer-role model context. Their payload is
            // nested under `message` (unlike user/message); show its actual content in the
            // existing context disclosure, never a generic event label or a user bubble.
            "developer/message" -> {
                val message = (data as? JsonObject)?.get("message") as? JsonObject
                val blocks = parseBlocks(message?.get("content"))
                if (blocks.isNotEmpty()) {
                    blank = false
                    nodes.add(ContextMessageNode(
                        event.seq,
                        message?.primitiveText("id"),
                        blocks,
                        "developer",
                    ))
                }
            }

            // System prompts are model context, not user transcript content. The web client owns
            // them with a dedicated prompt presentation, so do not let the generic fallback turn
            // them into a user message here.
            "system/message" -> Unit

            // Durable through harness 0.1.2; a live-only transient row since 0.1.3. Either way it
            // is merged into the open attempt for its (turn, step) and shown as provisional text.
            "assistant/chunk" -> {
                val turn = data.jsonObject.primitiveInt("turn") ?: 0
                val step = data.jsonObject.primitiveInt("step") ?: 0
                val chunk = data.jsonObject["chunk"] as? JsonObject ?: return
                mergeChunk(turn, step, chunk)
            }

            "assistant/message" -> {
                val turn = data.jsonObject.primitiveInt("turn") ?: 0
                val step = data.jsonObject.primitiveInt("step") ?: 0
                val message = data.jsonObject["message"] as? JsonObject
                val messageId = message?.primitiveText("id")
                val usage = data.jsonObject["usage"]
                // Harness 0.1.0-rc.8 finalises a cancelled turn's delivered prefix as an ordinary
                // `assistant/message` carrying this marker, which is authoritative. Before rc.8
                // the host appended nothing at all and the prefix was simply lost, so the absence
                // of the key is not "not interrupted" — see markInterrupted.
                val interrupted = data.jsonObject.primitiveBoolean("interrupted") ?: false
                val key = key(turn, step)
                val open = openByKey[key]
                // The settlement's assembled message is the model-visible truth. Chunks seen for
                // the same step only stand in when the message carries no content of its own,
                // which is how a 0.1.2 host reported a stream that ended without a message.
                val fromMessage = parseBlocks(message?.get("content"))
                val blocks = when {
                    fromMessage.isNotEmpty() -> fromMessage
                    open != null && open.blocks.isNotEmpty() -> commit(open)
                    else -> fromMessage
                }
                openByKey.remove(key)
                if (assistantSeqs.add(event.seq)) {
                    val index = nodes.size
                    nodes.add(AssistantMessageNode(event.seq, messageId, turn, step, blocks, usage, interrupted))
                    assistantIndexByTurn[turn] = index
                    if (interrupted) interruptedTurns.add(turn)
                }
            }

            // A model attempt that committed no surface message: a retried provider failure, an
            // attempt cancelled before any text, a stream error. The embedded stream is replay
            // data, not something a transcript shows; but it does close the open attempt for that
            // step, so any provisional rows for it are retired here.
            "assistant/attempt" -> {
                val turn = data.jsonObject.primitiveInt("turn") ?: 0
                val step = data.jsonObject.primitiveInt("step") ?: 0
                openByKey.remove(key(turn, step))
            }

            "tool/call" -> {
                val callId = data.jsonObject.primitiveText("callId") ?: ""
                val name = data.jsonObject.primitiveText("name") ?: "tool"
                val args = data.jsonObject.primitiveText("arguments") ?: ""
                val turn = data.jsonObject.primitiveInt("turn") ?: 0
                val step = data.jsonObject.primitiveInt("step") ?: 0
                nodes.add(ToolCallNode(event.seq, callId, name, args, turn, step))
                if (name == "ask_user_question") {
                    replyQuestions(jsonObject(args))?.let { questionCalls[callId] = it }
                }
            }

            "tool/ptc-dispatch-start" -> {
                nodes.add(OtherNode(event.seq, event.type, data))
                if (data.jsonObject.string("name") == "ask_user_question") {
                    val callId = data.jsonObject.string("subCallId")
                    val questions = replyQuestions(data.jsonObject["arguments"] as? JsonObject)
                    if (callId != null && questions != null) questionCalls[callId] = questions
                }
            }

            "tool/ptc-dispatch" -> {
                val isQuestionCall = data.jsonObject.string("name") == "ask_user_question"
                val callId = data.jsonObject.string("subCallId")
                // A bounded history page can begin after the dispatch-start event. The terminal
                // PTC record carries the submitted arguments too, so rebuild only a missing call
                // registration before folding its answer.
                if (isQuestionCall && callId != null && callId !in questionCalls) {
                    replyQuestions(data.jsonObject["arguments"] as? JsonObject)?.let { questionCalls[callId] = it }
                }
                val questionReplyHandled = isQuestionCall && addQuestionResult(
                    event,
                    callId,
                    data.jsonObject["content"],
                    data.jsonObject.primitiveBoolean("isError") == true,
                )
                if (!questionReplyHandled) nodes.add(OtherNode(event.seq, event.type, data))
            }

            "workspace/changes" -> {
                val turn = data.jsonObject.primitiveInt("turn") ?: return
                nodes.add(ChangesNode(event.seq, turn))
            }

            "deliverables/presented" -> {
                val turn = data.jsonObject.primitiveInt("turn") ?: 0
                val files = (data.jsonObject["files"] as? JsonArray).orEmpty()
                    .mapNotNull { file ->
                        val fileObject = file as? JsonObject ?: return@mapNotNull null
                        val path = fileObject.primitiveText("path")?.takeIf { it.isNotEmpty() }
                            ?: return@mapNotNull null
                        PresentedFile(path, fileObject.primitiveText("description"))
                    }
                    .distinctBy { it.path }
                if (files.isNotEmpty()) nodes.add(PresentedFilesNode(event.seq, turn, files))
            }

            "tool/result" -> {
                val message = data.jsonObject["message"] as? JsonObject
                val messageContent = message?.get("content") as? JsonArray
                val resultBlock = messageContent
                    ?.firstOrNull { it is JsonObject && it.primitiveText("type") == "tool-result" }
                    as? JsonObject
                // V3 stored a nested tool-result content block; V4 uses a native tool-role message
                // whose toolCallId and isError fields sit beside its unwrapped content.
                val content = resultBlock?.get("content") ?: message?.get("content")
                val toolCallId = message?.primitiveText("toolCallId")
                    ?: resultBlock?.primitiveText("toolCallId")
                    ?: (messageContent?.firstOrNull() as? JsonObject)?.primitiveText("toolCallId")
                val isError = (message?.get("isError") as? JsonPrimitive)?.booleanOrNull
                    ?: (resultBlock?.get("isError") as? JsonPrimitive)?.booleanOrNull
                    ?: false
                val turn = data.jsonObject.primitiveInt("turn") ?: 0
                val step = data.jsonObject.primitiveInt("step") ?: 0
                nodes.add(ToolResultNode(event.seq, toolCallId.orEmpty(), content, isError, turn, step, data.jsonObject["meta"]))
                val callId = (message?.get("source") as? JsonObject)?.string("callId") ?: toolCallId
                addQuestionResult(event, callId, content, isError)
            }

            "todo/write" -> nodes.add(TodoNode(event.seq, data.jsonObject["todos"] ?: data))

            "goal/change" -> nodes.add(GoalNode(event.seq, data))

            "plan/mode" -> nodes.add(PlanModeNode(event.seq, data.jsonObject.primitiveBoolean("active") ?: false))

            "compaction/start", "compaction/end", "compaction/prune", "compaction/summary" -> {
                val id = compactionId(data)
                // Legacy ID-less compactions can coalesce with one another, but a model-free
                // prune has no compactionId by contract and must not overwrite an identified
                // summary/start/end (even if that is the most recent compaction row).
                val index = if (event.type == "compaction/prune") {
                    -1
                } else {
                    id?.let { compactionNodeById[it] }
                        ?: nodes.indexOfLast {
                            it is CompactionNode && it.kind != "compaction/prune" && compactionId(it.data) == id
                        }
                }
                if (index >= 0) {
                    val previous = nodes[index] as CompactionNode
                    nodes[index] = previous.copy(
                        seq = event.seq,
                        kind = event.type,
                        data = mergeCompactionData(previous.data, data),
                    )
                    if (id != null) compactionNodeById[id] = index
                } else {
                    val newIndex = nodes.size
                    nodes.add(CompactionNode(event.seq, event.type, data))
                    if (id != null) compactionNodeById[id] = newIndex
                }
            }

            "llm/retry" -> {
                val obj = data as? JsonObject
                val failure = retryFailureText(obj)
                val maxAttempts = obj?.let { retryMaxAttempts(it) } ?: 20
                val previous = nodes.lastOrNull() as? RetryNode
                if (previous != null && sameRetryChain(previous, obj)) {
                    nodes[nodes.lastIndex] = previous.copy(
                        seq = event.seq,
                        kind = event.type,
                        data = data,
                        attempts = previous.attempts + 1,
                        maxAttempts = maxAttempts,
                        failures = (previous.failures + listOfNotNull(failure)).distinct(),
                    )
                } else {
                    nodes.add(RetryNode(event.seq, event.type, data, maxAttempts = maxAttempts, failures = listOfNotNull(failure)))
                }
            }

            "llm/retry-started" -> Unit

            "command/run", "command/done" -> nodes.add(CommandNode(event.seq, event.type, data))

            "session/title" -> {
                val title = data.jsonObject.primitiveText("title") ?: return
                nodes.add(TitleNode(event.seq, title))
            }

            "tool-workflow/run-start", "tool-workflow/run-end", "tool-workflow/agent-start", "tool-workflow/agent-end" ->
                nodes.add(WorkflowNode(event.seq, event.type, data))

            "subagent/descriptor" -> nodes.add(SubagentNode(event.seq, data))

            "request/header", "request/context", "session/end-seed", "approval/asked", "approval/decided",
            "approval/policy", "permission/preset", "sandbox/mode", "schedule/change", "feedback/record",
            "hook/invoked", "hook/result", "agent-preset/selected", "agent/inbox/spliced",
            "job/registered", "job/settled",
            // Host-owned directory-grant metadata; never part of the model transcript.
            "environment/change",
            "tool/code-dispatch", "tool/code-dispatch-start", "web/deepseek-search-llm-request",
            "session/title-llm-request",
            -> {
                // Log-only metadata: not chat-renderable; deliberately skipped.
            }

            else -> nodes.add(OtherNode(event.seq, event.type, data))
        }
    }

    private fun key(turn: Int, step: Int) = "$turn.$step"

    private fun mergeChunk(turn: Int, step: Int, chunk: JsonObject) {
        val type = (chunk["type"] as? JsonPrimitive)?.contentOrNull ?: return
        // Usage, finish, and future metadata chunks do not address a content block. Creating an
        // accumulator for them would leave a phantom `unknown` block that can hide the complete
        // content carried by a following non-streamed assistant/message event.
        if (type !in BLOCK_CHUNK_TYPES) return
        val rawIndex = chunk["index"]
        val index = if (rawIndex == null) 0 else (rawIndex as? JsonPrimitive)?.intOrNull ?: return
        // Live chunks are provisional presentation. A corrupt index must not allocate an
        // unbounded number of empty blocks or crash the entire conversation fold.
        if (index !in 0..MAX_STREAM_BLOCK_INDEX) return
        val open = openByKey.getOrPut(key(turn, step)) { OpenAssistant(turn, step) }
        while (open.blocks.size <= index) open.blocks.add(MutableChatBlockAccumulator())
        val acc = open.blocks[index]
        when (type) {
            "block-start" -> acc.kind = (chunk["blockType"] as? JsonPrimitive)?.contentOrNull ?: "unknown"
            "text-delta" -> {
                if (acc.kind == "unknown") acc.kind = "text"
                acc.text.append((chunk["text"] as? JsonPrimitive)?.contentOrNull ?: "")
            }
            "reasoning-delta" -> {
                acc.kind = "reasoning"
                acc.text.append((chunk["text"] as? JsonPrimitive)?.contentOrNull ?: "")
            }
            "tool-call-delta" -> {
                acc.kind = "tool-call"
                (chunk["id"] as? JsonPrimitive)?.contentOrNull?.let { acc.toolCallId = it }
                (chunk["name"] as? JsonPrimitive)?.contentOrNull?.let { acc.toolName = it }
                acc.arguments.append((chunk["argumentsDelta"] as? JsonPrimitive)?.contentOrNull ?: "")
            }
            "block-end" -> acc.raw = chunk["block"]
            else -> Unit
        }
    }

    private companion object {
        const val MAX_STREAM_BLOCK_INDEX = 1023
        val OBJECT_DATA_EVENTS = setOf(
            "turn/start", "turn/end", "user/message", "assistant/chunk", "assistant/message",
            "assistant/attempt", "tool/call", "tool/result", "tool/ptc-dispatch-start", "tool/ptc-dispatch", "workspace/changes",
            "deliverables/presented", "todo/write", "plan/mode", "session/title",
        )
        val BLOCK_CHUNK_TYPES = setOf(
            "block-start",
            "text-delta",
            "reasoning-delta",
            "tool-call-delta",
            "block-end",
        )
    }

    private fun commit(open: OpenAssistant): List<ChatBlock> = open.blocks.map { acc ->
        val assembled = acc.raw as? JsonObject
        when {
            acc.kind == "text" || acc.kind == "reasoning" -> ChatBlock(
                kind = acc.kind,
                text = assembled?.primitiveText("text") ?: acc.text.toString(),
                raw = acc.raw,
            )
            acc.kind == "tool-call" -> ChatBlock(
                kind = "tool-call",
                toolCallId = assembled?.primitiveText("id") ?: acc.toolCallId,
                toolName = assembled?.primitiveText("name") ?: acc.toolName,
                argumentsJson = assembled?.primitiveText("arguments") ?: acc.arguments.toString(),
                raw = acc.raw,
            )
            else -> ChatBlock(
                kind = assembled?.primitiveText("type") ?: acc.kind,
                text = assembled?.primitiveText("text"),
                toolCallId = assembled?.primitiveText("id") ?: acc.toolCallId,
                toolName = assembled?.primitiveText("name") ?: acc.toolName,
                argumentsJson = assembled?.primitiveText("arguments") ?: acc.arguments.toString(),
                raw = acc.raw,
            )
        }
    }

    private fun parseBlocks(content: JsonElement?): List<ChatBlock> {
        // A build that sends `content` as a bare string rather than a block array would otherwise
        // fold to no blocks at all, and the message would vanish from the transcript instead of
        // rendering. Leniency here is the same contract the rest of the fold keeps.
        if (content is JsonPrimitive && content.isString) {
            val text = content.contentOrNull.orEmpty()
            return if (text.isBlank()) emptyList() else listOf(ChatBlock("text", text = text, raw = content))
        }
        val array = content as? JsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val type = obj.primitiveText("type") ?: "unknown"
            when (type) {
                "text" -> ChatBlock("text", text = obj.primitiveText("text"), raw = element)
                "reasoning" -> ChatBlock("reasoning", text = obj.primitiveText("text"), raw = element)
                "tool-call" -> ChatBlock(
                    kind = "tool-call",
                    toolCallId = obj.primitiveText("id"),
                    toolName = obj.primitiveText("name"),
                    argumentsJson = obj.primitiveText("arguments"),
                    raw = element,
                )
                "tool-result" -> ChatBlock(
                    kind = "tool-result",
                    toolCallId = obj.primitiveText("toolCallId"),
                    isError = (obj["isError"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    raw = element,
                )
                "image" -> ChatBlock("image", raw = element)
                // Harness 0.1.3: a verbatim stored file. `text` carries the display name so a
                // preview that reads text blocks first still says something; the size and the
                // attachment id stay on `raw` for the chip that renders it.
                "file" -> ChatBlock(
                    kind = "file",
                    text = (obj["attachment"] as? JsonObject)?.primitiveText("name"),
                    raw = element,
                )
                else -> ChatBlock("unknown", raw = element)
            }
        }
    }

    /**
     * Mark the turn's assistant answer as cut short, inferred from how the turn ended.
     *
     * This is the pre-rc.8 source of the fact and stays the only one an rc.7 host offers. When
     * rc.8 marked the message itself, that marker is authoritative and this adds nothing, so it
     * stands aside rather than re-marking. It does not — and from a pure fold cannot — fix the
     * case where a turn is cancelled between steps: no message exists for the cancelled step, so
     * the search lands on the previous, complete one. That was equally true before rc.8.
     */
    private fun markInterrupted(turn: Int) {
        if (!interruptedTurns.add(turn)) return
        val index = assistantIndexByTurn[turn] ?: return
        val node = nodes[index] as? AssistantMessageNode ?: return
        nodes[index] = node.copy(interrupted = true)
    }
}
