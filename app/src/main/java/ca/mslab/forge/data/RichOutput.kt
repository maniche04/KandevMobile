package ca.mslab.forge.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val richJson = Json { ignoreUnknownKeys = true; isLenient = true }
private val KANDEV_NAMESPACES = listOf("mcp__kandev__", "mcp__kandev-rich-output__", "mcp__kandev-walkthroughs__", "mcp.kandev.", "kandev/", "kandev-rich-output/", "kandev-walkthroughs/", "kandev: ")
private val NAMESPACE_SEP = Regex("""/|__|\.""")
private const val KANDEV_SUFFIX = "_kandev"
private const val MAX_TREE_DEPTH = 8

/** Strips runtime namespaces (`mcp__kandev__`, `kandev/`, `mcp.kandev.`) and `_kandev` suffix. */
internal fun extractKandevStem(toolName: String?): String? {
    val normalized = toolName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val ns = KANDEV_NAMESPACES.firstOrNull { normalized.startsWith(it) }
    val tail = if (ns != null) normalized.removePrefix(ns) else normalized
    // Also accept `default_api:mcp_kandev-rich-output_show_rich_output_kandev` style prefixes
    val cleanedTail = if (ns == null && tail.endsWith(KANDEV_SUFFIX)) {
        tail.substringAfterLast("kandev-rich-output_")
            .substringAfterLast("kandev-walkthroughs_")
            .substringAfterLast("kandev_")
    } else tail
    if (ns != null && NAMESPACE_SEP.containsMatchIn(cleanedTail)) return null
    if (!cleanedTail.endsWith(KANDEV_SUFFIX)) return null
    val stem = cleanedTail.removeSuffix(KANDEV_SUFFIX)
    return stem.takeIf { it.isNotEmpty() && !NAMESPACE_SEP.containsMatchIn(it) }
}

/** Identifies the Kandev MCP tool stem for a chat message, or null for non-Kandev tools. */
internal fun kandevToolStemOf(message: ChatMessage): String? {
    val meta = message.metadata
    val normalizedName = meta?.normalized?.generic?.name
    extractKandevStem(normalizedName)?.let { return it }
    if (!normalizedName.isNullOrBlank() && NAMESPACE_SEP.containsMatchIn(normalizedName)) return null
    for (candidate in listOf(meta?.toolName, meta?.title, message.content.takeIf { it.isNotBlank() })) {
        extractKandevStem(candidate)?.let { return it }
    }
    return null
}

/** Rich Output and Walkthrough tool calls render as standalone cards, never folded into tool groups. */
internal fun isStandaloneRichTool(message: ChatMessage): Boolean {
    if (!message.type.startsWith("tool_")) return false
    val stem = kandevToolStemOf(message) ?: return false
    return stem == "show_rich_output" || stem == "show_walkthrough"
}

/** Extracts call arguments from either ACP `input.raw_input.arguments` or direct `input` objects. */
internal fun extractKandevArgs(value: JsonElement?): JsonObject? {
    val input = value as? JsonObject ?: return null
    val rawInput = input["raw_input"] as? JsonObject
    return (rawInput?.get("arguments") as? JsonObject)
        ?: (rawInput?.get("args") as? JsonObject)
        ?: rawInput
        ?: input
}

/** Unwraps MCP `CallToolResult` shapes (`structuredContent`, `structured_content`, `content[]`, JSON strings). */
internal fun extractMcpResult(value: JsonElement?): JsonElement? {
    if (value == null || value is JsonNull) return null
    if (value is JsonPrimitive && value.isString) {
        val text = value.content.trim()
        if (text.isEmpty()) return null
        return runCatching { richJson.parseToJsonElement(text) }.getOrElse { value }
    }
    if (value is JsonArray) return unwrapContentBlocks(value)
    if (value is JsonObject) {
        value["structuredContent"]?.takeUnless { it is JsonNull }?.let { return it }
        value["structured_content"]?.takeUnless { it is JsonNull }?.let { return it }
        (value["content"] as? JsonArray)?.let { return unwrapContentBlocks(it) }
        (value["output"] as? JsonPrimitive)?.takeIf { it.isString }?.let { prim ->
            return runCatching { richJson.parseToJsonElement(prim.content) }.getOrElse { prim }
        }
        val inner = value["result"]
        if (inner != null && (value.containsKey("error") || value.size == 1)) {
            return extractMcpResult(inner)
        }
    }
    return value
}

private fun unwrapContentBlocks(blocks: JsonArray): JsonElement {
    val joined = buildString {
        blocks.forEach { el ->
            val obj = el as? JsonObject ?: return@forEach
            val text = obj["text"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            append(text)
        }
    }
    if (joined.isEmpty()) return blocks
    return runCatching { richJson.parseToJsonElement(joined) }.getOrElse { JsonPrimitive(joined) }
}

// ── Unified Rich Output AST (supports Kandev v1 blocks[] and v2 catalog_version=1 spec trees) ──

data class RichOutputDocument(
    val version: Int,
    val title: String,
    val description: String? = null,
    val root: RichNode,
)

sealed interface RichNode {
    data class Stack(val horizontal: Boolean, val children: List<RichNode>) : RichNode
    data class Group(val title: String, val children: List<RichNode>) : RichNode
    data class Text(val text: String) : RichNode
    data class Callout(val kind: String, val title: String?, val text: String) : RichNode
    data class Metrics(val items: List<RichMetric>) : RichNode
    data class StatusList(val title: String?, val items: List<RichStatusItem>) : RichNode
    data class Table(val title: String?, val columns: List<RichTableColumn>, val rows: List<List<String>>, val csvPath: String? = null) : RichNode
    data class Chart(
        val chartType: String, // "line" or "bar"
        val title: String,
        val summary: String,
        val labels: List<String>,
        val series: List<RichChartSeries>,
        val csvPath: String? = null,
    ) : RichNode
    data class FilePreview(val path: String, val repo: String?, val title: String?, val caption: String?) : RichNode
}

data class RichMetric(val label: String, val value: String, val detail: String? = null)
data class RichStatusItem(val label: String, val status: String, val detail: String? = null)
data class RichTableColumn(val key: String, val label: String)
data class RichChartSeries(val label: String, val values: List<Double?>)

private data class ResolvedChart(val labels: List<String>, val series: List<RichChartSeries>)
private data class ResolvedTable(val columns: List<RichTableColumn>?, val rows: List<List<String>>)

/** Parses a `show_rich_output_kandev` chat message into a renderable document (v1 or v2), or null if invalid. */
internal fun parseRichOutputMessage(message: ChatMessage): RichOutputDocument? {
    if (kandevToolStemOf(message) != "show_rich_output") return null
    val meta = message.metadata
    val args = extractKandevArgs(meta?.normalized?.generic?.input) ?: extractKandevArgs(meta?.args) ?: return null
    val result = extractMcpResult(meta?.normalized?.generic?.output ?: meta?.result)
    return parseRichOutput(args, result)
}

internal fun parseRichOutput(args: JsonObject, result: JsonElement? = null): RichOutputDocument? {
    val version = args["version"]?.jsonPrimitive?.intOrNull ?: return null
    val title = args["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    val description = args["description"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    return when (version) {
        1 -> parseV1(title, description, args, result as? JsonObject)
        2 -> parseV2(title, description, args, result as? JsonObject)
        else -> null
    }
}

private fun parseV1(title: String, description: String?, args: JsonObject, snapshot: JsonObject?): RichOutputDocument? {
    val blocks = args["blocks"] as? JsonArray ?: return null
    if (blocks.isEmpty()) return null
    val resolvedCharts = mutableMapOf<Int, ResolvedChart>()
    (snapshot?.get("resolved_charts") as? JsonArray)?.forEach { item ->
        val obj = item as? JsonObject ?: return@forEach
        val idx = obj["block_index"]?.jsonPrimitive?.intOrNull ?: return@forEach
        parseResolvedChart(obj)?.let { resolvedCharts[idx] = it }
    }
    val nodes = blocks.mapIndexedNotNull { idx, el ->
        val obj = el as? JsonObject ?: return@mapIndexedNotNull null
        when (obj["type"]?.jsonPrimitive?.contentOrNull) {
            "metrics" -> parseMetricsProps(obj)
            "file" -> parseFileProps(obj)
            "chart" -> parseChartProps(obj, resolvedCharts[idx])
            else -> null
        }
    }
    if (nodes.isEmpty()) return null
    return RichOutputDocument(1, title, description, RichNode.Stack(horizontal = false, children = nodes))
}

private fun parseV2(title: String, description: String?, args: JsonObject, snapshot: JsonObject?): RichOutputDocument? {
    val spec = args["spec"] as? JsonObject ?: return null
    val rootId = spec["root"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    val elements = spec["elements"] as? JsonObject ?: return null

    val resolvedCharts = mutableMapOf<String, ResolvedChart>()
    (snapshot?.get("resolved_charts") as? JsonArray)?.forEach { item ->
        val obj = item as? JsonObject ?: return@forEach
        val id = obj["element_id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
        parseResolvedChart(obj)?.let { resolvedCharts[id] = it }
    }
    val resolvedTables = mutableMapOf<String, ResolvedTable>()
    (snapshot?.get("resolved_tables") as? JsonArray)?.forEach { item ->
        val obj = item as? JsonObject ?: return@forEach
        val id = obj["element_id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
        parseResolvedTable(obj)?.let { resolvedTables[id] = it }
    }

    val visited = mutableSetOf<String>()
    fun build(id: String, depth: Int): RichNode? {
        if (depth > MAX_TREE_DEPTH || !visited.add(id)) return null
        val el = elements[id] as? JsonObject ?: return null
        val type = el["type"]?.jsonPrimitive?.contentOrNull ?: return null
        val props = el["props"] as? JsonObject ?: JsonObject(emptyMap())
        val childIds = (el["children"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        return when (type) {
            "Stack" -> {
                val children = childIds.mapNotNull { build(it, depth + 1) }
                if (children.isEmpty()) null else RichNode.Stack(props["direction"]?.jsonPrimitive?.contentOrNull == "horizontal", children)
            }
            "Group" -> {
                val children = childIds.mapNotNull { build(it, depth + 1) }
                if (children.isEmpty()) null else RichNode.Group(props["title"]?.jsonPrimitive?.contentOrNull.orEmpty(), children)
            }
            "Text" -> props["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { RichNode.Text(it) }
            "Callout" -> {
                val text = props["text"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
                val kind = props["kind"]?.jsonPrimitive?.contentOrNull ?: "info"
                val cTitle = props["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                RichNode.Callout(kind, cTitle, text)
            }
            "Metrics" -> parseMetricsProps(props)
            "StatusList" -> parseStatusListProps(props)
            "Table" -> parseTableProps(props, resolvedTables[id])
            "Chart" -> parseChartProps(props, resolvedCharts[id])
            "FilePreview" -> parseFileProps(props)
            else -> null
        }
    }

    val root = build(rootId, 0) ?: return null
    return RichOutputDocument(2, title, description, root)
}

private fun parseMetricsProps(props: JsonObject): RichNode.Metrics? {
    val items = (props["items"] as? JsonArray)?.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val label = obj["label"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val value = obj["value"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val detail = obj["detail"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        RichMetric(label, value, detail)
    }.orEmpty()
    return if (items.isEmpty()) null else RichNode.Metrics(items)
}

private fun parseStatusListProps(props: JsonObject): RichNode.StatusList? {
    val title = props["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    val items = (props["items"] as? JsonArray)?.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val label = obj["label"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val status = obj["status"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "pending"
        val detail = obj["detail"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        RichStatusItem(label, status, detail)
    }.orEmpty()
    return if (items.isEmpty()) null else RichNode.StatusList(title, items)
}

private fun parseFileProps(props: JsonObject): RichNode.FilePreview? {
    val path = props["path"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    return RichNode.FilePreview(
        path = path,
        repo = props["repo"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
        title = props["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
        caption = props["caption"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
    )
}

private fun parseTableProps(props: JsonObject, resolved: ResolvedTable?): RichNode.Table? {
    val title = props["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    val columns = (props["columns"] as? JsonArray)?.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val key = obj["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val label = obj["label"]?.jsonPrimitive?.contentOrNull ?: key
        RichTableColumn(key, label)
    }?.takeIf { it.isNotEmpty() } ?: resolved?.columns ?: return null
    val inlineRows = (props["rows"] as? JsonArray)?.mapNotNull { rowEl ->
        (rowEl as? JsonArray)?.map { cell -> cell.jsonPrimitive.contentOrNull.orEmpty() }
    }
    val csvPath = (props["csv"] as? JsonObject)?.get("path")?.jsonPrimitive?.contentOrNull
    val rows = inlineRows ?: resolved?.rows ?: emptyList()
    return RichNode.Table(title, columns, rows, csvPath)
}

private fun parseResolvedTable(obj: JsonObject): ResolvedTable? {
    val columns = (obj["columns"] as? JsonArray)?.mapNotNull { el ->
        val c = el as? JsonObject ?: return@mapNotNull null
        val key = c["key"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val label = c["label"]?.jsonPrimitive?.contentOrNull ?: key
        RichTableColumn(key, label)
    }?.takeIf { it.isNotEmpty() }
    val rows = (obj["rows"] as? JsonArray)?.mapNotNull { rowEl ->
        (rowEl as? JsonArray)?.map { cell -> cell.jsonPrimitive.contentOrNull.orEmpty() }
    } ?: return null
    return ResolvedTable(columns, rows)
}

private fun parseChartProps(props: JsonObject, resolved: ResolvedChart?): RichNode.Chart? {
    val chartType = props["chart_type"]?.jsonPrimitive?.contentOrNull?.takeIf { it == "line" || it == "bar" } ?: "bar"
    val title = props["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    val summary = props["summary"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val csvPath = (props["csv"] as? JsonObject)?.get("path")?.jsonPrimitive?.contentOrNull
    val inlineLabels = (props["labels"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
    val inlineSeries = parseSeriesArray(props["series"] as? JsonArray)
    val labels = inlineLabels ?: resolved?.labels ?: emptyList()
    val series = inlineSeries ?: resolved?.series ?: emptyList()
    return RichNode.Chart(chartType, title, summary, labels, series, csvPath)
}

private fun parseResolvedChart(obj: JsonObject): ResolvedChart? {
    val labels = (obj["labels"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.takeIf { it.isNotEmpty() } ?: return null
    val series = parseSeriesArray(obj["series"] as? JsonArray)?.takeIf { it.isNotEmpty() } ?: return null
    return ResolvedChart(labels, series)
}

private fun parseSeriesArray(arr: JsonArray?): List<RichChartSeries>? {
    if (arr == null) return null
    val list = arr.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val label = obj["label"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val values = (obj["values"] as? JsonArray)?.map { v ->
            if (v is JsonNull) null else v.jsonPrimitive.doubleOrNull?.takeIf { it.isFinite() }
        } ?: return@mapNotNull null
        RichChartSeries(label, values)
    }
    return list.takeIf { it.isNotEmpty() }
}

// ── Inline Walkthrough Tool Card Parser (`show_walkthrough_kandev`) ──

data class WalkthroughStepPreview(
    val title: String? = null,
    val repo: String? = null,
    val file: String,
    val line: Int,
    val lineEnd: Int? = null,
    val text: String,
)

data class WalkthroughToolPreview(
    val title: String,
    val steps: List<WalkthroughStepPreview>,
)

internal fun parseWalkthroughToolMessage(message: ChatMessage): WalkthroughToolPreview? {
    if (kandevToolStemOf(message) != "show_walkthrough") return null
    val meta = message.metadata
    val args = extractKandevArgs(meta?.normalized?.generic?.input) ?: extractKandevArgs(meta?.args)
    val rawResult = extractMcpResult(meta?.normalized?.generic?.output ?: meta?.result)
    val resultObj = when (rawResult) {
        is JsonObject -> rawResult
        is JsonPrimitive -> rawResult.contentOrNull?.removePrefix("Walkthrough saved:")?.trim()?.takeIf { it.startsWith("{") }
            ?.let { runCatching { richJson.parseToJsonElement(it).jsonObject }.getOrNull() }
        else -> null
    }
    val title = resultObj?.get("title")?.jsonPrimitive?.contentOrNull
        ?: args?.get("title")?.jsonPrimitive?.contentOrNull
        ?: "Code Walkthrough"
    val rawSteps = (resultObj?.get("steps") as? JsonArray) ?: (args?.get("steps") as? JsonArray) ?: return null
    val steps = rawSteps.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val file = obj["file"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val line = obj["line"]?.jsonPrimitive?.intOrNull ?: 1
        val lineEnd = obj["line_end"]?.jsonPrimitive?.intOrNull
        val text = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val sTitle = obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val repo = obj["repo"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        WalkthroughStepPreview(sTitle, repo, file, line, lineEnd, text)
    }
    if (steps.isEmpty()) return null
    return WalkthroughToolPreview(title, steps)
}
