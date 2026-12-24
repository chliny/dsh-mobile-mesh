package dev.dsh.mobile.mesh.core.session

import dev.dsh.mobile.mesh.core.wire.WireJson
import dev.dsh.mobile.mesh.core.wire.decodeFromString
import dev.dsh.mobile.mesh.core.wire.encodeToJsonElement
import dev.dsh.mobile.mesh.core.wire.dto.SessionEvent
import dev.dsh.mobile.mesh.core.wire.dto.SessionEventSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventFoldTest {

    private fun event(type: String, seq: Long, data: kotlinx.serialization.json.JsonObject): SessionEventEnvelope =
        SessionEventEnvelope(type, seq, seq, data)

    @Test
    fun `job lifecycle ledger events advance the cursor without adding chat rows`() {
        val events = listOf(
            event("job/registered", 1, buildJsonObject { put("jobId", "j1") }),
            event("job/settled", 2, buildJsonObject { put("jobId", "j1") }),
            event("job/new-event", 3, buildJsonObject { put("jobId", "j1") }),
        )
        val snapshot = EventFold("s1").fold(events)
        assertEquals(listOf("job/new-event"), snapshot.nodes.filterIsInstance<OtherNode>().map { it.type })
        assertEquals(3L, snapshot.lastSeq)
    }

    @Test
    fun `environment change advances the cursor without a transcript row`() {
        val snapshot = EventFold("s1").fold(listOf(
            event("environment/change", 1, buildJsonObject { put("environmentId", "e1") }),
        ))
        assertTrue(snapshot.nodes.isEmpty())
        assertTrue(snapshot.blank)
        assertEquals(1L, snapshot.lastSeq)
    }

    @Test
    fun `consecutive compaction events collapse into one node and keep summary`() {
        val events = listOf(
            event("compaction/start", 1, buildJsonObject { put("text", "Compacting") }),
            event("compaction/summary", 2, buildJsonObject {
                putJsonArray("summary") { add(buildJsonObject { put("text", "Important context") }) }
            }),
            event("compaction/end", 3, buildJsonObject { put("text", "Done") }),
        )
        val compacted = EventFold("s1").fold(events).nodes.single() as CompactionNode
        assertEquals(3L, compacted.seq)
        assertEquals("Important context", (compacted.data as kotlinx.serialization.json.JsonObject)["summary"]?.jsonArray?.single()?.jsonObject?.get("text")?.jsonPrimitive?.content)
    }

    @Test
    fun `separated events for one compaction stay in one expandable node`() {
        val events = listOf(
            event("compaction/start", 1, buildJsonObject { put("compactionId", "c1") }),
            event("assistant/message", 2, buildJsonObject { put("message", buildJsonObject { put("content", "after") }) }),
            event("compaction/summary", 3, buildJsonObject {
                put("compactionId", "c1")
                putJsonArray("summary") { add(buildJsonObject { put("text", "Full summary") }) }
            }),
            event("compaction/end", 4, buildJsonObject { put("compactionId", "c1") }),
        )
        val nodes = EventFold("s1").fold(events).nodes
        assertEquals(1, nodes.count { it is CompactionNode })
        val compacted = nodes.filterIsInstance<CompactionNode>().single()
        assertEquals("Full summary", (compacted.data as JsonObject)["summary"]?.jsonArray?.single()?.jsonObject?.get("text")?.jsonPrimitive?.content)
    }

    @Test
    fun `id-less prune cannot replace an identified compaction summary`() {
        val events = listOf(
            event("compaction/start", 1, buildJsonObject { put("compactionId", "c1") }),
            event("compaction/summary", 2, buildJsonObject {
                put("compactionId", "c1")
                putJsonArray("summary") { add(buildJsonObject { put("text", "Preserved context") }) }
            }),
            event("compaction/prune", 3, buildJsonObject {
                putJsonObject("shadowedRange") { put("start", 10); put("end", 12) }
                putJsonArray("shadowedSeqs") { add(kotlinx.serialization.json.JsonPrimitive(10)) }
                put("shadowedTokenCount", 100)
            }),
            event("compaction/end", 4, buildJsonObject { put("compactionId", "c1") }),
        )
        val compacted = EventFold("s1").fold(events).nodes.filterIsInstance<CompactionNode>()
        assertEquals(2, compacted.size)
        assertEquals(4L, compacted[0].seq)
        assertEquals("compaction/end", compacted[0].kind)
        assertEquals("c1", compacted[0].data.jsonObject["compactionId"]?.jsonPrimitive?.content)
        assertEquals("Preserved context", compacted[0].data.jsonObject["summary"]?.jsonArray?.single()?.jsonObject?.get("text")?.jsonPrimitive?.content)
        assertEquals("compaction/prune", compacted[1].kind)
        assertEquals(3L, compacted[1].seq)
        assertEquals("100", compacted[1].data.jsonObject["shadowedTokenCount"]?.jsonPrimitive?.content)
    }

    @Test
    fun `separate ID-less prune events do not merge and old ID-less lifecycle still merges`() {
        val events = listOf(
            event("compaction/start", 1, buildJsonObject { put("text", "Legacy start") }),
            event("compaction/summary", 2, buildJsonObject {
                putJsonArray("summary") { add(buildJsonObject { put("text", "Legacy summary") }) }
            }),
            event("compaction/prune", 3, buildJsonObject { put("shadowedTokenCount", 10) }),
            event("compaction/prune", 4, buildJsonObject { put("shadowedTokenCount", 20) }),
        )
        val compacted = EventFold("s1").fold(events).nodes.filterIsInstance<CompactionNode>()
        assertEquals(3, compacted.size)
        assertEquals(2L, compacted[0].seq)
        assertEquals("Legacy summary", compacted[0].data.jsonObject["summary"]?.jsonArray?.single()?.jsonObject?.get("text")?.jsonPrimitive?.content)
        assertEquals(listOf(3L, 4L), compacted.drop(1).map { it.seq })
    }

    @Test
    fun `incremental compaction keeps identified summary when ID-less prune arrives`() {
        val initial = EventFold("s1").fold(listOf(
            event("compaction/summary", 1, buildJsonObject {
                put("compactionId", "c1")
                putJsonArray("summary") { add(buildJsonObject { put("text", "Saved summary") }) }
            }),
        ))
        val incremental = EventFold.Incremental(initial, "s1")
        val result = incremental.apply(event("compaction/prune", 2, buildJsonObject { put("shadowedTokenCount", 10) }))!!
        val compacted = result.nodes.filterIsInstance<CompactionNode>()
        assertEquals(2, compacted.size)
        assertEquals("Saved summary", compacted.first().data.jsonObject["summary"]?.jsonArray?.single()?.jsonObject?.get("text")?.jsonPrimitive?.content)
        assertEquals("compaction/prune", compacted.last().kind)
        val ended = incremental.apply(event("compaction/end", 3, buildJsonObject { put("compactionId", "c1") }))!!
        assertEquals(3L, ended.nodes.filterIsInstance<CompactionNode>().first().seq)
    }

    @Test
    fun `incremental compaction end updates lifecycle without replacing checkpoint`() {
        val start = event("compaction/start", 1, buildJsonObject { put("compactionId", "c1") })
        val summary = event("compaction/summary", 2, buildJsonObject {
            put("compactionId", "c1")
            putJsonArray("summary") { add(buildJsonObject { put("type", "text"); put("text", "saved") }) }
        })
        val checkpoint = event("user/message", 3, buildJsonObject {
            putJsonObject("source") { put("kind", "compact-checkpoint"); put("compactionId", "c1") }
            putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "saved") }) }
        })
        val end = event("compaction/end", 4, buildJsonObject { put("compactionId", "c1") })
        val initial = EventFold("s1").fold(listOf(start, summary, checkpoint))
        val incremental = EventFold.Incremental(initial, "s1")
        val updated = incremental.apply(end)!!
        assertEquals(EventFold("s1").fold(listOf(start, summary, checkpoint, end)).nodes, updated.nodes)
        assertEquals(1, updated.nodes.filterIsInstance<CompactionNode>().count { it.kind == "checkpoint" })
    }

    @Test
    fun `checkpoint projects one compaction marker and hides replacement user bubble`() {
        val events = listOf(
            event("compaction/start", 1, buildJsonObject { put("compactionId", "c1") }),
            event("compaction/summary", 2, buildJsonObject {
                put("compactionId", "c1")
                putJsonArray("summary") { add(buildJsonObject { put("type", "text"); put("text", "Summary once") }) }
                putJsonArray("shadowedSeqs") { add(kotlinx.serialization.json.JsonPrimitive(1)) }
                put("shadowedTokenCount", 42)
            }),
            event("user/message", 3, buildJsonObject {
                put("id", "checkpoint")
                putJsonObject("source") {
                    put("kind", "compact-checkpoint")
                    put("compactionId", "c1")
                }
                putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "Summary once") }) }
            }),
            event("compaction/end", 4, buildJsonObject { put("compactionId", "c1") }),
        )
        val nodes = EventFold("s1").fold(events).nodes
        assertEquals(1, nodes.filterIsInstance<CompactionNode>().count { it.kind == "checkpoint" })
        assertEquals(1, nodes.filterIsInstance<CompactionNode>().count { it.kind != "checkpoint" })
        assertEquals(0, nodes.filterIsInstance<ContextMessageNode>().size)
        val marker = nodes.filterIsInstance<CompactionNode>().single { it.kind == "checkpoint" }
        assertEquals(3L, marker.seq)
        assertEquals("c1", marker.data.jsonObject["compactionId"]?.jsonPrimitive?.content)
    }

    @Test
    fun `checkpoint without loaded lifecycle still projects marker from replacement content`() {
        val checkpoint = event("user/message", 10, buildJsonObject {
            put("id", "checkpoint")
            putJsonObject("source") {
                put("kind", "compact-checkpoint")
                put("compactionId", "not-loaded")
            }
            putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "Page summary") }) }
        })
        val nodes = EventFold("s1").fold(listOf(checkpoint)).nodes
        assertEquals(1, nodes.size)
        assertTrue(nodes.single() is CompactionNode)
        assertEquals("checkpoint", (nodes.single() as CompactionNode).kind)
    }

    @Test
    fun `repeated retry failures appear once in expanded details`() {
        val events = listOf(
            event("llm/retry", 1, buildJsonObject {
                put("retryId", "r1")
                put("message", "provider unavailable")
            }),
            event("llm/retry", 2, buildJsonObject {
                put("retryId", "r1")
                put("message", "provider unavailable")
            }),
        )
        val retry = EventFold("s1").fold(events).nodes.filterIsInstance<RetryNode>().single()
        assertEquals(2, retry.attempts)
        assertEquals(listOf("provider unavailable"), retry.failures)
    }

    @Test
    fun consecutiveModelRetriesCollapseIntoOneUpdatedNode() {
        val events = listOf(
            event("llm/retry", 1, buildJsonObject {
                put("retryId", "r1")
                put("message", "provider unavailable")
                put("maxAttempts", 20)
            }),
            event("llm/retry", 2, buildJsonObject {
                put("retryId", "r1")
                put("message", "request timed out")
                put("maxAttempts", 20)
            }),
        )
        val retry = EventFold("s1").fold(events).nodes.single() as RetryNode
        assertEquals(2, retry.attempts)
        assertEquals(20, retry.maxAttempts)
        assertEquals(listOf("provider unavailable", "request timed out"), retry.failures)
        assertEquals(2L, retry.seq)
    }

    @Test
    fun retryStartedDoesNotIncreaseRetryCountAndStructuredFailureIncludesStatus() {
        val events = listOf(
            event("llm/retry", 1, buildJsonObject {
                put("retry", 1)
                put("maxRetries", 20)
                put("delayMs", 29_753)
                putJsonObject("failure") {
                    put("status", 503)
                    put("message", "auth_unavailable")
                    put("code", "internal_server_error")
                }
            }),
            event("llm/retry-started", 2, buildJsonObject { put("retry", 1) }),
        )
        val retry = EventFold("s1").fold(events).nodes.single() as RetryNode
        assertEquals(1, retry.attempts)
        assertEquals(29_753L, retry.data.jsonObject["delayMs"]?.jsonPrimitive?.longOrNull)
        assertEquals("503: {\"message\":\"auth_unavailable\",\"code\":\"internal_server_error\"}", retry.failures.single())
    }

    @Test
    fun foldsBasicTurn() {
        val events = listOf(
            event("turn/start", 0, buildJsonObject { put("turn", 1) }),
            event("user/message", 1, buildJsonObject {
                put("id", "m1")
                putJsonArray("content") {
                    add(buildJsonObject { put("type", "text"); put("text", "hello") })
                }
                putJsonObject("source") { put("kind", "user") }
            }),
            event("assistant/chunk", 2, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("chunk") { put("type", "block-start"); put("index", 0); put("blockType", "text") }
            }),
            event("assistant/chunk", 3, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("chunk") { put("type", "text-delta"); put("index", 0); put("text", "hi") }
            }),
            event("assistant/message", 4, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("message") { put("id", "a1") }
            }),
            event("turn/end", 5, buildJsonObject {
                put("turn", 1)
                putJsonObject("reason") { put("kind", "completed") }
            }),
        )
        val snapshot = EventFold("s1").fold(events)
        assertEquals(4, snapshot.nodes.size)
        assertFalse(snapshot.blank)
        val user = snapshot.nodes[1] as UserMessageNode
        assertEquals("hello", user.previewText)
        val assistant = snapshot.nodes.first { it is AssistantMessageNode } as AssistantMessageNode
        assertEquals("hi", assistant.blocks.first().text)
        assertEquals("hi", assistant.plainText)
        assertFalse(snapshot.running)
        assertEquals(5L, snapshot.lastSeq)
    }

    @Test
    fun interruptedTurnMarksAssistant() {
        val events = listOf(
            event("turn/start", 0, buildJsonObject { put("turn", 2) }),
            event("assistant/message", 1, buildJsonObject {
                put("turn", 2); put("step", 1)
                putJsonObject("message") {
                    put("id", "a2")
                    putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", "partial") })
                    }
                }
            }),
            event("turn/end", 2, buildJsonObject {
                put("turn", 2)
                putJsonObject("reason") { put("kind", "aborted") }
            }),
        )
        val snapshot = EventFold("s1").fold(events)
        val assistant = snapshot.nodes.first { it is AssistantMessageNode } as AssistantMessageNode
        assertTrue(assistant.interrupted)
    }

    @Test
    fun interruptedMarkerOnTheMessageIsHonoured() {
        // Harness 0.1.0-rc.8 finalises a cancelled turn's delivered prefix as a real message and
        // marks it, so the text survives and the badge is right before the turn has even ended.
        val events = listOf(
            event("turn/start", 0, buildJsonObject { put("turn", 2) }),
            event("assistant/message", 1, buildJsonObject {
                put("turn", 2); put("step", 1); put("interrupted", true)
                putJsonObject("message") {
                    put("id", "a2")
                    putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", "as far as I got") })
                    }
                }
            }),
        )
        val snapshot = EventFold("s1").fold(events)
        val assistant = snapshot.nodes.first { it is AssistantMessageNode } as AssistantMessageNode
        assertTrue(assistant.interrupted)
        assertEquals("as far as I got", assistant.plainText)
    }

    @Test
    fun theMarkedMessageIsNotRemarkedByTheTurnEnding() {
        // Both sources agree here; the point is that the fallback stands aside rather than
        // walking the turn again and possibly landing on a different, complete message.
        val events = listOf(
            event("turn/start", 0, buildJsonObject { put("turn", 3) }),
            event("assistant/message", 1, buildJsonObject {
                put("turn", 3); put("step", 1)
                putJsonObject("message") {
                    put("id", "done")
                    putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", "first step") })
                    }
                }
            }),
            event("assistant/message", 2, buildJsonObject {
                put("turn", 3); put("step", 2); put("interrupted", true)
                putJsonObject("message") {
                    put("id", "cut")
                    putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", "second step, cut") })
                    }
                }
            }),
            event("turn/end", 3, buildJsonObject {
                put("turn", 3)
                putJsonObject("reason") { put("kind", "interrupted") }
            }),
        )
        val snapshot = EventFold("s1").fold(events)
        val assistants = snapshot.nodes.filterIsInstance<AssistantMessageNode>()
        assertEquals(2, assistants.size)
        assertFalse(assistants.first().interrupted)
        assertTrue(assistants.last().interrupted)
    }

    @Test
    fun `large assistant history preserves duplicate and interrupted semantics`() {
        val events = buildList {
            repeat(20_000) { index ->
                val turn = index + 1
                add(event("assistant/message", index.toLong() * 2, buildJsonObject {
                    put("turn", turn); put("step", 1)
                    putJsonObject("message") {
                        put("id", "a$turn")
                        putJsonArray("content") {
                            add(buildJsonObject { put("type", "text"); put("text", "reply-$turn") })
                        }
                    }
                }))
                add(event("turn/end", index.toLong() * 2 + 1, buildJsonObject {
                    put("turn", turn)
                    putJsonObject("reason") { put("kind", "interrupted") }
                }))
            }
        }
        val snapshot = EventFold("large").fold(events)
        val assistants = snapshot.nodes.filterIsInstance<AssistantMessageNode>()
        assertEquals(20_000, assistants.size)
        assertTrue(assistants.all { it.interrupted })
        assertEquals("reply-20000", assistants.last().plainText)
    }

    @Test
    fun unknownEventBecomesOtherNode() {
        val events = listOf(
            event("mystery/event", 0, buildJsonObject { put("x", 1) }),
        )
        val snapshot = EventFold("s1").fold(events)
        assertTrue(snapshot.nodes.single() is OtherNode)
    }

    @Test
    fun `non-object known events do not abort subsequent durable messages`() {
        val malformed = listOf(
            "turn/start", "turn/end", "user/message", "assistant/chunk", "assistant/message",
            "assistant/attempt", "tool/call", "tool/result", "workspace/changes",
            "deliverables/presented", "todo/write", "plan/mode", "session/title",
        ).mapIndexed { index, type ->
            val seq = index.toLong() + 1
            SessionEventEnvelope(type, seq, seq, kotlinx.serialization.json.JsonPrimitive("bad data"))
        }
        val valid = event("user/message", malformed.size.toLong() + 1, buildJsonObject {
            put("id", "valid")
            putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "still visible") }) }
        })
        val folded = EventFold("s1").fold(malformed + valid)
        assertEquals(valid.seq, folded.lastSeq)
        assertEquals("still visible", (folded.nodes.single() as UserMessageNode).blocks.single().text)

        val incremental = EventFold.Incremental(ConversationSnapshot("s1"), "s1")
        malformed.forEach { assertEquals(it.seq, incremental.apply(it)?.lastSeq) }
        assertEquals("still visible", (incremental.apply(valid)?.nodes?.single() as UserMessageNode).blocks.single().text)
    }

    @Test
    fun `nested malformed fields in known events do not abort later rows`() {
        val malformed = listOf(
            "turn/start" to buildJsonObject { put("turn", buildJsonObject { }) },
            "user/message" to buildJsonObject { put("id", buildJsonObject { }); putJsonObject("source") { put("kind", buildJsonObject { }) } },
            "developer/message" to buildJsonObject { putJsonObject("message") {
                put("id", buildJsonObject { }); put("content", "context")
            } },
            "assistant/chunk" to buildJsonObject { put("turn", 1); put("step", 1); put("chunk", "invalid") },
            "assistant/message" to buildJsonObject { put("turn", 1); put("step", 1); put("message", "invalid") },
            "assistant/attempt" to buildJsonObject { put("turn", buildJsonObject { }); put("step", 1) },
            "tool/call" to buildJsonObject { put("name", buildJsonObject { }); put("arguments", buildJsonObject { }) },
            "tool/result" to buildJsonObject { put("turn", buildJsonObject { }); put("step", 1) },
            "plan/mode" to buildJsonObject { put("active", buildJsonObject { }) },
            "session/title" to buildJsonObject { put("title", buildJsonObject { }) },
        ).mapIndexed { index, pair -> event(pair.first, index.toLong() + 1, pair.second) }
        val valid = event("user/message", malformed.size.toLong() + 1, buildJsonObject { put("content", "visible") })
        val snapshot = EventFold("s1").fold(malformed + valid)
        assertEquals(valid.seq, snapshot.lastSeq)
        assertTrue(snapshot.nodes.filterIsInstance<UserMessageNode>().any { it.blocks.singleOrNull()?.text == "visible" })
    }

    @Test
    fun incrementalSkipsDuplicates() {
        val fold = EventFold.Incremental(ConversationSnapshot("s1", lastSeq = 2), "s1")
        val first = fold.apply(event("turn/start", 3, buildJsonObject { put("turn", 7) }))
        val duplicate = fold.apply(event("turn/start", 3, buildJsonObject { put("turn", 7) }))
        assertTrue(first!!.nodes.any { it is TurnStartNode })
        assertEquals(null, duplicate)
    }

    @Test
    fun `incremental snapshot preserves the initial durable cursor before a new event`() {
        val initial = EventFold("s1").fold(listOf(
            event("user/message", 12, buildJsonObject {
                put("id", "m1")
                putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "hello") }) }
            }),
        ))
        val fold = EventFold.Incremental(initial, "s1")
        assertEquals(12L, fold.snapshot().lastSeq)
        assertEquals(initial.nodes, fold.snapshot().nodes)
        assertEquals(null, fold.apply(event("turn/start", 12, buildJsonObject { put("turn", 1) })))
    }

    @Test
    fun `invalid transient block indices do not crash or hide later valid chunks`() {
        val badChunks = listOf(
            buildJsonObject { put("type", "text-delta"); put("index", -1); put("text", "bad") },
            buildJsonObject { put("type", "text-delta"); put("index", 100_000); put("text", "bad") },
            buildJsonObject { put("type", "text-delta"); put("index", buildJsonObject { }); put("text", "bad") },
        )
        val transient = badChunks.mapIndexed { index, chunk -> event("assistant/chunk", index.toLong(), buildJsonObject {
            put("turn", 1); put("step", 1); put("chunk", chunk)
        }) } + event("assistant/chunk", 3, buildJsonObject {
            put("turn", 1); put("step", 1)
            putJsonObject("chunk") { put("type", "text-delta"); put("index", 0); put("text", "valid") }
        })
        val snapshot = EventFold("s1").fold(emptyList(), transient)
        val message = snapshot.nodes.single() as AssistantMessageNode
        assertEquals("valid", message.blocks.single().text)
    }

    @Test
    fun `tool call deltas without repeated identity keep the first call id`() {
        val transient = listOf(
            buildJsonObject {
                put("type", "tool-call-delta"); put("index", 0); put("id", "call-1")
                put("name", "bash"); put("argumentsDelta", "{")
            },
            buildJsonObject { put("type", "tool-call-delta"); put("index", 0); put("argumentsDelta", "}") },
        ).mapIndexed { index, chunk -> event("assistant/chunk", index.toLong(), buildJsonObject {
            put("turn", 1); put("step", 1); put("chunk", chunk)
        }) }
        val message = EventFold("s1").fold(emptyList(), transient).nodes.single() as AssistantMessageNode
        assertEquals("call-1", message.blocks.single().toolCallId)
        assertEquals("bash", message.blocks.single().toolName)
        assertEquals("{}", message.blocks.single().argumentsJson)
    }

    @Test
    fun `malformed live block payload cannot abort rendering a valid suffix`() {
        val malformed = listOf(
            buildJsonObject { put("turn", buildJsonObject { }); put("step", 1); putJsonObject("chunk") { put("type", "text-delta"); put("text", "wrong turn") } },
            buildJsonObject { put("turn", 1); put("step", 1); putJsonObject("chunk") { put("type", "text-delta"); put("index", 0); put("text", buildJsonObject { }) } },
            buildJsonObject { put("turn", 1); put("step", 1); putJsonObject("chunk") { put("type", "block-end"); put("index", 0); put("block", "not an object") } },
            buildJsonObject { put("turn", 1); put("step", 1); putJsonObject("chunk") { put("type", "text-delta"); put("index", 0); put("text", "valid") } },
        )
        val transient = malformed.mapIndexed { index, data -> event("assistant/chunk", index.toLong(), data) }
        val snapshot = EventFold("s1").fold(emptyList(), transient)
        val message = snapshot.nodes.single() as AssistantMessageNode
        assertEquals(1, message.turn)
        assertEquals("valid", message.blocks.single().text)
    }

    @Test
    fun `invalid content block metadata does not hide a durable user message`() {
        val payload = buildJsonObject {
            put("id", "m1")
            putJsonArray("content") {
                add(buildJsonObject { put("type", buildJsonObject { }); put("text", "bad type") })
                add(buildJsonObject { put("type", "text"); put("text", buildJsonObject { }) })
                add(buildJsonObject { put("type", "tool-result"); put("isError", buildJsonObject { }) })
                add(buildJsonObject { put("type", "file"); putJsonObject("attachment") { put("name", buildJsonObject { }) } })
                add(buildJsonObject { put("type", "text"); put("text", "valid") })
            }
        }
        val snapshot = EventFold("s1").fold(listOf(event("user/message", 1, payload)))
        val message = snapshot.nodes.single() as UserMessageNode
        assertTrue(message.blocks.any { it.kind == "text" && it.text == "valid" })
    }

    @Test
    fun `malformed assembled block falls back to streamed text`() {
        val transient = listOf(
            buildJsonObject { put("type", "block-start"); put("index", 0); put("blockType", "text") },
            buildJsonObject { put("type", "text-delta"); put("index", 0); put("text", "prefix") },
            buildJsonObject { put("type", "block-end"); put("index", 0)
                putJsonObject("block") { put("type", "text"); put("text", buildJsonObject { }) }
            },
        ).mapIndexed { index, chunk -> event("assistant/chunk", index.toLong(), buildJsonObject {
            put("turn", 1); put("step", 1); put("chunk", chunk)
        }) }
        val message = EventFold("s1").fold(emptyList(), transient).nodes.single() as AssistantMessageNode
        assertEquals("prefix", message.blocks.single().text)
    }

    @Test
    fun `malformed retry metadata cannot hide later transcript nodes`() {
        val events = listOf(
            event("llm/retry", 1, buildJsonObject {
                put("failure", buildJsonObject { put("status", buildJsonObject { }); put("code", "timeout") })
                put("maxAttempts", buildJsonObject { })
                put("retryId", buildJsonObject { })
            }),
            event("user/message", 2, buildJsonObject {
                put("id", "m2")
                putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "still here") }) }
            }),
        )
        val nodes = EventFold("s1").fold(events).nodes
        assertTrue(nodes.first() is RetryNode)
        assertTrue(nodes.last() is UserMessageNode)
    }

    @Test
    fun sparseDurableSequenceDoesNotReportAConnectionGap() {
        // Format v2 no longer persists token chunks, but durable settlements retain sequence
        // numbers from the full event stream. A complete snapshot is therefore legitimately sparse.
        val events = listOf(
            event("turn/start", 0, buildJsonObject { put("turn", 1) }),
            event("turn/end", 5, buildJsonObject {
                put("turn", 1)
                putJsonObject("reason") { put("kind", "completed") }
            }),
        )
        val snapshot = EventFold("s1").fold(events)
        assertFalse(snapshot.gap)
    }

    @Test
    fun parsesReasoningAndToolBlocks() {
        val message = buildJsonObject {
            putJsonArray("content") {
                add(buildJsonObject { put("type", "reasoning"); put("text", "thinking…") })
                add(buildJsonObject { put("type", "tool-call"); put("id", "c1"); put("name", "bash"); put("arguments", "{\"command\":\"ls\"}") })
                add(buildJsonObject { put("type", "tool-result"); put("toolCallId", "c1"); put("isError", false) })
            }
        }
        val events = listOf(
            event("assistant/message", 0, buildJsonObject {
                put("turn", 1); put("step", 1)
                put("message", message)
            }),
        )
        val snapshot = EventFold("s1").fold(events)
        val assistant = snapshot.nodes.single() as AssistantMessageNode
        assertEquals(3, assistant.blocks.size)
        assertEquals("reasoning", assistant.blocks[0].kind)
        assertEquals("c1", assistant.blocks[1].toolCallId)
        assertEquals("bash", assistant.blocks[1].toolName)
    }

    /**
     * A build that sends `content` as a bare string instead of a block array used to fold to no
     * blocks at all — the user's own message would disappear from the transcript rather than render
     * imperfectly, which is the opposite of the fold's leniency contract everywhere else.
     */
    @Test
    fun `malformed tool result content entries do not abort later transcript`() {
        val events = listOf(
            event("tool/result", 1, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("message") {
                    put("isError", buildJsonObject { })
                    putJsonArray("content") {
                        add(kotlinx.serialization.json.JsonPrimitive("unexpected primitive"))
                        add(buildJsonObject { put("type", buildJsonObject { }); put("text", "still visible") })
                    }
                }
            }),
            event("user/message", 2, buildJsonObject {
                put("id", "next")
                putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "next") }) }
            }),
        )
        val nodes = EventFold("s1").fold(events).nodes
        assertEquals("", (nodes.first() as ToolResultNode).callId)
        assertTrue(nodes.last() is UserMessageNode)
    }

    @Test
    fun `malformed turn end reason does not abort later transcript`() {
        val events = listOf(
            event("turn/end", 1, buildJsonObject { put("turn", 1); put("reason", "invalid") }),
            event("turn/end", 2, buildJsonObject {
                put("turn", 2); putJsonObject("reason") { put("kind", buildJsonObject { }) }
            }),
            event("user/message", 3, buildJsonObject { put("id", "next") }),
        )
        val nodes = EventFold("s1").fold(events).nodes
        assertEquals(2, nodes.filterIsInstance<TurnEndNode>().size)
        assertTrue(nodes.last() is UserMessageNode)
    }

    @Test
    fun extractsNestedToolResultContentForTerminalRendering() {
        val events = listOf(
            event("tool/result", 1, buildJsonObject {
                put("turn", 1); put("step", 2)
                putJsonObject("message") {
                    putJsonArray("content") {
                        add(buildJsonObject {
                            put("type", "tool-result")
                            put("toolCallId", "bash-1")
                            put("isError", false)
                            putJsonArray("content") {
                                add(buildJsonObject { put("type", "text"); put("text", "hello from bash") })
                            }
                        })
                    }
                }
            }),
        )
        val result = EventFold("s1").fold(events).nodes.single() as ToolResultNode
        assertEquals("bash-1", result.callId)
        assertEquals("hello from bash", result.content?.jsonArray?.single()?.jsonObject?.get("text")?.jsonPrimitive?.content)
    }

    @Test
    fun `native V4 tool result keeps call id error and unwrapped content`() {
        val events = listOf(
            event("tool/result", 1, buildJsonObject {
                put("turn", 1); put("step", 2)
                putJsonObject("message") {
                    put("role", "tool")
                    put("toolCallId", "bash-v4")
                    put("isError", true)
                    putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", "command failed") })
                    }
                }
            }),
        )
        val result = EventFold("s1").fold(events).nodes.single() as ToolResultNode
        assertEquals("bash-v4", result.callId)
        assertTrue(result.isError)
        assertEquals("command failed", result.content?.jsonArray?.single()?.jsonObject?.get("text")?.jsonPrimitive?.content)
    }

    @Test
    fun foldsStringUserContentIntoATextBlock() {
        val events = listOf(
            event("user/message", 1, buildJsonObject {
                put("id", "m1")
                put("content", "just a string")
                putJsonObject("source") { put("kind", "user") }
            }),
        )
        val snapshot = EventFold("s1").fold(events)
        val user = snapshot.nodes.single() as UserMessageNode
        assertEquals(1, user.blocks.size)
        assertEquals("text", user.blocks[0].kind)
        assertEquals("just a string", user.blocks[0].text)
        assertEquals("just a string", user.previewText)
    }

    @Test
    fun classifiesInjectedUserMessagesAsContext() {
        val events = listOf(
            event("user/message", 1, buildJsonObject {
                put("id", "context-1")
                putJsonArray("content") {
                    add(buildJsonObject { put("type", "text"); put("text", "runtime instructions") })
                }
                putJsonObject("source") { put("kind", "plugin"); put("plugin", "runtime-context") }
            }),
            event("user/message", 2, buildJsonObject {
                put("id", "user-1")
                putJsonArray("content") {
                    add(buildJsonObject { put("type", "text"); put("text", "my request") })
                }
                putJsonObject("source") { put("kind", "user") }
            }),
            event("system/message", 3, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("message") {
                    put("id", "system-1")
                    putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", "system prompt") })
                    }
                    putJsonObject("source") { put("kind", "plugin"); put("plugin", "system-prompt") }
                }
            }),
        )

        val nodes = EventFold("s1").fold(events).nodes
        val context = nodes[0] as ContextMessageNode
        assertEquals("plugin", context.sourceKind)
        assertEquals("runtime instructions", context.previewText)
        assertTrue(nodes[1] is UserMessageNode)
        assertTrue(nodes.none { it is OtherNode })
    }

    @Test
    fun `developer message content is context rather than an unknown event or user bubble`() {
        val events = listOf(
            event("developer/message", 1, buildJsonObject {
                put("turn", 1); put("step", 2); put("headerSeq", 0)
                putJsonObject("message") {
                    put("id", "developer-1"); put("role", "developer")
                    putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", "Added search tool") })
                    }
                    putJsonObject("source") { put("kind", "user") }
                }
            }),
        )
        val snapshot = EventFold("s1").fold(events)
        assertFalse(snapshot.blank)
        val context = snapshot.nodes.single() as ContextMessageNode
        assertEquals("developer-1", context.messageId)
        assertEquals("developer", context.sourceKind)
        assertEquals("Added search tool", context.previewText)
        assertEquals("text", context.blocks.single().kind)
    }

    @Test
    fun `empty developer message produces no context row`() {
        val snapshot = EventFold("s1").fold(listOf(
            event("developer/message", 1, buildJsonObject {
                putJsonObject("message") {
                    put("id", "empty"); put("role", "developer")
                    putJsonArray("content") { }
                }
            }),
        ))
        assertTrue(snapshot.nodes.isEmpty())
        assertTrue(snapshot.blank)
    }

    @Test
    fun ignoresBlankStringUserContent() {
        val events = listOf(
            event("user/message", 1, buildJsonObject {
                put("id", "m1")
                put("content", "   ")
                putJsonObject("source") { put("kind", "user") }
            }),
        )
        val user = EventFold("s1").fold(events).nodes.single() as UserMessageNode
        assertTrue(user.blocks.isEmpty())
    }

    /**
     * The Android data layer decodes a typed event and then re-encodes its `data` for the fold.
     * Concrete content-block serializers do not add their sealed-class discriminator themselves;
     * losing it here turns both blocks into empty `unknown` rows and makes a completed reply vanish.
     */
    @Test
    fun typedAssistantMessageKeepsBlockTypesWhenConvertedForTheFold() {
        val raw = """{"type":"assistant/message","seq":349,"time":1,"data":{"turn":5,"step":1,"message":{"role":"assistant","content":[{"type":"reasoning","text":"thinking"},{"type":"text","text":"visible reply"}],"source":{"kind":"model","provider":"qwen-local","model":"qwen3.8-27b"},"id":"answer-1"},"usage":{"inputTokens":10,"outputTokens":2}}}"""
        val typed = decodeFromString<SessionEvent>(raw)
        val json = encodeToJsonElement(SessionEventSerializer, typed).jsonObject
        val envelope = SessionEventEnvelope(
            type = typed.type,
            seq = typed.seq.toLong(),
            time = typed.time,
            data = json.getValue("data"),
        )

        val assistant = EventFold("s1").fold(listOf(envelope)).nodes.single() as AssistantMessageNode
        assertEquals(listOf("reasoning", "text"), assistant.blocks.map { it.kind })
        assertEquals("visible reply", assistant.plainText)
    }

    @Test
    fun typedAttemptSettlementKeepsItsCompactStream() {
        // Session format v2: a model attempt that produced no surface message settles as its own
        // event carrying the exact compact stream. The typed round-trip must keep that stream
        // intact, because the reconnect baseline is expanded from the very same encoding.
        val raw = """{"type":"assistant/attempt","seq":12,"time":1,"data":{"turn":1,"step":1,"stream":[{"type":"text-chunks","time0":1,"index":0,"dt":[],"texts":["partial"]}]}}"""
        val typed = decodeFromString<SessionEvent>(raw)
        assertTrue(typed is SessionEvent.AssistantAttempt)
        val json = encodeToJsonElement(SessionEventSerializer, typed).jsonObject
        val stream = json.getValue("data").jsonObject.getValue("stream")
        assertTrue(stream.toString().contains("text-chunks"))
        assertEquals("partial", AssistantStream.expand(stream).single().chunk.getValue("text").jsonPrimitive.content)
    }

    @Test
    fun transientChunksRenderAsOneProvisionalStreamingMessage() {
        // Harness 0.1.3 never logs deltas. The live attempt's chunks arrive beside the durable
        // window and have to show as the reply being written, after everything durable, without
        // moving the cursor or reading as a gap.
        val durable = listOf(
            event("turn/start", 0, buildJsonObject { put("turn", 1) }),
            event("user/message", 1, buildJsonObject {
                put("id", "m1")
                putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "hi") }) }
            }),
        )
        val transient = listOf(
            event("assistant/chunk", 0, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("chunk") { put("type", "reasoning-delta"); put("index", 0); put("text", "think") }
            }),
            event("assistant/chunk", 1, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("chunk") { put("type", "text-delta"); put("index", 1); put("text", "Hel") }
            }),
            event("assistant/chunk", 2, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("chunk") { put("type", "text-delta"); put("index", 1); put("text", "lo") }
            }),
        )
        val snapshot = EventFold("s1").fold(durable, transient)
        assertEquals(1L, snapshot.lastSeq)
        assertFalse(snapshot.gap)
        assertTrue(snapshot.running)
        val provisional = snapshot.nodes.last() as AssistantMessageNode
        assertTrue(provisional.streaming)
        assertTrue(provisional.seq > 1L)
        assertEquals(listOf("reasoning", "text"), provisional.blocks.map { it.kind })
        assertEquals("Hello", provisional.plainText)
    }

    @Test
    fun theSettlementReplacesTheProvisionalMessageRatherThanJoiningIt() {
        val durable = listOf(
            event("turn/start", 0, buildJsonObject { put("turn", 1) }),
            event("assistant/message", 1, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("message") {
                    put("id", "a1")
                    putJsonArray("content") { add(buildJsonObject { put("type", "text"); put("text", "Hello") }) }
                }
                putJsonArray("stream") {
                    add(buildJsonObject {
                        put("type", "text-chunks"); put("time0", 1); put("index", 0)
                        putJsonArray("dt") { }
                        putJsonArray("texts") { add(kotlinx.serialization.json.JsonPrimitive("Hello")) }
                    })
                }
            }),
        )
        // The store retires the live attempt when its settlement lands, so the fold sees no
        // transient rows for this step; the assembled message is the one node.
        val snapshot = EventFold("s1").fold(durable)
        val assistants = snapshot.nodes.filterIsInstance<AssistantMessageNode>()
        assertEquals(1, assistants.size)
        assertFalse(assistants.single().streaming)
        assertEquals("Hello", assistants.single().plainText)
    }

    @Test
    fun anAttemptWithoutAMessageFoldsToNothingAndClosesItsStep() {
        val durable = listOf(
            event("turn/start", 0, buildJsonObject { put("turn", 1) }),
            event("assistant/chunk", 1, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("chunk") { put("type", "text-delta"); put("index", 0); put("text", "half") }
            }),
            event("assistant/attempt", 2, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonArray("stream") { }
            }),
        )
        val snapshot = EventFold("s1").fold(durable)
        // No chat node for the attempt, and no provisional node left behind for the step it closed.
        assertTrue(snapshot.nodes.none { it is AssistantMessageNode })
        assertTrue(snapshot.nodes.none { it is OtherNode })
        assertEquals(2L, snapshot.lastSeq)
    }

    @Test
    fun aFileBlockKeepsItsNameForThePreview() {
        val events = listOf(
            event("user/message", 1, buildJsonObject {
                put("id", "m1")
                putJsonArray("content") {
                    add(buildJsonObject { put("type", "text"); put("text", "see attached") })
                    add(buildJsonObject {
                        put("type", "file")
                        putJsonObject("attachment") { put("attachmentId", "sha256:abc"); put("name", "notes.txt"); put("bytes", 42) }
                    })
                }
                putJsonObject("source") { put("kind", "user") }
            }),
        )
        val user = EventFold("s1").fold(events).nodes.single() as UserMessageNode
        assertEquals(listOf("text", "file"), user.blocks.map { it.kind })
        assertEquals("notes.txt", user.blocks[1].text)
        assertEquals("see attached", user.previewText)
    }

    @Test
    fun incrementalDoesNotReplayAProvisionalNodeAsDurable() {
        val streaming = AssistantMessageNode(seq = 9, messageId = null, turn = 1, step = 1, blocks = emptyList(), streaming = true)
        val fold = EventFold.Incremental(ConversationSnapshot("s1", nodes = listOf(streaming), lastSeq = 2), "s1")
        val next = fold.apply(event("turn/start", 3, buildJsonObject { put("turn", 7) }))!!
        assertTrue(next.nodes.none { it is AssistantMessageNode })
    }

    @Test
    fun metadataChunksDoNotHideANonStreamedAssistantMessage() {
        val events = listOf(
            event("assistant/chunk", 10, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("chunk") {
                    put("type", "usage")
                    putJsonObject("usage") { put("inputTokens", 10); put("outputTokens", 2) }
                }
            }),
            event("assistant/chunk", 11, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("chunk") {
                    put("type", "finish")
                    putJsonObject("reason") { put("kind", "completed") }
                }
            }),
            event("assistant/message", 12, buildJsonObject {
                put("turn", 1); put("step", 1)
                putJsonObject("message") {
                    put("id", "answer-1")
                    putJsonArray("content") {
                        add(buildJsonObject { put("type", "text"); put("text", "visible reply") })
                    }
                }
            }),
        )

        val assistant = EventFold("s1").fold(events).nodes.single() as AssistantMessageNode
        assertEquals(listOf("text"), assistant.blocks.map { it.kind })
        assertEquals("visible reply", assistant.plainText)
    }

    @Test
    fun roundTripsThroughWireJson() {
        // The wire JSON parser (lenient) must accept the event envelope.
        val raw = """{"type":"turn/end","seq":4,"time":5,"data":{"turn":1,"reason":{"kind":"completed"}},"extra":"ignored"}"""
        val parsed = WireJson.parseToJsonElement(raw)
        assertTrue(parsed.toString().contains("turn/end"))
        assertTrue(parsed.toString().contains("completed"))
    }
}
