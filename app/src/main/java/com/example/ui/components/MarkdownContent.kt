package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.ArtifactStorage
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MonoStyles

@Composable
fun MarkdownContent(
    markdown: String,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false,
    showCursor: Boolean = false,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
    onCopyCode: (String) -> Unit = {},
    onSaveCodeAsArtifact: (language: String, code: String) -> Unit = { _, _ -> },
    onRunCodeInSandbox: (language: String, code: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val blocks = remember(markdown) { MarkdownParser.parseBlocks(markdown) }
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant

    fun openSafeUrl(url: String) {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return
        }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (blocks.isEmpty() && showCursor) {
            Text(
                text = "▌",
                style = MonoStyles.TerminalBody,
                color = secondary
            )
            return@Column
        }

        blocks.forEachIndexed { idx, block ->
            val isLast = idx == blocks.lastIndex
            val appendCursor = isStreaming && showCursor && isLast

            when (block) {
                is MarkdownBlock.Heading -> {
                    val headingStyle = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        else -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    }
                    val headingColor = when (block.level) {
                        1 -> primary
                        2 -> secondary
                        else -> textColor
                    }
                    val annotated = remember(block.text, headingColor, primary, secondary, surfaceVariant) {
                        buildInlineMarkdown(
                            raw = block.text,
                            linkColor = secondary,
                            codeBg = surfaceVariant,
                            codeColor = primary,
                            onLinkClick = ::openSafeUrl
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (appendCursor) annotated + AnnotatedString("▌") else annotated,
                            style = headingStyle,
                            color = headingColor
                        )
                        if (block.level <= 2) {
                            HorizontalDivider(
                                color = headingColor.copy(alpha = 0.25f),
                                thickness = 1.dp
                            )
                        }
                    }
                }

                is MarkdownBlock.Paragraph -> {
                    val annotated = remember(block.text, textColor, primary, secondary, surfaceVariant) {
                        buildInlineMarkdown(
                            raw = block.text,
                            linkColor = secondary,
                            codeBg = surfaceVariant,
                            codeColor = primary,
                            onLinkClick = ::openSafeUrl
                        )
                    }
                    Text(
                        text = if (appendCursor) annotated + AnnotatedString("▌") else annotated,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.5.sp),
                        color = textColor
                    )
                }

                is MarkdownBlock.CodeBlock -> {
                    MarkdownCodeBlockCard(
                        language = block.language,
                        code = if (appendCursor) block.code + "▌" else block.code,
                        rawCode = block.code,
                        showActions = !isStreaming || block.isClosed,
                        onCopy = { onCopyCode(block.code) },
                        onSaveArtifact = { onSaveCodeAsArtifact(block.language, block.code) },
                        onRunSandbox = { onRunCodeInSandbox(block.language, block.code) }
                    )
                }

                is MarkdownBlock.BulletList -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        block.items.forEachIndexed { itemIdx, item ->
                            val itemCursor = appendCursor && itemIdx == block.items.lastIndex
                            val annotated = remember(item, primary, secondary, surfaceVariant) {
                                buildInlineMarkdown(
                                    raw = item,
                                    linkColor = secondary,
                                    codeBg = surfaceVariant,
                                    codeColor = primary,
                                    onLinkClick = ::openSafeUrl
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "•",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    color = primary
                                )
                                Text(
                                    text = if (itemCursor) annotated + AnnotatedString("▌") else annotated,
                                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                                    color = textColor,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                is MarkdownBlock.OrderedList -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        block.items.forEachIndexed { itemIdx, (num, item) ->
                            val itemCursor = appendCursor && itemIdx == block.items.lastIndex
                            val annotated = remember(item, primary, secondary, surfaceVariant) {
                                buildInlineMarkdown(
                                    raw = item,
                                    linkColor = secondary,
                                    codeBg = surfaceVariant,
                                    codeColor = primary,
                                    onLinkClick = ::openSafeUrl
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "$num.",
                                    style = MonoStyles.LogLine.copy(fontWeight = FontWeight.Bold),
                                    color = secondary,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                                Text(
                                    text = if (itemCursor) annotated + AnnotatedString("▌") else annotated,
                                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                                    color = textColor,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                is MarkdownBlock.Quote -> {
                    val annotated = remember(block.text, primary, secondary, surfaceVariant) {
                        buildInlineMarkdown(
                            raw = block.text,
                            linkColor = secondary,
                            codeBg = surfaceVariant,
                            codeColor = primary,
                            onLinkClick = ::openSafeUrl
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .background(surfaceVariant.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(tertiary, RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp))
                        )
                        Text(
                            text = if (appendCursor) annotated + AnnotatedString("▌") else annotated,
                            style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                is MarkdownBlock.Table -> {
                    MarkdownTableCard(
                        headers = block.headers,
                        rows = block.rows,
                        borderColor = outlineVariant,
                        headerBg = surfaceVariant,
                        headerColor = secondary,
                        bodyColor = textColor
                    )
                }

                MarkdownBlock.Divider -> {
                    HorizontalDivider(
                        color = outlineVariant,
                        thickness = 1.dp,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MarkdownCodeBlockCard(
    language: String,
    code: String,
    rawCode: String,
    showActions: Boolean,
    onCopy: () -> Unit,
    onSaveArtifact: () -> Unit,
    onRunSandbox: () -> Unit
) {
    val ext = remember(language) { ArtifactStorage.extensionFromLanguage(language) }
    val isRunnable = remember(ext, rawCode) {
        ArtifactStorage.isRunnableWebExtension(ext) ||
            rawCode.trimStart().startsWith("<!DOCTYPE html", ignoreCase = true) ||
            rawCode.trimStart().startsWith("<html", ignoreCase = true)
    }
    val displayLang = language.ifBlank { "code" }.uppercase()

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                    .padding(start = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = displayLang,
                    style = MonoStyles.CodeBadge,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                if (showActions && rawCode.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isRunnable) {
                            IconButton(
                                onClick = onRunSandbox,
                                modifier = Modifier.testTag("md_code_run_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = stringResource(R.string.md_run_in_sandbox),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = onSaveArtifact,
                            modifier = Modifier.testTag("md_code_save_artifact_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Save,
                                contentDescription = stringResource(R.string.md_save_as_artifact),
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        IconButton(
                            onClick = onCopy,
                            modifier = Modifier.testTag("md_code_copy_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = stringResource(R.string.cd_copy),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(10.dp)
            ) {
                Text(
                    text = code,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun MarkdownTableCard(
    headers: List<String>,
    rows: List<List<String>>,
    borderColor: Color,
    headerBg: Color,
    headerColor: Color,
    bodyColor: Color
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Row(modifier = Modifier.background(headerBg)) {
                headers.forEach { cell ->
                    Text(
                        text = cell,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = headerColor,
                        modifier = Modifier
                            .widthIn(min = 84.dp, max = 220.dp)
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }
            rows.forEachIndexed { rowIdx, row ->
                HorizontalDivider(color = borderColor, thickness = 1.dp)
                Row(
                    modifier = Modifier.background(
                        if (rowIdx % 2 == 1) headerBg.copy(alpha = 0.25f) else Color.Transparent
                    )
                ) {
                    headers.indices.forEach { colIdx ->
                        Text(
                            text = row.getOrNull(colIdx).orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = bodyColor,
                            modifier = Modifier
                                .widthIn(min = 84.dp, max = 220.dp)
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

private val INLINE_TOKEN_REGEX = Regex(
    """(`[^`\n]+`)|(\*\*[^*\n]+\*\*)|(~~[^~\n]+~~)|(\[[^\]\n]+\]\(https?://[^)\s]+\))|(\*[^*\n]+\*)|(https?://[^\s<>)\]]+)"""
)

private fun buildInlineMarkdown(
    raw: String,
    linkColor: Color,
    codeBg: Color,
    codeColor: Color,
    onLinkClick: (String) -> Unit
): AnnotatedString = buildAnnotatedString {
    var cursor = 0
    for (match in INLINE_TOKEN_REGEX.findAll(raw)) {
        if (match.range.first > cursor) {
            append(raw.substring(cursor, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("`") && token.endsWith("`") && token.length >= 2 -> {
                val start = length
                append(token.substring(1, token.length - 1))
                addStyle(
                    SpanStyle(
                        fontFamily = JetBrainsMonoFamily,
                        fontSize = 12.5.sp,
                        background = codeBg,
                        color = codeColor
                    ),
                    start,
                    length
                )
            }
            token.startsWith("**") && token.endsWith("**") && token.length >= 4 -> {
                val start = length
                append(token.substring(2, token.length - 2))
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
            }
            token.startsWith("~~") && token.endsWith("~~") && token.length >= 4 -> {
                val start = length
                append(token.substring(2, token.length - 2))
                addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), start, length)
            }
            token.startsWith("[") && token.contains("](") && token.endsWith(")") -> {
                val label = token.substringAfter("[").substringBefore("](")
                val url = token.substringAfter("](").removeSuffix(")")
                val start = length
                append(label)
                addLink(
                    LinkAnnotation.Clickable(
                        tag = url,
                        styles = TextLinkStyles(
                            style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                        ),
                        linkInteractionListener = { onLinkClick(url) }
                    ),
                    start,
                    length
                )
            }
            token.startsWith("*") && token.endsWith("*") && token.length >= 2 -> {
                val start = length
                append(token.substring(1, token.length - 1))
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
            }
            token.startsWith("http://") || token.startsWith("https://") -> {
                val start = length
                append(token)
                addLink(
                    LinkAnnotation.Clickable(
                        tag = token,
                        styles = TextLinkStyles(
                            style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                        ),
                        linkInteractionListener = { onLinkClick(token) }
                    ),
                    start,
                    length
                )
            }
            else -> append(token)
        }
        cursor = match.range.last + 1
    }
    if (cursor < raw.length) {
        append(raw.substring(cursor))
    }
}
