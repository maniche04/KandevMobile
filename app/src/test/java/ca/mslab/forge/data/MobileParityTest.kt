package ca.mslab.forge.data

import ca.mslab.forge.data.sync.storeJson
import ca.mslab.forge.ui.reviewMarker
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class MobileParityTest {
    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject
    private val worker = obj("""{"session_id":"s","work_id":"a","run_id":"r","kind":"subagent","source_call_id":"call",
        "revision":2,"state":"running","capabilities":{"actions":{"stop":{"supported":true,"available":true}}}}""")
    private val session = AgentSession("s", state = "RUNNING")
    private val launch = ChatMessage("m","s","agent","Review","tool_call","2026-01-01T00:00:00Z",turnId="t",
        metadata=MessageMetadata(toolCallId="call", status="complete",normalized=NormalizedTool("subagent_task",
            subagent=SubagentTask(status="async_launched"))))

    @Test fun homeCountJoinsWorkerByCallAndDropsCompletedLaunch() {
        val observed = ObservedAgents.from(listOf(launch))
        assertEquals(1, observed.count)
        assertEquals(1, observed.withJobs(listOf(worker)).count)
        val done = JsonObject(worker + ("state" to JsonPrimitive("completed")))
        assertEquals(0, observed.withJobs(listOf(done)).update(launch).count)
        assertEquals(1, ObservedAgents.from(emptyList()).withJobs(listOf(worker)).count)
    }

    @Test fun monitorCombinesLinkedDetailsAndOnlyFoldsFinishedWork() {
        val jobs = mapOf(
            "a" to worker,
            "b" to obj("""{"work_id":"b","kind":"shell","state":"ended"}"""),
            "c" to obj("""{"work_id":"c","kind":"shell","state":"failed"}"""),
            "d" to obj("""{"work_id":"d","kind":"monitor","state":"waiting"}""")
        )
        val tracker = trackSubagents(listOf(launch),session,"t",jobs.values)
        val rows = tracker.monitorEntries(jobs)
        assertEquals(4, rows.size)
        assertEquals(launch, rows.single { it.id == "work:a" }.agent?.message)
        assertEquals("work:b", rows.single { it.history }.id)
        assertEquals(2, rows.count { it.active })
        assertEquals(launch, tracker.monitorEntries(emptyMap()).single().agent?.message)
    }

    @Test fun independentWorkerOutlivesTurnAndSettlesOnce() {
        val state = BackgroundWork()
        state.select("s")
        state.update(worker)
        fun tracker() = trackSubagents(listOf(launch),session,"next",state.jobs.values)
        assertEquals(1,tracker().activeCount)
        assertTrue(state.jobs.getValue("a").allows("stop"))
        assertFalse(state.jobs.getValue("a").allows("write_input"))
        state.update(JsonObject(worker + obj("""{"revision":3,"state":"failed"}""")))
        state.update(worker)
        assertEquals(AgentPhase.Failed,tracker().agents.getValue("m").phase)
        assertEquals(0,tracker().activeCount)
        assertFalse(state.jobs.getValue("a").allows("stop"))
        assertEquals(0,trackSubagents(listOf(launch),session,"t",state.jobs.values).activeCount)
    }

    @Test fun outputOffsetsAreUtf8BytesAndReplacementRejectsLateEvents() {
        val state = BackgroundWork()
        state.select("s")
        state.update(JsonObject(worker + obj("""{"output":"é!","output_offset":3}""")))
        fun append(offset: Int, part: String) = state.output(JsonObject(worker + buildJsonObject {
            put("offset",offset); put("chunk",part)
        }))
        append(3,"ab")
        append(3,"ab")
        append(4,"bc")
        assertEquals("é!abc",state.jobs.getValue("a").text("output"))
        state.update(JsonObject(worker + obj("""{"run_id":"next","revision":1}""")))
        append(6,"old")
        assertNull(state.jobs.getValue("a").text("output"))
        state.update(obj("""{"work_id":"new","replaced_work_ids":["a"],"kind":"shell","state":"running"}"""))
        state.update(worker)
        assertEquals(setOf("new"),state.jobs.keys)
        assertEquals(0,trackSubagents(emptyList(),session,null,state.jobs.values).activeCount)
        state.select("other")
        state.update(worker)
        assertTrue(state.jobs.isEmpty())
    }

    @Test fun backgroundSnapshotAndImageUseAuthenticatedScopedRequests() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val api = KandevApi(server.url("/").toString(),"fixture")
            val state = BackgroundWork()
            state.select("s")
            server.enqueue(MockResponse().setBody("""{"workloads":[$worker]}"""))
            state.refresh(api,"s")
            assertEquals(worker,state.jobs["a"])
            val first = server.takeRequest()
            assertEquals("/api/v1/task-sessions/s/background-work",first.path)
            assertEquals("Bearer fixture",first.getHeader("Authorization"))
            server.enqueue(MockResponse().setHeader("Content-Type","image/png").setBody("bytes"))
            assertEquals("bytes",api.questionImage("p","a&b","image").decodeToString())
            val image = server.takeRequest()
            assertEquals("/api/v1/clarification/p/images/image?question_id=a%26b",image.path)
            assertEquals("Bearer fixture",image.getHeader("Authorization"))
            server.enqueue(MockResponse().setHeader("Content-Type","text/html").setBody("no"))
            assertTrue(runCatching { api.questionImage("p","a","i") }.isFailure)
        }
    }

    @Test fun optionalWritesDoNotFollowRedirectsOrRetry() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val api = KandevApi(server.url("/").toString(),"fixture")
            server.enqueue(MockResponse().setResponseCode(307).setHeader("Location",server.url("/other")))
            server.enqueue(MockResponse().setBody("{}"))
            val patch = obj("""{"title":"Example"}""")
            assertTrue(runCatching { api.resource("tasks/t","PATCH",patch) }.isFailure)
            assertEquals(1,server.requestCount)
            val request = server.takeRequest()
            assertEquals("PATCH",request.method)
            assertEquals("/api/v1/tasks/t",request.path)
            assertEquals(patch,obj(request.body.readUtf8()))
            assertTrue(runCatching { api.resource("tasks/../other") }.isFailure)
            assertEquals(1,server.requestCount)
        }
    }

    @Test fun visualContextAndAnswerEvidenceSurviveSerialization() {
        val question = storeJson.decodeFromString<InputQuestion>("""{"id":"q","prompt":"Choose","images":[{"id":"i"}],
            "image_groups":[{"kind":"single","image_ids":["i"]}],"options":[{"option_id":"o","label":"Detail","images":[{"id":"j"}]}]}""")
        assertEquals("i",question.imageGroups.single().strings("image_ids").single())
        assertEquals("j",question.options.single().images.single().text("id"))
        val answer = QuestionAnswer("q",selected=listOf("o"),annotations=listOf(obj("""{"image_id":"i","x":1}""")),
            attachments=listOf(obj("""{"attachment_id":"attached","delivery_mode":"path"}""")))
        assertTrue(validAnswer(question,answer))
        assertEquals(answer,storeJson.decodeFromString<QuestionAnswer>(storeJson.encodeToString(QuestionAnswer.serializer(),answer)))
    }

    @Test fun queuePreservesAttachmentsAndDistinguishesMissingPolicies() = runBlocking {
        val calls = mutableListOf<Pair<String,JsonObject>>()
        val controller = QueueController(this,{ QueueContext("t",session.copy(queueIncarnationId="inc"),true) }) { action,body,_ ->
            calls += action to body
            obj("""{"session_id":"s","auto_run":false,"auto_merge_enabled":true}""")
        }
        controller.selectSession("s")
        assertNull(controller.status.autoRun)
        assertTrue(controller.add("",listOf(MessageAttachment("resource","file","text/plain"))))
        assertEquals("file",calls.first().second.rows("attachments").single().text("attachment_id"))
        assertEquals(false,controller.status.autoRun)
        assertEquals(true,controller.status.autoMerge)
        assertTrue(controller.add("more",append=true))
        assertEquals("message.queue.append",calls[2].first)
        assertFalse(calls[2].second.containsKey("client_queue_id"))
    }

    @Test fun cachedSummaryKeepsUnreadAndTaskAttention() {
        val summary = storeJson.decodeFromString<TaskStatusSummary>("""{"unread_session_ids":["s"],"launch_queue":{"reason":"session_capacity"},
            "quota_wait":{"deadline":"later"},"completion_gate":{"blocked":true},"turn_error":{"preview":"Test error"},
            "pull_request":{"attention":true}}""")
        assertEquals(listOf("s"),summary.unread)
        assertTrue(summary.gate!!.flag("blocked"))
        assertEquals("later",summary.quotaWait!!.text("deadline"))
        assertEquals("Test error",summary.turnError?.preview)
        assertTrue(summary.pullRequest!!.flag("attention"))
        assertEquals("a56d56e7",reviewMarker("diff\n+hello"))
    }
}
