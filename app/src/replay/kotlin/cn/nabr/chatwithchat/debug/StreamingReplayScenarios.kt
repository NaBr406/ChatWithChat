package cn.nabr.chatwithchat.debug

import cn.nabr.chatwithchat.data.database.entity.MessageSourceMetadata
import cn.nabr.chatwithchat.data.database.entity.ToolProgressState
import cn.nabr.chatwithchat.data.database.entity.ToolProgressStatus
import cn.nabr.chatwithchat.data.token.TokenCacheStatus
import cn.nabr.chatwithchat.data.token.TokenUsageRecord

internal sealed interface ReplayStep {
    data class Delay(val millis: Long) : ReplayStep
    data class AppendText(val delta: String) : ReplayStep
    data class AppendThoughts(val delta: String) : ReplayStep
    data class SetThinking(val thinking: Boolean) : ReplayStep
    data class SetTools(val tools: List<ToolProgressState>) : ReplayStep
    data class SetSources(val sources: List<MessageSourceMetadata>) : ReplayStep
    data class SetTokenUsage(val usage: TokenUsageRecord) : ReplayStep
    data class SetComposerDraft(val text: String) : ReplayStep
    data object SimulateStop : ReplayStep
    data object SimulateRegenerate : ReplayStep
    data object SimulateSseDisconnectAndRecover : ReplayStep
    data object RequestUserScrollUp : ReplayStep
    data object Complete : ReplayStep
}

internal data class StreamingReplayScenario(
    val id: String,
    val title: String,
    val userPrompt: String,
    val priorTurns: Int = 0,
    val steps: List<ReplayStep>
)

internal object StreamingReplayScenarios {
    private val sampleChineseProse = (
        "在现代移动端的流式文本渲染架构中，核心挑战并不在于单纯地把网络返回的字节流拼接到屏幕上，而在于如何把高度不稳定的网络到达节奏，转化为符合人眼阅读直觉的连续视觉流动。" +
            "当大语言模型以高速吐字时，如果直接将每次网络分片作为一个整体同时改变透明度，用户会明显感受到一块一块的闪烁与生硬的跳动；相反，当网络出现短暂抖动或批量返回时，界面又很容易一顿一顿地卡住再猛然弹出一整段文字。\n\n" +
            "为了解决这一根本矛盾，我们需要将网络接收、完整状态维护、自适应文本释放、增量语法解析、文本排版布局、逐字素簇渐显绘制以及自动跟随滚动彻底解耦。" +
            "每一个可见字符在进入屏幕时都应拥有独立且稳定的出生时间戳，前方的字符已经清晰可读，靠近输出末端的字符则形成一条持续向前推进的柔和渐显过渡带。\n\n" +
            "与此同时，列表的自动滚动必须由唯一的控制器接管。当文本换行导致消息高度增长、或者思考区域与工具调用卡片交替出现时，滚动速度应当保持连续平滑，不出现突然跳转、反向回弹或生成结束瞬间的二次吸底。" +
            "只有当文字浮现与画面推进的物理节奏严丝合缝，用户才能在长篇技术回答、代码分析、公式推导与表格对比中获得真正自然沉浸的阅读体验。"
        )

    private val longSingleChineseParagraph = buildString {
        val base = "在没有空行分隔的超长中文单段落中，流式渲染系统最容易暴露性能瓶颈与排版抖动问题。" +
            "如果每收到几个字符就对整段文字重新执行完整的语法解析、重新构造富文本对象或重新申请整屏离屏缓存图层，主线程耗时就会随着字符数线性攀升，最终导致帧率骤降与输入卡顿。" +
            "通过将增量提交频率与屏幕刷新率解耦，在段落变长时动态放宽重排间隔，同时依靠共享时钟驱动局部尾部的逐字素渐显动画，我们可以在保持丝滑阅读手感的同时把每帧计算开销稳定控制在极低水平。"
        repeat(16) { idx ->
            append("第${idx + 1}节：")
            append(base)
        }
    }

    private val mixedEmojiAndScriptText = buildString {
        appendLine("# 多语言与复杂字素簇流式测试 🚀")
        appendLine()
        appendLine("中英文混排测试：Jetpack Compose 的 TextLayoutResult 需要正确识别 Unicode 扩展字素簇（Extended Grapheme Clusters），而不能按 UTF-16 Char 粗暴切分。")
        appendLine()
        appendLine("1. ZWJ 组合表情：👨‍👩‍👧‍👦 👩‍💻 🧑‍🚀 🏳️‍🌈 👁️‍🗨️")
        appendLine("2. 国旗与区域指示符：🇨🇳 🇯🇵 🇺🇸 🇬🇧 🇫🇷")
        appendLine("3. 组合变音符号：cafe\u0301 re\u0301sume\u0301 e\u0301\u0302 na\u00efve")
        appendLine("4. 双向文本（RTL/LTR）：Hello مرحبا بالعالم 2026 年 سلام دنیا!")
        appendLine("5. 全角与半角标点：「引号」、『书名号』、（括号）、—破折号—……省略号…!?,.;:")
        appendLine()
        appendLine("在高速流式输出以上混合字符时，每个复合 Emoji 应当作为一个完整视觉单元柔和显现，绝不能出现半个代理对、乱码占位符或已显现字符被重复淡入的现象。")
    }

    private val richMarkdownText = buildString {
        appendLine("# Android 流式 Markdown 渲染架构指南")
        appendLine()
        appendLine("本文档系统总结了 **流式渲染**、*渐显动画* 以及 `增量解析` 的关键设计原则，详见 [架构设计参考](https://example.com/streaming-arch) 与 [性能基线规范](https://example.com/perf-spec)。")
        appendLine()
        appendLine("## 1. 核心分层原则")
        appendLine()
        appendLine("- **数据与视图解耦**：网络分片只写入完整状态，不直接驱动单帧绘制。")
        appendLine("- **独立字符时间线**：每个可见字素拥有稳定的 *birth timestamp*，关闭 `**粗体**` 或 `[链接](https://example.com/link)` 时绝不重播旧字动画。")
        appendLine("- **局部离屏合成**：仅对正在渐显的活动尾部区域建立像素对齐的小范围图层。")
        appendLine()
        appendLine("## 2. 常见陷阱与规避策略")
        appendLine()
        appendLine("1. 禁止通过拼接额外字符实现思考光标，避免最后一行满行时触发额外换行。")
        appendLine("2. 禁止在生成过程中动态搬迁底部元数据组件导致列表高度突变。")
        appendLine("3. 禁止因为底部 1dp 占位元素滚出视口就直接调用 `requestScrollToItem` 瞬移。")
        appendLine()
        appendLine("> 优秀的流式阅读体验应当像墨水在宣纸上自然晕开：前方清晰沉稳，尾部柔和推进，画面始终安静顺滑。")
    }

    private val largeTableMarkdown = buildString {
        appendLine("## 流式渲染性能与架构对比表")
        appendLine()
        appendLine("| 模块名称 | 优化前问题 | 优化后方案 | 目标帧预算 | 状态 |")
        appendLine("| --- | --- | --- | --- | --- |")
        val rows = listOf(
            listOf("逐字渐显", "同批字符共享 startedAt 一起变亮", "逐字素独立 birth + 共享时钟", "< 1.5ms", "核心"),
            listOf("高速流速", "初始透明度抬高至 45% 变生硬", "保持 0% 起点 + 动态压缩交错间隔", "< 1.5ms", "核心"),
            listOf("模糊晕染", "无模糊或整段 RenderEffect 卡顿", "局部尾部小区域 RenderNode 轻模糊", "< 2.5ms", "实验"),
            listOf("文本释放", "固定缓冲与动画队列叠加延迟", "统一平滑释放与提交节流协调", "< 0.5ms", "核心"),
            listOf("自动滚动", "底部 Spacer 不可见即瞬移", "连续距离估计 + 临界阻尼弹簧", "< 0.4ms", "核心"),
            listOf("生命周期", "网络 Idle 触发二次直接跳转", "统一视觉完成态等待释放与动画收尾", "0 跳动", "核心"),
            listOf("输入布局", "onSizeChanged 跨帧更新 padding", "SubcomposeLayout 同帧统一度量", "0 跨帧", "核心"),
            listOf("元数据区", "结束瞬间从输入框搬迁至消息内", "固定归属与引用数据完全解耦", "0 搬迁", "核心"),
            listOf("思考光标", "字符串拼接圆点导致额外换行", "TextLayoutResult 绘制阶段渲染", "0 换行", "核心"),
            listOf("表格渲染", "每字重测所有历史单元格抖动", "单元格测量缓存 + 列宽稳定步进", "< 1.0ms", "优化"),
            listOf("代码高亮", "每帧全量重新高亮与重组历史块", "节流高亮 + 24行分块稳定缓存", "< 1.2ms", "优化"),
            listOf("数学公式", "流式尾部反复切换原生与 WebView", "稳定块启用 MathJax + 高度缓存", "< 0.8ms", "优化"),
            listOf("云端一致", "云端禁用平滑释放且 SSE 未节流", "直连云端共用平滑释放与节流", "双端一致", "对齐"),
            listOf("历史锚点", "上方异步增高打乱当前阅读位置", "ReadingHistory 视口锚点自动补偿", "0 漂移", "优化"),
            listOf("内存回收", "完成后仍维持空转动画帧循环", "完成自动折叠并挂起帧时钟", "0% 空载", "优化")
        )
        rows.forEach { cols ->
            appendLine("| ${cols.joinToString(" | ")} |")
        }
        appendLine()
        appendLine("表格生成完成，以上 15 行数据在流式追加过程中应当保持列宽平稳，无明显左右晃动。")
    }

    private val longCodeBlockMarkdown = buildString {
        appendLine("## 临界阻尼平滑滚动控制器示例")
        appendLine()
        appendLine("```kotlin")
        appendLine("package cn.nabr.chatwithchat.presentation.ui.chat")
        appendLine()
        appendLine("import kotlin.math.exp")
        appendLine()
        appendLine("internal class CriticallyDampedFollower(")
        appendLine("    private val timeConstantMs: Float = 60f")
        appendLine(") {")
        appendLine("    private var velocityPxPerMs: Float = 0f")
        appendLine()
        repeat(14) { idx ->
            appendLine("    // Stage ${idx + 1}: compute smooth step without overshoot for frame budget")
            appendLine("    fun stepStage$idx(gapPx: Float, frameMs: Float): Float {")
            appendLine("        if (gapPx <= 0.5f) { velocityPxPerMs = 0f; return gapPx.coerceAtLeast(0f) }")
            appendLine("        val omega = 1f / timeConstantMs")
            appendLine("        val decay = exp(-omega * frameMs)")
            appendLine("        val rate = -velocityPxPerMs")
            appendLine("        val nextGap = (gapPx + (rate + omega * gapPx) * frameMs) * decay")
            appendLine("        val nextRate = (rate - omega * (rate + omega * gapPx) * frameMs) * decay")
            appendLine("        velocityPxPerMs = (-nextRate).coerceAtLeast(0f)")
            appendLine("        return (gapPx - nextGap).coerceIn(0f, gapPx)")
            appendLine("    }")
        }
        appendLine("}")
        appendLine("```")
        appendLine()
        appendLine("长代码块已完成，历史分块不应在尾部追加时重复高亮与重排。")
    }

    private val mathFormulasMarkdown = buildString {
        appendLine("## 临界阻尼弹簧与能量衰减推导")
        appendLine()
        appendLine("考虑一维阻尼谐振子方程，其中位移为 \$x(t)\$，角频率为 \$\\omega_0 = 1/\\tau\$，阻尼比 \$\\zeta = 1\$：")
        appendLine()
        appendLine("$$")
        appendLine("\\frac{d^2 x}{dt^2} + 2\\omega_0 \\frac{dx}{dt} + \\omega_0^2 x = 0")
        appendLine("$$")
        appendLine()
        appendLine("在初始位置 \$x(0) = x_0\$ 与初始速度 \$v(0) = v_0\$ 条件下，其解析闭合解为：")
        appendLine()
        appendLine("$$")
        appendLine("x(t) = \\left(x_0 + (v_0 + \\omega_0 x_0) t\\right) e^{-\\omega_0 t}")
        appendLine("$$")
        appendLine()
        appendLine("进一步地，系统的瞬时速度 \$v(t) = \\dot{x}(t)\$ 满足 \$\\lim_{t \\to \\infty} v(t) = 0\$，并且对于任意刷新率 \$f \\in \\{60, 90, 120\\}\\text{ Hz}\$（帧间隔 \$\\Delta t = 1/f\$），离散采样均严格落在同一条连续轨迹上：")
        appendLine()
        appendLine("$$")
        appendLine("\\begin{aligned}")
        appendLine("x_{k+1} &= \\left(x_k + (v_k + \\omega_0 x_k)\\Delta t\\right) e^{-\\omega_0 \\Delta t} \\\\")
        appendLine("v_{k+1} &= \\left(v_k - \\omega_0(v_k + \\omega_0 x_k)\\Delta t\\right) e^{-\\omega_0 \\Delta t}")
        appendLine("\\end{aligned}")
        appendLine("$$")
        appendLine()
        appendLine("结合行内权重函数 \$\\alpha(p) = \\text{cubicBezier}(0.33, 0, 0.67, 1; p)\$ 与能量积分 \$E = \\int_0^T \\alpha(t)^2 dt\$，即可同时获得零过冲与连续速度体验。")
    }

    private val longThinkingText = buildString {
        appendLine("1. 首先梳理用户在 Android 聊天界面反馈的流式渲染核心痛点：字符成批闪亮、高速输出初始透明度过高、换行时列表突然跳动以及生成结束瞬间二次吸底。")
        appendLine("2. 检查现有 StreamingTextReveal 实现：目前同一次 observe 追加的整段字符共享一个 startedAt，而且在高速下将 hiddenAlpha 降到了 0.55，导致文字刚出现时就已经接近半透明。")
        appendLine("3. 检查 ChatScreen 自动滚动逻辑：当底部 1dp Spacer 离开 visibleItemsInfo 时，代码直接调用 requestScrollToItem(lastIndex)，这会在正常换行时触发瞬间跳转。")
        appendLine("4. 检查输入框与聊天列表的布局关系：目前通过 onSizeChanged 写入 composerHeight 再传给 LazyColumn contentPadding，会引入跨帧布局反馈。")
        appendLine("5. 同时发现元数据区域在生成期间被放在输入框上方，生成结束后再搬回消息气泡内，会导致双重高度跳变，且隐藏 sourceMetadata 会干扰正文行内引用解析。")
        appendLine("6. 还需要重构思考过程末尾的光标绘制方式，去除字符串拼接圆点，改在绘制阶段通过 TextLayoutResult 定位，彻底避免满行额外换行。")
        appendLine("7. 最后制定分步重构计划并准备 24 组固定回放场景，确保每一次参数调整都有真实帧时间、滚动位移和逐帧录屏作为客观依据。")
    }

    private val sampleSources = listOf(
        MessageSourceMetadata(
            title = "LobeHub Streamdown Architecture",
            url = "https://example.com/streaming-arch",
            snippet = "Decoupled per-character birth timestamps and adaptive commit cadence.",
            sourceToolName = "web_search"
        ),
        MessageSourceMetadata(
            title = "Vercel Streamdown Animation Timeline",
            url = "https://example.com/perf-spec",
            snippet = "Shared animation timeline with backlog budget compression and blurIn.",
            sourceToolName = "web_search"
        ),
        MessageSourceMetadata(
            title = "Android Compose Layout & GraphicsLayer Guide",
            url = "https://example.com/link",
            snippet = "Minimizing recomposition and offscreen layer allocations during streaming.",
            sourceToolName = "web_search"
        )
    )

    private val sampleUsage = TokenUsageRecord(
        inputTokens = 1_240,
        outputTokens = 860,
        totalTokens = 2_100,
        isEstimated = false,
        provider = "Replay",
        platformUid = "replay-platform",
        model = "replay-model",
        cacheHitTokens = 960,
        cacheMissTokens = 280,
        cacheStatus = TokenCacheStatus.KNOWN
    )

    private fun steadySteps(
        text: String,
        cps: Int,
        chunkIntervalMs: Long = 50L
    ): List<ReplayStep> {
        val steps = mutableListOf<ReplayStep>()
        val charsPerChunk = ((cps * chunkIntervalMs) / 1000.0).coerceAtLeast(1.0)
        var cursor = 0
        var acc = 0.0
        while (cursor < text.length) {
            acc += charsPerChunk
            val take = acc.toInt().coerceAtLeast(1)
            acc -= take
            val next = safeEnd(text, (cursor + take).coerceAtMost(text.length))
            steps += ReplayStep.AppendText(text.substring(cursor, next))
            cursor = next
            if (cursor < text.length) {
                steps += ReplayStep.Delay(chunkIntervalMs)
            }
        }
        steps += ReplayStep.Complete
        return steps
    }

    private fun safeEnd(text: String, end: Int): Int {
        if (end <= 0 || end >= text.length) return end.coerceIn(0, text.length)
        var pos = end
        if (Character.isHighSurrogate(text[pos - 1])) pos = (pos + 1).coerceAtMost(text.length)
        // Avoid splitting right before a ZWJ or combining mark in test chunks
        while (pos < text.length && (text[pos] == '\u200D' || text[pos] == '\uFE0F' || Character.getType(text[pos]) == Character.NON_SPACING_MARK.toInt())) {
            pos++
            if (pos < text.length && text[pos - 1] == '\u200D') {
                pos = (pos + 1).coerceAtMost(text.length)
                if (pos < text.length && Character.isHighSurrogate(text[pos - 1])) {
                    pos = (pos + 1).coerceAtMost(text.length)
                }
            }
        }
        return pos
    }

    fun all(): List<StreamingReplayScenario> = listOf(
        // 1. 10 cps Chinese
        StreamingReplayScenario(
            id = "s01_zh_10cps",
            title = "1. 每秒10中文字符",
            userPrompt = "请慢速介绍流式渲染的基本原理。",
            steps = steadySteps(sampleChineseProse.take(120), cps = 10, chunkIntervalMs = 100L)
        ),
        // 2. 30 cps Chinese
        StreamingReplayScenario(
            id = "s02_zh_30cps",
            title = "2. 每秒30中文字符",
            userPrompt = "请以中等速度说明流式文本平滑渲染。",
            steps = steadySteps(sampleChineseProse.take(260), cps = 30, chunkIntervalMs = 66L)
        ),
        // 3. 60 cps Chinese
        StreamingReplayScenario(
            id = "s03_zh_60cps",
            title = "3. 每秒60中文字符",
            userPrompt = "请详细说明流式文本渲染与滚动跟随设计。",
            steps = steadySteps(sampleChineseProse, cps = 60, chunkIntervalMs = 50L)
        ),
        // 4. 120 cps Chinese
        StreamingReplayScenario(
            id = "s04_zh_120cps",
            title = "4. 每秒120中文字符",
            userPrompt = "高速模型输出测试（120字/秒）。",
            steps = steadySteps(sampleChineseProse + "\n\n" + sampleChineseProse, cps = 120, chunkIntervalMs = 50L)
        ),
        // 5. 250 cps Chinese
        StreamingReplayScenario(
            id = "s05_zh_250cps",
            title = "5. 每秒250中文字符",
            userPrompt = "极速模型输出测试（250字/秒）。",
            steps = steadySteps(sampleChineseProse + "\n\n" + sampleChineseProse + "\n\n" + sampleChineseProse, cps = 250, chunkIntervalMs = 40L)
        ),
        // 6. 500+ cps
        StreamingReplayScenario(
            id = "s06_fast_500cps",
            title = "6. 每秒500+字符",
            userPrompt = "超高速模型极限输出测试（600字/秒）。",
            steps = steadySteps((sampleChineseProse + "\n\n").repeat(5), cps = 600, chunkIntervalMs = 40L)
        ),
        // 7. Bursty 100-300ms batches
        StreamingReplayScenario(
            id = "s07_burst_100_300ms",
            title = "7. 100~300ms 批量到达",
            userPrompt = "模拟弱网下每隔 100~300ms 批量到达文本。",
            steps = buildList {
                val text = sampleChineseProse + "\n\n" + sampleChineseProse
                val delays = listOf(120L, 260L, 140L, 290L, 180L, 240L, 110L, 300L)
                val sizes = listOf(18, 42, 12, 55, 28, 36, 15, 64)
                var cursor = 0
                var i = 0
                while (cursor < text.length) {
                    val next = safeEnd(text, (cursor + sizes[i % sizes.size]).coerceAtMost(text.length))
                    add(ReplayStep.AppendText(text.substring(cursor, next)))
                    cursor = next
                    if (cursor < text.length) add(ReplayStep.Delay(delays[i % delays.size]))
                    i++
                }
                add(ReplayStep.Complete)
            }
        ),
        // 8. Pause 1-3s then concentrated resume
        StreamingReplayScenario(
            id = "s08_pause_resume",
            title = "8. 网络暂停1~3秒后恢复",
            userPrompt = "模拟网络卡顿暂停 1.8 秒后集中恢复。",
            steps = buildList {
                val part1 = sampleChineseProse.substring(0, 140)
                val part2 = sampleChineseProse.substring(140, 320)
                val part3 = sampleChineseProse.substring(320)
                addAll(steadySteps(part1, cps = 70, chunkIntervalMs = 50L).dropLast(1))
                add(ReplayStep.Delay(1_800L))
                add(ReplayStep.AppendText(part2))
                add(ReplayStep.Delay(80L))
                addAll(steadySteps(part3, cps = 110, chunkIntervalMs = 50L))
            }
        ),
        // 9. Mega burst (hundreds to thousands of chars at once)
        StreamingReplayScenario(
            id = "s09_mega_burst",
            title = "9. 突发数百至数千字符",
            userPrompt = "模拟一次性突然收到 1500 字符的超大块。",
            steps = listOf(
                ReplayStep.AppendText("正在汇总长文档分析结果：\n\n"),
                ReplayStep.Delay(250L),
                ReplayStep.AppendText((sampleChineseProse + "\n\n").repeat(3)),
                ReplayStep.Delay(400L),
                ReplayStep.AppendText("\n\n补充结论：" + sampleChineseProse.take(180)),
                ReplayStep.Complete
            )
        ),
        // 10. Ultra-long single Chinese paragraph
        StreamingReplayScenario(
            id = "s10_long_zh_paragraph",
            title = "10. 超长中文单段落",
            userPrompt = "请输出一段超过 2500 字且不含空行的中文分析。",
            steps = steadySteps(longSingleChineseParagraph, cps = 220, chunkIntervalMs = 45L)
        ),
        // 11. Mixed ZH/EN/Emoji/ZWJ/Combining/RTL
        StreamingReplayScenario(
            id = "s11_mixed_zh_en_emoji",
            title = "11. 中英文与Emoji混排",
            userPrompt = "测试复杂 Unicode 字素簇、ZWJ 表情、组合变音与双向文本。",
            steps = steadySteps(mixedEmojiAndScriptText, cps = 65, chunkIntervalMs = 50L)
        ),
        // 12. Continuous Markdown headings, lists, bold, links
        StreamingReplayScenario(
            id = "s12_markdown_rich",
            title = "12. 连续Markdown结构",
            userPrompt = "请输出包含标题、列表、粗体、行内代码、链接与引用的 Markdown。",
            steps = buildList {
                add(ReplayStep.SetSources(sampleSources))
                addAll(steadySteps(richMarkdownText, cps = 85, chunkIntervalMs = 45L))
            }
        ),
        // 13. Large streaming table
        StreamingReplayScenario(
            id = "s13_large_table",
            title = "13. 大型流式表格",
            userPrompt = "请用表格详细对比 15 项流式渲染优化指标。",
            steps = steadySteps(largeTableMarkdown, cps = 140, chunkIntervalMs = 45L)
        ),
        // 14. Long code block
        StreamingReplayScenario(
            id = "s14_long_code_block",
            title = "14. 长代码块",
            userPrompt = "请编写一个完整的临界阻尼滚动控制器 Kotlin 类。",
            steps = steadySteps(longCodeBlockMarkdown, cps = 500, chunkIntervalMs = 40L)
        ),
        // 15. Inline & display math formulas
        StreamingReplayScenario(
            id = "s15_math_formulas",
            title = "15. 行内与独立数学公式",
            userPrompt = "请推导临界阻尼弹簧的解析解与离散更新公式。",
            steps = steadySteps(mathFormulasMarkdown, cps = 95, chunkIntervalMs = 50L)
        ),
        // 16. Long thinking -> answer transition
        StreamingReplayScenario(
            id = "s16_long_thinking_to_answer",
            title = "16. 长思考切换至正文",
            userPrompt = "请先深入思考流式渲染的根因，再给出完整解答。",
            steps = buildList {
                add(ReplayStep.SetThinking(true))
                var cursor = 0
                while (cursor < longThinkingText.length) {
                    val next = safeEnd(longThinkingText, (cursor + 8).coerceAtMost(longThinkingText.length))
                    add(ReplayStep.AppendThoughts(longThinkingText.substring(cursor, next)))
                    cursor = next
                    add(ReplayStep.Delay(45L))
                }
                add(ReplayStep.SetThinking(false))
                addAll(steadySteps(richMarkdownText, cps = 90, chunkIntervalMs = 45L))
            }
        ),
        // 17. Thinking + Tool calls + Answer interleaved
        StreamingReplayScenario(
            id = "s17_thinking_tools_answer",
            title = "17. 思考/工具/正文交替",
            userPrompt = "请联网检索并结合本地分析给出建议。",
            steps = buildList {
                val t1 = "先分析用户问题，需要查阅 LobeHub Streamdown 与 Vercel Streamdown 的最新实现细节。\n"
                val t2 = "搜索结果已返回，继续检查 Android Compose 中 LazyColumn 的滚动偏移机制。\n"
                val t3 = "所有关键证据已核实，开始组织最终回答。"
                add(ReplayStep.SetThinking(true))
                add(ReplayStep.AppendThoughts(t1))
                add(ReplayStep.Delay(250L))
                add(
                    ReplayStep.SetTools(
                        listOf(
                            ToolProgressState("web_search", "搜索 Streamdown 源码", ToolProgressStatus.Running, t1.length)
                        )
                    )
                )
                add(ReplayStep.Delay(450L))
                add(
                    ReplayStep.SetTools(
                        listOf(
                            ToolProgressState("web_search", "搜索 Streamdown 源码", ToolProgressStatus.Finished, t1.length, "找到 3 条来源")
                        )
                    )
                )
                add(ReplayStep.SetSources(sampleSources))
                add(ReplayStep.AppendThoughts(t2))
                add(ReplayStep.Delay(300L))
                add(
                    ReplayStep.SetTools(
                        listOf(
                            ToolProgressState("web_search", "搜索 Streamdown 源码", ToolProgressStatus.Finished, t1.length, "找到 3 条来源"),
                            ToolProgressState("code_audit", "审查 Compose 渲染链路", ToolProgressStatus.Running, t1.length + t2.length)
                        )
                    )
                )
                add(ReplayStep.Delay(400L))
                add(
                    ReplayStep.SetTools(
                        listOf(
                            ToolProgressState("web_search", "搜索 Streamdown 源码", ToolProgressStatus.Finished, t1.length, "找到 3 条来源"),
                            ToolProgressState("code_audit", "审查 Compose 渲染链路", ToolProgressStatus.Finished, t1.length + t2.length, "定位 6 处抖动根因")
                        )
                    )
                )
                add(ReplayStep.AppendThoughts(t3))
                add(ReplayStep.Delay(200L))
                add(ReplayStep.SetThinking(false))
                addAll(steadySteps(richMarkdownText, cps = 100, chunkIntervalMs = 45L).dropLast(1))
                add(ReplayStep.SetTokenUsage(sampleUsage))
                add(ReplayStep.Complete)
            }
        ),
        // 18. OpenUI dynamic height change
        StreamingReplayScenario(
            id = "s18_openui_height",
            title = "18. OpenUI内容高度变化",
            userPrompt = "生成一个动态增长的 OpenUI 交互卡片。",
            steps = buildList {
                val intro = "以下是实时构建的 OpenUI 指标面板：\n\n"
                addAll(steadySteps(intro, cps = 80, chunkIntervalMs = 40L).dropLast(1))
                val openUiPart1 = "<openui>\nroot = Stack([Card([Text(\"实时性能面板\", \"h2\"), Text(\"正在加载指标...\")])])\n"
                val openUiPart2 = "m1 = Text(\"帧时间 P95: 8.4ms\")\nm2 = Text(\"Jank 比例: 0.4%\")\nm3 = Text(\"滚动反向位移: 0\")\n"
                val openUiPart3 = "root = Stack([Card([Text(\"实时性能面板\", \"h2\"), m1, m2, m3])])\n</openui>\n\n面板渲染完成。"
                add(ReplayStep.AppendText(openUiPart1))
                add(ReplayStep.Delay(400L))
                add(ReplayStep.AppendText(openUiPart2))
                add(ReplayStep.Delay(400L))
                add(ReplayStep.AppendText(openUiPart3))
                add(ReplayStep.Complete)
            }
        ),
        // 19. User scrolls up to read history during generation
        StreamingReplayScenario(
            id = "s19_user_scroll_history",
            title = "19. 生成中用户上滑读历史",
            userPrompt = "请生成一段较长回答，同时测试上滑浏览历史时是否会抢夺滚动位置。",
            priorTurns = 6,
            steps = buildList {
                val full = (sampleChineseProse + "\n\n").repeat(2)
                val firstPart = full.take(180)
                val rest = full.drop(180)
                addAll(steadySteps(firstPart, cps = 80, chunkIntervalMs = 50L).dropLast(1))
                add(ReplayStep.RequestUserScrollUp)
                add(ReplayStep.Delay(300L))
                addAll(steadySteps(rest, cps = 90, chunkIntervalMs = 50L))
            }
        ),
        // 20. IME / Composer height growth & shrink during generation
        StreamingReplayScenario(
            id = "s20_ime_composer_resize",
            title = "20. 输入框增高缩小与布局稳定",
            userPrompt = "测试生成过程中输入框多行增高与清空收缩时列表是否抖动。",
            steps = buildList {
                val text = sampleChineseProse + "\n\n" + sampleChineseProse
                val p1 = text.take(160)
                val p2 = text.substring(160, 360)
                val p3 = text.substring(360)
                addAll(steadySteps(p1, cps = 80, chunkIntervalMs = 50L).dropLast(1))
                add(ReplayStep.SetComposerDraft("第一行追问内容\n第二行补充细节\n第三行更多上下文\n第四行验证底部间距同步"))
                addAll(steadySteps(p2, cps = 80, chunkIntervalMs = 50L).dropLast(1))
                add(ReplayStep.SetComposerDraft(""))
                addAll(steadySteps(p3, cps = 90, chunkIntervalMs = 50L))
            }
        ),
        // 21. Generation completion + action bar + metadata
        StreamingReplayScenario(
            id = "s21_completion_actions",
            title = "21. 生成完成与操作栏/元数据出现",
            userPrompt = "验证生成结束瞬间操作栏、来源胶囊与 Token 统计出现时无二次吸底。",
            steps = buildList {
                add(ReplayStep.SetSources(sampleSources))
                addAll(steadySteps(richMarkdownText, cps = 95, chunkIntervalMs = 45L).dropLast(1))
                add(ReplayStep.SetTokenUsage(sampleUsage))
                add(ReplayStep.Complete)
            }
        ),
        // 22. User stop & regenerate
        StreamingReplayScenario(
            id = "s22_stop_and_regenerate",
            title = "22. 停止生成与重新生成",
            userPrompt = "测试中途点击停止保留已接收内容，随后重新生成。",
            steps = buildList {
                addAll(steadySteps(sampleChineseProse.take(220), cps = 80, chunkIntervalMs = 50L).dropLast(1))
                add(ReplayStep.SimulateStop)
                add(ReplayStep.Delay(700L))
                add(ReplayStep.SimulateRegenerate)
                addAll(steadySteps(richMarkdownText, cps = 100, chunkIntervalMs = 45L))
            }
        ),
        // 23. Cloud SSE reconnect & recovery
        StreamingReplayScenario(
            id = "s23_cloud_sse_reconnect",
            title = "23. 云端SSE重连与恢复",
            userPrompt = "模拟云端 SSE 断连 1.2 秒后通过快照增量恢复继续输出。",
            steps = buildList {
                addAll(steadySteps(sampleChineseProse.take(150), cps = 85, chunkIntervalMs = 45L).dropLast(1))
                add(ReplayStep.SimulateSseDisconnectAndRecover)
                add(ReplayStep.Delay(1_200L))
                add(ReplayStep.AppendText(sampleChineseProse.substring(150, 320)))
                add(ReplayStep.Delay(100L))
                addAll(steadySteps(sampleChineseProse.substring(320), cps = 100, chunkIntervalMs = 45L))
            }
        ),
        // 24. Long history conversation + new streaming turn
        StreamingReplayScenario(
            id = "s24_long_history_append",
            title = "24. 长历史会话继续生成",
            userPrompt = "在已有 14 轮长历史对话的末尾继续流式生成新回答。",
            priorTurns = 14,
            steps = buildList {
                add(ReplayStep.SetSources(sampleSources))
                addAll(steadySteps(richMarkdownText + "\n\n" + sampleChineseProse, cps = 110, chunkIntervalMs = 45L).dropLast(1))
                add(ReplayStep.SetTokenUsage(sampleUsage))
                add(ReplayStep.Complete)
            }
        ),
        // Composite showcase for crisp side-by-side comparison videos
        StreamingReplayScenario(
            id = "showcase",
            title = "综合对比演示（思考+正文+Markdown+表格+收尾）",
            userPrompt = "请先简要思考，然后完整展示流式文字渐显、Markdown 排版、表格与收尾效果。",
            priorTurns = 2,
            steps = buildList {
                add(ReplayStep.SetThinking(true))
                val shortThinking = longThinkingText.lines().take(3).joinToString("\n")
                var cursor = 0
                while (cursor < shortThinking.length) {
                    val next = safeEnd(shortThinking, (cursor + 6).coerceAtMost(shortThinking.length))
                    add(ReplayStep.AppendThoughts(shortThinking.substring(cursor, next)))
                    cursor = next
                    add(ReplayStep.Delay(45L))
                }
                add(ReplayStep.SetThinking(false))
                add(ReplayStep.SetSources(sampleSources))
                // Phase A: smooth medium speed 45 cps Chinese
                val phaseA = sampleChineseProse.take(180)
                addAll(steadySteps(phaseA, cps = 45, chunkIntervalMs = 55L).dropLast(1))
                add(ReplayStep.AppendText("\n\n"))
                // Phase B: bursty fast Markdown
                val phaseB = richMarkdownText.take(360)
                addAll(steadySteps(phaseB, cps = 140, chunkIntervalMs = 90L).dropLast(1))
                add(ReplayStep.AppendText("\n\n"))
                // Phase C: compact streaming table
                val miniTable = largeTableMarkdown.lines().take(9).joinToString("\n")
                addAll(steadySteps(miniTable, cps = 150, chunkIntervalMs = 50L).dropLast(1))
                add(ReplayStep.SetTokenUsage(sampleUsage))
                add(ReplayStep.Complete)
            }
        ),
        // Close-up reveal comparison (slow/medium/fast Chinese + Emoji for Pure Fade vs Blur Fade video)
        StreamingReplayScenario(
            id = "reveal_closeup",
            title = "晕染出字近景对比（慢速+中速+高速+Emoji）",
            userPrompt = "请展示不同流速下逐字素渐显与轻模糊晕染的连续视觉过渡。",
            steps = buildList {
                add(ReplayStep.AppendText("## 1. 柔和阅读流速（30 字/秒）\n\n"))
                addAll(steadySteps(sampleChineseProse.take(130), cps = 30, chunkIntervalMs = 60L).dropLast(1))
                add(ReplayStep.AppendText("\n\n## 2. 流畅高速输出（140 字/秒）\n\n"))
                addAll(steadySteps(sampleChineseProse.substring(130, 380), cps = 140, chunkIntervalMs = 50L).dropLast(1))
                add(ReplayStep.AppendText("\n\n## 3. 混合字符与复合字素\n\n"))
                addAll(steadySteps(mixedEmojiAndScriptText.lines().drop(2).take(6).joinToString("\n"), cps = 55, chunkIntervalMs = 50L))
            }
        )
    )

    fun byId(id: String?): StreamingReplayScenario =
        all().firstOrNull { it.id == id } ?: all().first { it.id == "showcase" }
}
