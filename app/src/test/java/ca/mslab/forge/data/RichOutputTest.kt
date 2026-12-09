package ca.mslab.forge.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RichOutputTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun extractsKandevToolStemsAcrossRuntimes() {
        assertEquals("show_rich_output", extractKandevStem("mcp__kandev__show_rich_output_kandev"))
        assertEquals("show_rich_output", extractKandevStem("kandev/show_rich_output_kandev"))
        assertEquals("show_rich_output", extractKandevStem("mcp.kandev.show_rich_output_kandev"))
        assertEquals("show_rich_output", extractKandevStem("kandev: show_rich_output_kandev"))
        assertEquals("show_rich_output", extractKandevStem("show_rich_output_kandev"))
        assertEquals("show_walkthrough", extractKandevStem("mcp__kandev-walkthroughs__show_walkthrough_kandev"))
        assertNull(extractKandevStem("github/show_rich_output_kandev"))
        assertNull(extractKandevStem("read_file"))
    }

    @Test
    fun parsesV1RichOutputWithResolvedCsvChart() {
        val args = json.parseToJsonElement(
            """
            {
              "version": 1,
              "title": "Latency report",
              "description": "Latest benchmark run",
              "blocks": [
                {"type": "metrics", "items": [{"label": "p95", "value": "42 ms", "detail": "down 12%"}]},
                {"type": "chart", "chart_type": "line", "title": "p95 latency", "summary": "Steady improvement",
                  "csv": {"path": "reports/latency.csv", "x_column": "ts", "series": [{"column": "p95_ms", "label": "p95 (ms)"}]}},
                {"type": "file", "path": "reports/latency.csv", "title": "Raw CSV"}
              ]
            }
            """.trimIndent(),
        ).jsonObject
        val snapshot = json.parseToJsonElement(
            """
            {
              "version": 1,
              "resolved_charts": [
                {"block_index": 1, "labels": ["t1", "t2", "t3"], "series": [{"label": "p95 (ms)", "values": [55, 48, 42]}]}
              ]
            }
            """.trimIndent(),
        )
        val doc = parseRichOutput(args, snapshot)
        assertNotNull(doc)
        assertEquals(1, doc!!.version)
        assertEquals("Latency report", doc.title)
        val stack = doc.root as RichNode.Stack
        assertEquals(3, stack.children.size)
        val metrics = stack.children[0] as RichNode.Metrics
        assertEquals("42 ms", metrics.items.first().value)
        val chart = stack.children[1] as RichNode.Chart
        assertEquals("line", chart.chartType)
        assertEquals(listOf("t1", "t2", "t3"), chart.labels)
        assertEquals(listOf(55.0, 48.0, 42.0), chart.series.first().values)
        val file = stack.children[2] as RichNode.FilePreview
        assertEquals("reports/latency.csv", file.path)
    }

    @Test
    fun parsesV2RichOutputSpecTreeWithTableAndStatusList() {
        val args = json.parseToJsonElement(
            """
            {
              "version": 2,
              "catalog_version": 1,
              "title": "Verification summary",
              "spec": {
                "root": "root",
                "elements": {
                  "root": {"type": "Stack", "props": {"direction": "vertical"}, "children": ["note", "checks", "tbl"]},
                  "note": {"type": "Callout", "props": {"kind": "success", "title": "Green build", "text": "All suites passed."},"children": []},
                  "checks": {"type": "StatusList", "props": {"title": "Checks", "items": [
                    {"label": "Unit tests", "status": "passed", "detail": "84 passed"},
                    {"label": "Lint", "status": "passed"}
                  ]}, "children": []},
                  "tbl": {"type": "Table", "props": {"title": "Sizes", "columns": [{"key": "mod", "label": "Module"}, {"key": "kb", "label": "KB"}], "csv": {"path": "sizes.csv"}}, "children": []}
                }
              }
            }
            """.trimIndent(),
        ).jsonObject
        val result = json.parseToJsonElement(
            """
            {
              "resolved_tables": [
                {"element_id": "tbl", "rows": [["app", "4200"], ["relay", "84"]]}
              ]
            }
            """.trimIndent(),
        )
        val doc = parseRichOutput(args, result)
        assertNotNull(doc)
        assertEquals(2, doc!!.version)
        val root = doc.root as RichNode.Stack
        assertEquals(3, root.children.size)
        val callout = root.children[0] as RichNode.Callout
        assertEquals("success", callout.kind)
        val statusList = root.children[1] as RichNode.StatusList
        assertEquals(2, statusList.items.size)
        val table = root.children[2] as RichNode.Table
        assertEquals(2, table.rows.size)
        assertEquals("4200", table.rows[0][1])
    }

    @Test
    fun keepsRichOutputAndWalkthroughStandaloneInConversationGroups() {
        val readTool = ChatMessage("m1", "s1", "assistant", "", "tool_read", "2026-12-09T10:00:00Z", turnId = "t1")
        val richMsg = ChatMessage(
            id = "m2", sessionId = "s1", author = "assistant", content = "", type = "tool_call",
            createdAt = "2026-12-09T10:00:01Z", turnId = "t1",
            metadata = MessageMetadata(
                normalized = NormalizedTool(
                    generic = GenericTool(
                        name = "kandev/show_rich_output_kandev",
                        input = json.parseToJsonElement("""{"version":1,"title":"T","blocks":[{"type":"metrics","items":[{"label":"A","value":"1"}]}]}"""),
                    ),
                ),
            ),
        )
        val execTool = ChatMessage("m3", "s1", "assistant", "", "tool_execute", "2026-12-09T10:00:02Z", turnId = "t1")
        val groups = conversationGroups(listOf(readTool, richMsg, execTool))
        assertEquals(3, groups.size)
        assertNotNull(parseRichOutputMessage(richMsg))
    }

    @Test
    fun formatsTokenAndCostHelpers() {
        assertEquals("842", formatTokenCount(842))
        assertEquals("1.5k", formatTokenCount(1_500))
        assertEquals("42k", formatTokenCount(42_100))
        assertEquals("1.25M", formatTokenCount(1_250_000))
        assertEquals("$0.00", formatUsdCost(0))
        assertEquals("$0.0045", formatUsdCost(45))
        assertEquals("$1.25", formatUsdCost(12_500))
        assertTrue(TaskUsageTotals(costSubcents = 2500).costUsd == 0.25)
    }
}
