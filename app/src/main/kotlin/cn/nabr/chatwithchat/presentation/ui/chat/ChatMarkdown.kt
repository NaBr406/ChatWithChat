package cn.nabr.chatwithchat.presentation.ui.chat

import android.content.ClipData
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.presentation.common.AppleGreen
import cn.nabr.chatwithchat.presentation.common.isSettingsDarkTheme
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import com.mikepenz.markdown.annotator.AnnotatorSettings
import com.mikepenz.markdown.annotator.annotatorSettings
import com.mikepenz.markdown.annotator.buildMarkdownAnnotatedString
import com.mikepenz.markdown.compose.LocalMarkdownAnnotator
import com.mikepenz.markdown.compose.LocalMarkdownTypography
import com.mikepenz.markdown.compose.LocalReferenceLinkHandler
import com.mikepenz.markdown.compose.MarkdownElement
import com.mikepenz.markdown.compose.components.MarkdownComponentModel
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownBlockQuote
import com.mikepenz.markdown.compose.elements.MarkdownCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.compose.elements.MarkdownText
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.MarkdownAnnotator
import com.mikepenz.markdown.model.markdownAnimations
import com.mikepenz.markdown.model.markdownAnnotator
import com.mikepenz.markdown.model.markdownDimens
import com.mikepenz.markdown.model.markdownInlineContent
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.rememberMarkdownState
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.BoldHighlight
import dev.snipme.highlights.model.ColorHighlight
import dev.snipme.highlights.model.SyntaxLanguage
import dev.snipme.highlights.model.SyntaxThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.findChildOfType
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

private const val CLIPBOARD_LABEL_CODE = "code"
private const val DISPLAY_MATH_PLACEHOLDER_PREFIX = "CHAT_MATH_DISPLAY_"
private const val DISPLAY_MATH_PLACEHOLDER_SUFFIX = "_TOKEN"
private const val DISPLAY_MATH_PLACEHOLDER_TEST_NONCE = "test"

enum class ChatMarkdownStyle {
    ANSWER,
    THINKING,
    USER_BUBBLE
}

@Composable
fun ChatMarkdown(
    content: String,
    contentIdentity: Any = content,
    renderMath: Boolean = true,
    useMathJax: Boolean = true,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    style: ChatMarkdownStyle = ChatMarkdownStyle.ANSWER,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false
) {
    val inheritedReveal = LocalStreamingReveal.current
    val ownReveal = remember(contentIdentity) { StreamingRevealSession() }
    if (inheritedReveal == null) ownReveal.updateSource(content, isStreaming)
    val reveal = inheritedReveal ?: ownReveal
    val isDarkTheme = isSettingsDarkTheme()
    val materialColors = settingsMaterialColors()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    val parsed = remember(content, renderMath) {
        if (renderMath) {
            parseChatMarkdown(content)
        } else {
            ParsedChatMarkdown(
                blocks = listOf(ChatMarkdownBlock.Markdown(content)),
                inlineMath = emptyList()
            )
        }
    }
    val displayMathNonce = remember(contentIdentity) { stableDisplayMathNonce(contentIdentity) }
    val highlightsBuilder = remember(isDarkTheme) {
        Highlights.Builder().theme(SyntaxThemes.atom(isDarkTheme))
    }
    val combinedMarkdown = remember(parsed.blocks, displayMathNonce) {
        buildCombinedMarkdown(parsed.blocks, displayMathNonce)
    }
    val inlineMathByPlaceholder = remember(parsed.inlineMath) {
        parsed.inlineMath.associateBy { it.placeholder }
    }
    val displayMathByPlaceholder = remember(parsed.blocks, displayMathNonce) {
        parsed.blocks
            .filterIsInstance<ChatMarkdownBlock.DisplayMath>()
            .mapIndexed { index, block ->
                createDisplayMathPlaceholder(index, displayMathNonce) to block
            }
            .toMap()
    }
    // Citation chips belong to answers; thoughts and user messages keep their links as written.
    val citationContext = LocalChatCitations.current.takeIf { style == ChatMarkdownStyle.ANSWER }
    val citationSources = citationContext?.sources
    val citationGroupIds = remember(content, citationSources) {
        citationSources?.let { sources -> scanCitationGroupIds(content, sources) }.orEmpty()
    }
    val citationInlineContent = rememberCitationInlineContent(citationContext, citationGroupIds)
    val annotator = remember(inlineMathByPlaceholder, citationSources, citationInlineContent.keys) {
        val registeredCitationIds = citationInlineContent.keys
        markdownAnnotator { source, child ->
            if (citationSources != null &&
                appendCitationIfMatched(source, child, citationSources, registeredCitationIds)
            ) {
                return@markdownAnnotator true
            }
            val text = source.substring(child.startOffset, child.endOffset)
            if (!containsInlineMathPlaceholder(text)) {
                false
            } else {
                appendTextWithInlineMath(this, text, inlineMathByPlaceholder)
                true
            }
        }
    }
    val inlineMathContent = remember(parsed.inlineMath, useMathJax) {
        parsed.inlineMath.associate { token ->
            token.placeholder to InlineTextContent(
                placeholder = Placeholder(
                    width = inlineMathWidth(token.tex),
                    height = inlineMathHeight(token.tex),
                    placeholderVerticalAlign = PlaceholderVerticalAlign.TextCenter
                )
            ) {
                InlineMathView(
                    tex = token.tex,
                    useMathJax = useMathJax
                )
            }
        }
    }
    val copyCodeToClipboard: (String) -> Unit = remember(clipboard, scope) {
        { code ->
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(CLIPBOARD_LABEL_CODE, code)))
            }
        }
    }
    val components = remember(highlightsBuilder, copyCodeToClipboard, displayMathByPlaceholder, inlineMathByPlaceholder, inlineMathContent, annotator, useMathJax, materialColors, contentColor) {
        markdownComponents(
            codeBlock = {
                MarkdownCodeBlock(it.content, it.node, it.typography.code) { code, language, style ->
                    CodeBlockWithCopy(
                        code = code,
                        language = language,
                        contentColor = contentColor,
                        onCopyCode = copyCodeToClipboard
                    ) {
                        HighlightedCodeContent(
                            code = code,
                            language = language,
                            style = style,
                            highlightsBuilder = highlightsBuilder,
                            revealKey = "code:${it.node.startOffset}",
                            sourceStart = it.node.startOffset
                        )
                    }
                }
            },
            codeFence = {
                MarkdownCodeFence(it.content, it.node, it.typography.code) { code, language, style ->
                    CodeBlockWithCopy(
                        code = code,
                        language = language,
                        contentColor = contentColor,
                        onCopyCode = copyCodeToClipboard
                    ) {
                        HighlightedCodeContent(
                            code = code,
                            language = language,
                            style = style,
                            highlightsBuilder = highlightsBuilder,
                            revealKey = "code:${it.node.startOffset}",
                            sourceStart = it.node.startOffset
                        )
                    }
                }
            },
            heading1 = { model -> ChatMarkdownHeading(model, model.typography.h1, topPadding = 10.dp, bottomPadding = 4.dp) },
            heading2 = { model -> ChatMarkdownHeading(model, model.typography.h2, topPadding = 8.dp, bottomPadding = 4.dp) },
            heading3 = { model -> ChatMarkdownHeading(model, model.typography.h3, topPadding = 6.dp, bottomPadding = 3.dp) },
            heading4 = { model -> ChatMarkdownHeading(model, model.typography.h4, topPadding = 4.dp, bottomPadding = 2.dp) },
            heading5 = { model -> ChatMarkdownHeading(model, model.typography.h5, topPadding = 4.dp, bottomPadding = 2.dp) },
            heading6 = { model -> ChatMarkdownHeading(model, model.typography.h6, topPadding = 4.dp, bottomPadding = 2.dp) },
            setextHeading1 = { model ->
                ChatMarkdownHeading(
                    model = model,
                    style = model.typography.h1,
                    topPadding = 10.dp,
                    bottomPadding = 4.dp,
                    contentType = MarkdownTokenTypes.SETEXT_CONTENT
                )
            },
            setextHeading2 = { model ->
                ChatMarkdownHeading(
                    model = model,
                    style = model.typography.h2,
                    topPadding = 8.dp,
                    bottomPadding = 4.dp,
                    contentType = MarkdownTokenTypes.SETEXT_CONTENT
                )
            },
            blockQuote = { model -> ChatMarkdownBlockQuote(model, contentColor) },
            paragraph = { model ->
                val paragraphText = extractNodeText(model.content, model.node).trim()
                val displayMathBlocks = resolveDisplayMathParagraph(
                    paragraphText = paragraphText,
                    displayMathByPlaceholder = displayMathByPlaceholder
                )
                if (displayMathBlocks != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight()
                    ) {
                        displayMathBlocks.forEach { displayMath ->
                            DisplayMathView(
                                tex = displayMath.tex,
                                useMathJax = useMathJax,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .wrapContentHeight()
                            )
                        }
                    }
                } else {
                    DefaultParagraph(model.content, model.node, model.typography.paragraph, annotator)
                }
            },
            table = { model ->
                ChatMarkdownTable(
                    rawTable = extractNodeText(model.content, model.node),
                    style = model.typography.paragraph,
                    annotatorSettings = chatMarkdownAnnotatorSettings(annotator),
                    contentColor = contentColor,
                    sourceStart = model.node.startOffset
                )
            },
            horizontalRule = {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 10.dp),
                    thickness = 0.5.dp,
                    color = materialColors.separatorStrong
                )
            }
        )
    }
    key(contentIdentity) {
        val markdownState = rememberMarkdownState(
            content = combinedMarkdown,
            retainState = true,
            flavour = SharedGfmFlavour,
            parser = SharedTableCellParser,
            immediate = true
        )
        val animations = markdownAnimations(animateTextSize = { this })

        CompositionLocalProvider(
            LocalContentColor provides contentColor,
            LocalStreamingReveal provides reveal
        ) {
            Markdown(
                markdownState = markdownState,
                colors = markdownColor(
                    text = contentColor,
                    codeBackground = materialColors.field,
                    inlineCodeBackground = contentColor.copy(alpha = 0.1f),
                    dividerColor = materialColors.separatorStrong,
                    tableBackground = materialColors.field
                ),
                inlineContent = markdownInlineContent(inlineMathContent + citationInlineContent),
                annotator = annotator,
                components = components,
                typography = chatMarkdownTypography(style),
                padding = chatMarkdownPadding(),
                dimens = chatMarkdownDimens(),
                animations = animations,
                modifier = modifier,
                success = { state, markdownComponents, markdownModifier ->
                    Column(markdownModifier) {
                        state.node.children.forEachIndexed { index, node ->
                            key(node.startOffset to node.type) {
                                MarkdownElement(
                                    node = node,
                                    components = markdownComponents,
                                    content = state.content,
                                    includeSpacer = style != ChatMarkdownStyle.USER_BUBBLE || index > 0
                                )
                            }
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun CodeBlockWithCopy(
    code: String,
    language: String?,
    contentColor: Color,
    onCopyCode: (String) -> Unit,
    content: @Composable () -> Unit
) {
    val materialColors = settingsMaterialColors()
    var isCopied by remember(code) { mutableStateOf(false) }

    LaunchedEffect(isCopied) {
        if (isCopied) {
            delay(1_500)
            isCopied = false
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = materialColors.field,
        contentColor = contentColor,
        tonalElevation = 0.dp,
        border = BorderStroke(
            width = 0.5.dp,
            color = materialColors.separatorStrong
        )
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(materialColors.grouped)
                    .defaultMinSize(minHeight = 44.dp)
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    text = language?.trim()?.takeIf { it.isNotEmpty() } ?: stringResource(R.string.code),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        letterSpacing = 0.sp
                    ),
                    color = materialColors.secondaryLabel,
                    maxLines = 1
                )
                IconButton(
                    modifier = Modifier.size(44.dp),
                    onClick = {
                        onCopyCode(code)
                        isCopied = true
                    }
                ) {
                    Icon(
                        imageVector = if (isCopied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(
                            if (isCopied) R.string.code_copied else R.string.copy_code
                        ),
                        tint = if (isCopied) AppleGreen else materialColors.primaryLabel,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = materialColors.separatorStrong
            )
            Box(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

/** Lines per separately laid-out piece of a code block. */
internal const val CODE_CHUNK_LINES = 24

/**
 * Ranges of [code] covering [linesPerChunk] lines each. Ranges exclude the line break that separates two
 * pieces, so stacking the pieces reproduces the block line for line.
 */
internal fun codeChunkRanges(code: String, linesPerChunk: Int = CODE_CHUNK_LINES): List<IntRange> {
    val ranges = mutableListOf<IntRange>()
    var chunkStart = 0
    var lines = 0
    var index = code.indexOf('\n')
    while (index >= 0) {
        lines++
        if (lines == linesPerChunk) {
            ranges += chunkStart until index
            chunkStart = index + 1
            lines = 0
        }
        index = code.indexOf('\n', index + 1)
    }
    ranges += chunkStart until code.length
    return ranges
}

/**
 * [code] with the colours of the newest finished highlight. While a stream outruns the highlighter, the
 * part it has not reached yet stays plain instead of showing the older text of the last highlight.
 */
internal fun highlightedCodeCoverage(code: String, highlighted: AnnotatedString?): Int = when {
    highlighted == null -> 0
    highlighted.text.length <= code.length && code.startsWith(highlighted.text) -> highlighted.text.length
    else -> 0
}

/** Hands out the same piece instance while its text and colours are unchanged, so its `Text` skips. */
private class CodeChunkCache {
    class Entry(val range: IntRange, val source: AnnotatedString?, val text: AnnotatedString)

    private var observedCode = ""
    private val entries = mutableListOf<Entry?>()

    fun chunks(code: String, highlighted: AnnotatedString?): List<Entry> {
        if (!code.startsWith(observedCode)) entries.clear()
        observedCode = code
        val coverage = highlightedCodeCoverage(code, highlighted)
        val ranges = codeChunkRanges(code)
        while (entries.size > ranges.size) entries.removeAt(entries.lastIndex)
        return ranges.mapIndexed { index, range ->
            val end = range.last + 1
            // A piece fully coloured depends on that highlight; a piece fully past it depends only on the code.
            val source = when {
                end <= coverage -> highlighted
                range.first >= coverage -> null
                else -> MIXED_SOURCE
            }
            val cached = entries.getOrNull(index)
            if (cached != null && source !== MIXED_SOURCE && cached.range == range && cached.source === source) {
                cached
            } else {
                val text = when {
                    source === MIXED_SOURCE -> highlighted!!.subSequence(range.first, coverage) + AnnotatedString(code.substring(coverage, end))
                    source != null -> source.subSequence(range.first, end)
                    else -> AnnotatedString(code.substring(range.first, end))
                }
                // Reuse the exact cached Entry when a completed historical chunk has identical text
                // and syntax highlight spans across a new full-block highlight pass, so Compose skips it.
                if (cached != null && cached.range == range && cached.text == text) {
                    cached
                } else {
                    val entry = Entry(range, source, text)
                    if (index < entries.size) entries[index] = entry else entries += entry
                    entry
                }
            }
        }
    }

    private companion object {
        val MIXED_SOURCE = AnnotatedString("")
    }
}

@Composable
private fun HighlightedCodeContent(
    code: String,
    language: String?,
    style: TextStyle,
    highlightsBuilder: Highlights.Builder,
    revealKey: Any,
    sourceStart: Int
) {
    val currentCode by rememberUpdatedState(code)
    val revealSession = LocalStreamingReveal.current
    var highlighted by remember(language, highlightsBuilder) { mutableStateOf<AnnotatedString?>(null) }
    LaunchedEffect(language, highlightsBuilder) {
        // Adapt syntax re-highlighting cadence to code length while streaming so long code blocks
        // do not repeatedly run full-buffer regex tokenization on every chunk; always highlight
        // immediately on the first chunk and as soon as streaming completes.
        var lastHighlightAtMs = 0L
        snapshotFlow { currentCode to (revealSession?.isStreaming == true) }.conflate().collect { (latest, streaming) ->
            val throttleMs = when {
                latest.length < 1_500 -> CODE_HIGHLIGHT_STREAM_THROTTLE_MS
                latest.length < 4_000 -> 360L
                latest.length < 8_000 -> 650L
                else -> 1_000L
            }
            val nowMs = monotonicMillis()
            val elapsed = nowMs - lastHighlightAtMs
            if (streaming && lastHighlightAtMs > 0L && elapsed < throttleMs) {
                delay(throttleMs - elapsed)
            }
            val targetCode = currentCode
            highlighted = withContext(Dispatchers.Default) {
                buildHighlightedAnnotatedString(targetCode, language, highlightsBuilder)
            }
            lastHighlightAtMs = monotonicMillis()
        }
    }
    val cache = remember(language, highlightsBuilder) { CodeChunkCache() }
    val chunks = cache.chunks(code, highlighted)
    val textStyle = style.copy(
        color = LocalContentColor.current,
        letterSpacing = 0.sp
    )
    val lineHeightStyle = textStyle.lineHeightStyle ?: LineHeightStyle.Default
    val trimsTop = lineHeightStyle.trim == LineHeightStyle.Trim.Both || lineHeightStyle.trim == LineHeightStyle.Trim.FirstLineTop
    val trimsBottom = lineHeightStyle.trim == LineHeightStyle.Trim.Both || lineHeightStyle.trim == LineHeightStyle.Trim.LastLineBottom
    val codeSourceStart = LocalStreamingSourceOffset.current + sourceStart

    // A streaming block grows by hundreds of lines while it stays the unfinished tail. As one `Text` it was
    // laid out and drawn whole on every revealed frame; in pieces only the last one changes.
    Column(
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        chunks.forEachIndexed { index, chunk ->
            val top = index == 0 && trimsTop
            val bottom = index == chunks.lastIndex && trimsBottom
            val trim = when {
                top && bottom -> LineHeightStyle.Trim.Both
                top -> LineHeightStyle.Trim.FirstLineTop
                bottom -> LineHeightStyle.Trim.LastLineBottom
                else -> LineHeightStyle.Trim.None
            }
            key(index) {
                CodeChunkText(
                    text = chunk.text,
                    style = textStyle.copy(lineHeightStyle = lineHeightStyle.copy(trim = trim)),
                    revealKey = if (index == 0) revealKey else revealKey to index,
                    sourceStart = codeSourceStart + chunk.range.first
                )
            }
        }
    }
}

@Composable
private fun CodeChunkText(
    text: AnnotatedString,
    style: TextStyle,
    revealKey: Any,
    sourceStart: Int
) {
    val revealDrawing = rememberStreamingRevealDrawing(
        text = text.text,
        key = revealKey,
        sourceStart = sourceStart,
        allowBlur = false
    )
    Text(
        text = text,
        onTextLayout = revealDrawing.onTextLayout,
        style = style,
        softWrap = false,
        // Own layer: the growing last piece redraws on every revealed frame without re-recording the rest.
        modifier = Modifier
            .graphicsLayer()
            .then(revealDrawing.modifier)
    )
}

private fun buildHighlightedAnnotatedString(
    code: String,
    language: String?,
    highlightsBuilder: Highlights.Builder
): AnnotatedString {
    // `Builder` is mutable and shared by every block of a message, and this runs on a background
    // dispatcher. Copying keeps blocks from swapping code mid-build, and always setting the language stops
    // an unlabelled block from inheriting the previous block's language.
    val syntaxLanguage = language?.let { SyntaxLanguage.getByName(it) } ?: SyntaxLanguage.DEFAULT
    val codeHighlights = highlightsBuilder
        .copy(code = code, language = syntaxLanguage)
        .build()
        .getHighlights()

    return AnnotatedString.Builder(code).apply {
        codeHighlights.forEach { highlight ->
            val spanStyle = when (highlight) {
                is ColorHighlight -> SpanStyle(color = androidx.compose.ui.graphics.Color(highlight.rgb).copy(alpha = 1f))
                is BoldHighlight -> SpanStyle(fontWeight = FontWeight.Bold)
            }
            addStyle(
                style = spanStyle,
                start = highlight.location.start,
                end = highlight.location.end
            )
        }
    }.toAnnotatedString()
}

private fun appendTextWithInlineMath(
    builder: androidx.compose.ui.text.AnnotatedString.Builder,
    text: String,
    inlineMathByPlaceholder: Map<String, InlineMathToken>
) {
    var cursor = 0
    while (cursor < text.length) {
        val nextToken = inlineMathByPlaceholder.keys
            .mapNotNull { placeholder ->
                val start = text.indexOf(placeholder, cursor)
                if (start == -1) null else placeholder to start
            }
            .minByOrNull { it.second }

        if (nextToken == null) {
            builder.append(text.substring(cursor))
            return
        }

        val (placeholder, start) = nextToken
        if (start > cursor) {
            builder.append(text.substring(cursor, start))
        }
        builder.appendInlineContent(placeholder, "[math]")
        cursor = start + placeholder.length
    }
}

private fun inlineMathWidth(tex: String) = tex.estimateInlineMathWidthEm().em

private fun inlineMathHeight(tex: String) = when {
    tex.containsDisplaySizedMath() -> 2.4.em
    tex.containsSuperscriptOrSubscriptMath() -> 1.55.em
    else -> 1.28.em
}

private fun String.estimateInlineMathWidthEm(): Float {
    val normalized = trim()
    if (normalized.isEmpty()) return 0.6f

    val compact = normalized.replace("""\s+""".toRegex(), "")
    estimateSimpleInlineMathWidthEm(compact)?.let { return it }

    val visibleLength = normalized.visibleMathLength().coerceAtLeast(1)
    val perCharacterWidth = when {
        visibleLength <= 3 -> 0.48f
        visibleLength <= 10 -> 0.54f
        else -> 0.58f
    }
    val padding = when {
        visibleLength <= 3 -> 0.2f
        visibleLength <= 10 -> 0.45f
        else -> 0.8f
    }
    val tallOperatorBonus = if (containsDisplaySizedMath()) 0.85f else 0f

    return (visibleLength * perCharacterWidth + padding + tallOperatorBonus).coerceIn(0.72f, 42f)
}

private fun estimateSimpleInlineMathWidthEm(compactTex: String): Float? {
    if (compactTex.length == 1 && compactTex[0].isLetterOrDigit()) {
        return 0.78f
    }

    val scriptMarkerIndex = compactTex.indexOfFirst { it == '_' || it == '^' }
    if (scriptMarkerIndex <= 0) return null

    val base = compactTex.substring(0, scriptMarkerIndex)
    if (!base.isSimpleMathAtom()) return null

    val scriptText = compactTex.substring(scriptMarkerIndex + 1)
        .removeSurrounding("{", "}")
    if (scriptText.isBlank()) return null

    val baseWidth = if (base.startsWith("\\")) 1.05f else 0.78f
    val scriptWidth = scriptText.visibleMathLength().coerceAtLeast(1) * 0.34f
    return (baseWidth + scriptWidth + 0.22f).coerceAtMost(2.4f)
}

private fun String.isSimpleMathAtom(): Boolean = matches("""[A-Za-z0-9]""".toRegex()) ||
    matches("""\\[a-zA-Z]+""".toRegex())

private fun String.visibleMathLength(): Int = replace("""\\[a-zA-Z]+""".toRegex(), "m")
    .replace("""\\[,;:!]""".toRegex(), "")
    .replace("""[{}_^]""".toRegex(), "")
    .replace("""\s+""".toRegex(), "")
    .length

private fun resolveDisplayMathParagraph(
    paragraphText: String,
    displayMathByPlaceholder: Map<String, ChatMarkdownBlock.DisplayMath>
): List<ChatMarkdownBlock.DisplayMath>? {
    if (paragraphText.isEmpty()) return null

    val placeholders = displayMathByPlaceholder.keys
        .filter(paragraphText::contains)
    if (placeholders.isEmpty()) return null

    val nonPlaceholderText = placeholders.fold(paragraphText) { current, placeholder ->
        current.replace(placeholder, " ")
    }
    if (nonPlaceholderText.isNotBlank()) return null

    return placeholders.mapNotNull(displayMathByPlaceholder::get)
}

private fun String.containsDisplaySizedMath(): Boolean = listOf(
    "\\frac",
    "\\dfrac",
    "\\tfrac",
    "\\sum",
    "\\prod",
    "\\int",
    "\\oint",
    "\\lim",
    "\\begin",
    "\\left",
    "\\right",
    "\\over"
).any(::contains)

private fun String.containsSuperscriptOrSubscriptMath(): Boolean = contains('^') || contains('_')

internal fun buildCombinedMarkdown(
    blocks: List<ChatMarkdownBlock>,
    nonce: String = DISPLAY_MATH_PLACEHOLDER_TEST_NONCE
): String = buildString {
    var displayMathIndex = 0
    blocks.forEach { block ->
        when (block) {
            is ChatMarkdownBlock.Markdown -> append(block.content)

            is ChatMarkdownBlock.DisplayMath -> appendDisplayMathPlaceholder(
                createDisplayMathPlaceholder(displayMathIndex++, nonce)
            )
        }
    }
}

private fun StringBuilder.appendDisplayMathPlaceholder(placeholder: String) {
    val linePrefix = currentLinePrefix().orEmpty()
    if (!isEmpty() && !endsWithBlankLine()) {
        if (last() != '\n') {
            appendLine()
        }
        appendLine()
    }
    if (linePrefix.isNotEmpty()) {
        append(linePrefix)
    }
    append(placeholder)
    appendLine()
    appendLine()
}

private fun StringBuilder.endsWithBlankLine(): Boolean = length >= 2 && this[length - 1] == '\n' && this[length - 2] == '\n'

private fun StringBuilder.currentLinePrefix(): String? {
    val lineStart = lastIndexOf('\n').let { if (it == -1) 0 else it + 1 }
    if (lineStart == length) return ""

    val currentLine = substring(lineStart, length)
    return currentLine.takeIf { line ->
        line.all { character ->
            character == ' ' || character == '\t' || character == '>'
        }
    }
}

private fun createDisplayMathPlaceholder(
    index: Int,
    nonce: String
): String = "\uE000$DISPLAY_MATH_PLACEHOLDER_PREFIX${nonce}_$index$DISPLAY_MATH_PLACEHOLDER_SUFFIX\uE001"

private fun stableDisplayMathNonce(contentIdentity: Any): String {
    val identity = contentIdentity.toString()
    return "${identity.length}_${identity.hashCode()}"
}

private data class ParsedMarkdownTable(
    val header: List<String>,
    val rows: List<List<String>>
)

private const val CODE_HIGHLIGHT_STREAM_THROTTLE_MS = 180L
private const val TABLE_COLUMN_WIDTH_STEP_DP = 16f
private const val TABLE_COLUMN_UPDATE_MIN_INTERVAL_MS = 180L

private val SharedGfmFlavour = GFMFlavourDescriptor()
private val SharedTableCellParser = MarkdownParser(SharedGfmFlavour)

/**
 * Caches per-cell width measurements, parsed inline ASTs, and stabilized column widths across
 * streaming updates so appending a new row never re-measures all historical cells or causes
 * horizontal jitter.
 */
private class StreamingTableCache {
    private val cellWidthPxCache = HashMap<String, Int>()
    private val cellAstCache = HashMap<String, org.intellij.markdown.ast.ASTNode>()
    private var lastStyleKey: Any? = null
    private var stabilizedWidthsDp: List<Dp> = emptyList()
    private var lastWidthUpdateAtMs: Long = 0L

    fun parsedCellAst(cellText: String): org.intellij.markdown.ast.ASTNode =
        cellAstCache.getOrPut(cellText) {
            SharedTableCellParser.buildMarkdownTreeFromString(cellText)
        }

    fun resolveColumnWidths(
        table: ParsedMarkdownTable,
        textMeasurer: TextMeasurer,
        style: TextStyle,
        density: Density,
        isStreaming: Boolean
    ): List<Dp> {
        val styleKey = Triple(style.fontSize, style.fontWeight, density.density to density.fontScale)
        if (styleKey != lastStyleKey) {
            cellWidthPxCache.clear()
            stabilizedWidthsDp = emptyList()
            lastStyleKey = styleKey
        }

        val colCount = table.header.size
        val rawWidths = List(colCount) { columnIndex ->
            var maxPx = measureCellWidthPx(table.header[columnIndex], textMeasurer, style)
            for (row in table.rows) {
                val cell = row.getOrNull(columnIndex) ?: continue
                val w = measureCellWidthPx(cell, textMeasurer, style)
                if (w > maxPx) maxPx = w
            }
            (with(density) { maxPx.toDp() } + 24.dp).coerceIn(112.dp, 248.dp)
        }

        if (!isStreaming || stabilizedWidthsDp.size != colCount) {
            val resolved = if (isStreaming) {
                rawWidths.map { quantizeTableWidthDp(it) }
            } else {
                rawWidths
            }
            stabilizedWidthsDp = resolved
            lastWidthUpdateAtMs = monotonicMillis()
            return resolved
        }

        // During streaming: keep column widths monotonic and quantized to 16dp steps,
        // rate-limited so adding characters does not shake the whole table left and right.
        val nowMs = monotonicMillis()
        if (nowMs - lastWidthUpdateAtMs < TABLE_COLUMN_UPDATE_MIN_INTERVAL_MS) {
            return stabilizedWidthsDp
        }
        var changed = false
        val next = List(colCount) { idx ->
            val current = stabilizedWidthsDp[idx]
            val target = quantizeTableWidthDp(rawWidths[idx])
            if (target > current) {
                changed = true
                target
            } else {
                current
            }
        }
        if (changed) {
            stabilizedWidthsDp = next
            lastWidthUpdateAtMs = nowMs
        }
        return stabilizedWidthsDp
    }

    private fun measureCellWidthPx(
        rawCell: String,
        textMeasurer: TextMeasurer,
        style: TextStyle
    ): Int {
        val visible = rawCell.visibleTableText()
        if (visible.isEmpty()) return 0
        return cellWidthPxCache.getOrPut(visible) {
            textMeasurer.measure(
                text = visible,
                style = style,
                maxLines = 1
            ).size.width
        }
    }

    private fun quantizeTableWidthDp(width: Dp): Dp {
        val stepped = kotlin.math.ceil(width.value / TABLE_COLUMN_WIDTH_STEP_DP) * TABLE_COLUMN_WIDTH_STEP_DP
        return stepped.dp.coerceIn(112.dp, 248.dp)
    }
}

@Composable
private fun ChatMarkdownTable(
    rawTable: String,
    style: TextStyle,
    annotatorSettings: AnnotatorSettings,
    contentColor: Color,
    sourceStart: Int
) {
    val rowOffsets = remember(rawTable) {
        var offset = 0
        rawTable.lines().map { line -> offset.also { offset += line.length + 1 } }
    }
    val table = remember(rawTable) { parseMarkdownTable(rawTable) }
    if (table == null) {
        Text(
            text = rawTable,
            style = style,
            color = LocalContentColor.current
        )
        return
    }

    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val tableCache = remember(sourceStart) { StreamingTableCache() }
    val horizontalScrollState = remember(sourceStart) { androidx.compose.foundation.ScrollState(0) }
    val isStreaming = LocalStreamingReveal.current?.isStreaming == true
    val columnWidths = tableCache.resolveColumnWidths(
        table = table,
        textMeasurer = textMeasurer,
        style = style,
        density = density,
        isStreaming = isStreaming
    )
    val materialColors = settingsMaterialColors()
    val tableShape = RoundedCornerShape(12.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(horizontalScrollState)
            .padding(vertical = 8.dp)
    ) {
        Surface(
            shape = tableShape,
            color = materialColors.field,
            contentColor = contentColor,
            border = BorderStroke(0.5.dp, materialColors.separatorStrong),
            tonalElevation = 0.dp
        ) {
            Column {
                ChatMarkdownTableRow(
                    cells = table.header,
                    columnWidths = columnWidths,
                    style = style,
                    annotatorSettings = annotatorSettings,
                    tableCache = tableCache,
                    backgroundColor = materialColors.grouped,
                    contentColor = contentColor,
                    isHeader = true,
                    revealKey = "table:$sourceStart:header",
                    sourceStart = sourceStart
                )
                if (table.rows.isNotEmpty()) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = materialColors.separatorStrong
                    )
                }
                table.rows.forEachIndexed { index, row ->
                    key(index) {
                        ChatMarkdownTableRow(
                            cells = row,
                            columnWidths = columnWidths,
                            style = style,
                            annotatorSettings = annotatorSettings,
                            tableCache = tableCache,
                            backgroundColor = materialColors.field,
                            contentColor = contentColor,
                            isHeader = false,
                            revealKey = "table:$sourceStart:row:$index",
                            sourceStart = sourceStart + (rowOffsets.getOrNull(index + 2) ?: rawTable.length)
                        )
                        if (index < table.rows.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = materialColors.separator
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatMarkdownTableRow(
    cells: List<String>,
    columnWidths: List<Dp>,
    style: TextStyle,
    annotatorSettings: AnnotatorSettings,
    tableCache: StreamingTableCache,
    backgroundColor: Color,
    contentColor: Color,
    isHeader: Boolean,
    revealKey: String,
    sourceStart: Int
) {
    Row(modifier = Modifier.background(backgroundColor)) {
        columnWidths.forEachIndexed { index, width ->
            val cellText = cells.getOrElse(index) { "" }
            val cellStyle = style.copy(
                color = contentColor,
                fontWeight = if (isHeader) FontWeight.SemiBold else style.fontWeight
            )
            val cellNode = remember(cellText, tableCache) {
                tableCache.parsedCellAst(cellText)
            }
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                Box(
                    modifier = Modifier
                        .width(width)
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    RevealMarkdownText(
                        content = cellText,
                        node = cellNode,
                        style = cellStyle,
                        settings = annotatorSettings,
                        revealKey = "$revealKey:cell:$index",
                        sourceStart = LocalStreamingSourceOffset.current + sourceStart
                    )
                }
            }
        }
    }
}

private fun parseMarkdownTable(rawTable: String): ParsedMarkdownTable? {
    val lines = rawTable
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toList()
    if (lines.size < 2) return null

    val header = splitMarkdownTableRow(lines[0])
    val delimiter = splitMarkdownTableRow(lines[1])
    if (header.isEmpty() || delimiter.size < header.size || !delimiter.take(header.size).all(::isMarkdownTableDelimiterCell)) {
        return null
    }

    val rows = lines.drop(2)
        .map { splitMarkdownTableRow(it).normalizeTableCellCount(header.size) }
    return ParsedMarkdownTable(header = header, rows = rows)
}

private fun splitMarkdownTableRow(line: String): List<String> {
    val trimmedLine = line.trim()
        .removePrefix("|")
        .removeSuffix("|")
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var isEscaped = false

    trimmedLine.forEach { character ->
        when {
            isEscaped -> {
                cell.append(character)
                isEscaped = false
            }

            character == '\\' -> isEscaped = true
            character == '|' -> {
                cells += cell.toString().trim()
                cell.clear()
            }

            else -> cell.append(character)
        }
    }
    if (isEscaped) {
        cell.append('\\')
    }
    cells += cell.toString().trim()
    return cells
}

private fun isMarkdownTableDelimiterCell(cell: String): Boolean {
    val normalized = cell.trim()
    return normalized.length >= 3 &&
        normalized.all { it == '-' || it == ':' } &&
        normalized.count { it == '-' } >= 3
}

private fun List<String>.normalizeTableCellCount(columnCount: Int): List<String> = when {
    size == columnCount -> this
    size < columnCount -> this + List(columnCount - size) { "" }
    else -> take(columnCount - 1) + drop(columnCount - 1).joinToString(" | ")
}

private fun ParsedMarkdownTable.columnWidths(
    textMeasurer: TextMeasurer,
    style: TextStyle,
    density: Density
): List<Dp> {
    val allRows = listOf(header) + rows
    return header.indices.map { columnIndex ->
        val measuredWidth = allRows.maxOfOrNull { row ->
            val cell = row.getOrNull(columnIndex)?.visibleTableText().orEmpty()
            textMeasurer.measure(
                text = cell,
                style = style,
                maxLines = 1
            ).size.width
        } ?: 0
        (with(density) { measuredWidth.toDp() } + 24.dp).coerceIn(112.dp, 248.dp)
    }
}

private fun String.visibleTableText(): String = replace("""\s+""".toRegex(), " ")
    .replace("""CHAT_MATH_INLINE_\d+_TOKEN""".toRegex(), "formula")

@Composable
private fun ChatMarkdownHeading(
    model: MarkdownComponentModel,
    style: TextStyle,
    topPadding: Dp,
    bottomPadding: Dp,
    contentType: IElementType? = null
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topPadding, bottom = bottomPadding)
    ) {
        val child = model.node.findChildOfType(contentType ?: MarkdownTokenTypes.ATX_CONTENT) ?: model.node
        RevealMarkdownText(model.content, child, style, chatMarkdownAnnotatorSettings(LocalMarkdownAnnotator.current), Modifier.semantics { heading() }, revealKey = model.node.startOffset, sourceStart = LocalStreamingSourceOffset.current + model.node.startOffset)
    }
}

@Composable
private fun ChatMarkdownBlockQuote(
    model: MarkdownComponentModel,
    contentColor: Color
) {
    val materialColors = settingsMaterialColors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = contentColor.copy(alpha = 0.08f),
        contentColor = contentColor,
        tonalElevation = 0.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        color = materialColors.primaryLabel,
                        size = Size(width = 3.dp.toPx(), height = size.height)
                    )
                }
        ) {
            MarkdownBlockQuote(model.content, model.node, model.typography.quote)
        }
    }
}

@Composable
private fun chatMarkdownTypography(style: ChatMarkdownStyle) = markdownTypography(
    h1 = when (style) {
        ChatMarkdownStyle.ANSWER, ChatMarkdownStyle.USER_BUBBLE -> MaterialTheme.typography.headlineSmall.copy(
            fontSize = 24.sp,
            lineHeight = 30.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp
        )
        ChatMarkdownStyle.THINKING -> chatMarkdownThinkingHeadingStyle()
    },
    h2 = when (style) {
        ChatMarkdownStyle.ANSWER, ChatMarkdownStyle.USER_BUBBLE -> MaterialTheme.typography.titleLarge.copy(
            fontSize = 21.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp
        )
        ChatMarkdownStyle.THINKING -> chatMarkdownThinkingHeadingStyle()
    },
    h3 = when (style) {
        ChatMarkdownStyle.ANSWER, ChatMarkdownStyle.USER_BUBBLE -> MaterialTheme.typography.titleMedium.copy(
            fontSize = 19.sp,
            lineHeight = 25.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.sp
        )
        ChatMarkdownStyle.THINKING -> chatMarkdownThinkingHeadingStyle()
    },
    h4 = chatMarkdownSmallHeadingStyle(style),
    h5 = chatMarkdownSmallHeadingStyle(style),
    h6 = chatMarkdownSmallHeadingStyle(style),
    text = chatMarkdownBodyStyle(style),
    code = chatMarkdownCodeStyle(style),
    inlineCode = chatMarkdownCodeStyle(style).copy(lineHeight = 20.sp),
    quote = chatMarkdownBodyStyle(style),
    paragraph = chatMarkdownBodyStyle(style),
    ordered = chatMarkdownBodyStyle(style),
    bullet = chatMarkdownBodyStyle(style),
    list = chatMarkdownBodyStyle(style),
    table = chatMarkdownBodyStyle(style)
)

@Composable
private fun chatMarkdownBodyStyle(style: ChatMarkdownStyle) = when (style) {
    ChatMarkdownStyle.ANSWER -> MaterialTheme.typography.bodyLarge.copy(
        fontSize = 16.sp,
        lineHeight = 25.sp,
        letterSpacing = 0.sp
    )
    ChatMarkdownStyle.USER_BUBBLE -> MaterialTheme.typography.bodyLarge.copy(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both
        )
    )
    ChatMarkdownStyle.THINKING -> MaterialTheme.typography.bodyMedium.copy(
        fontSize = 14.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.sp
    )
}

@Composable
private fun chatMarkdownSmallHeadingStyle(style: ChatMarkdownStyle) = when (style) {
    ChatMarkdownStyle.ANSWER, ChatMarkdownStyle.USER_BUBBLE -> MaterialTheme.typography.titleMedium.copy(
        fontSize = 17.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.sp
    )
    ChatMarkdownStyle.THINKING -> chatMarkdownThinkingHeadingStyle()
}

@Composable
private fun chatMarkdownThinkingHeadingStyle() = MaterialTheme.typography.titleSmall.copy(
    fontSize = 14.sp,
    lineHeight = 22.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = 0.sp
)

@Composable
private fun chatMarkdownCodeStyle(style: ChatMarkdownStyle) = MaterialTheme.typography.bodyMedium.copy(
    fontFamily = FontFamily.Monospace,
    fontSize = if (style == ChatMarkdownStyle.THINKING) 13.sp else 14.sp,
    lineHeight = if (style == ChatMarkdownStyle.THINKING) 20.sp else 21.sp,
    letterSpacing = 0.sp
)

@Composable
private fun chatMarkdownPadding() = markdownPadding(
    block = 6.dp,
    list = 4.dp,
    listItemTop = 3.dp,
    listItemBottom = 3.dp,
    listIndent = 16.dp,
    codeBlock = PaddingValues(top = 6.dp, bottom = 10.dp)
)

@Composable
private fun chatMarkdownDimens() = markdownDimens(
    dividerThickness = 0.5.dp,
    codeBackgroundCornerSize = 4.dp,
    blockQuoteThickness = 0.dp
)

@Composable
private fun DefaultParagraph(
    content: String,
    node: org.intellij.markdown.ast.ASTNode,
    style: TextStyle,
    annotator: MarkdownAnnotator
) {
    RevealMarkdownText(content, node, style, chatMarkdownAnnotatorSettings(annotator))
}

@Composable
private fun chatMarkdownAnnotatorSettings(annotator: MarkdownAnnotator): AnnotatorSettings = annotatorSettings(
    LocalMarkdownTypography.current.textLink,
    LocalMarkdownTypography.current.inlineCode.toSpanStyle(),
    annotator,
    LocalReferenceLinkHandler.current,
    LocalUriHandler.current,
    null
)

private fun extractNodeText(
    content: String,
    node: org.intellij.markdown.ast.ASTNode
): String = content.substring(node.startOffset, node.endOffset)

@Composable
private fun RevealMarkdownText(
    content: String,
    node: org.intellij.markdown.ast.ASTNode,
    style: TextStyle,
    settings: AnnotatorSettings,
    modifier: Modifier = Modifier,
    revealKey: Any = node.startOffset,
    sourceStart: Int = LocalStreamingSourceOffset.current + node.startOffset
) {
    val styled = remember(content, node, style, settings) {
        buildAnnotatedString {
            pushStyle(style.toSpanStyle())
            buildMarkdownAnnotatedString(content = content, node = node, annotatorSettings = settings)
            pop()
        }
    }
    val drawing = rememberStreamingRevealDrawing(styled.text, revealKey, sourceStart)
    MarkdownText(styled, modifier.then(drawing.modifier), style) { layout, _ -> drawing.onTextLayout(layout) }
}
